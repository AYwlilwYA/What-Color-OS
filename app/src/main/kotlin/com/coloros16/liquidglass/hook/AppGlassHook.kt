package com.coloros16.liquidglass.hook

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import com.coloros16.liquidglass.config.GlassElementRegistry
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.entry.XposedEntry
import com.coloros16.liquidglass.glass.GlassRegistry
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.sf.SfGlassChannel
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.reflect.Method
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.WeakHashMap

/**
 * 第三方 App 进程玻璃化接入（相册 / 计算器 / 智能侧边栏）。
 *
 * 这些 App 的模糊不走 `com.oplus.posteffect` 的 drawBlurShader 漏斗，收敛为两族：
 * - **A 族**：`com.oplus.view.OplusViewBackgroundRenderEffect.setBackgroundRenderEffect`
 *   （视图背景 RenderEffect，相册照片页 / 按钮等）；
 * - **B 族**：framework `BackgroundBlurDrawable` 设为 View 背景（窗口级模糊，`draw()` 空实现，
 *   计算器对话框 / 侧边栏面板等）。
 *
 * 本 hook 在目标进程内拦截这两族的挂载点，把命中的元素按 **View 类名** 登记进 [GlassRegistry]
 * （组件清单出现该组件、预设可按组件命中）。渲染腿现状：
 * - A 族：相册 BlurButtonWrapperView 五钮直接施加背板玻璃（[AppGlassBackdropShader]，
 *   input=节点下方已绘内容，每帧 GPU 自动喂入；[Prefs.KEY_GALLERY_GLASS] 控，探针开时让位）；
 *   shader input 覆盖范围探针（[Prefs.KEY_GALLERY_SHADER_PROBE]，默认关）保留——
 *   把背景 RenderEffect 临时换成越界采样染色探针（[AppGlassProbeShader]），判定折射环带可行性；
 *   自调用挂载点（[mountSelfProbeHook]）同时调度探针与五钮玻璃；
 * - B 族：边缘光学装饰层（高光描边 + 内发光，[AppGlassDecorDrawable]）——随该 App 玻璃开关
 *   生效，经 View.overlay 覆盖绘制，系统 SF 模糊保持原样当底；五钮玻璃编译失败时同层兜底。
 *
 * 开关按 App 独立（默认 false，TTL 500ms 重读）：关闭时拦截体只读 volatile 后直接放行。
 */
object AppGlassHook {

    private const val TAG = "AppGlass"

    /** 开关重读间隔（ms）：改动无需重启目标 App。 */
    private const val SWITCH_TTL_MS = 500L

    /** A 族挂载点：oplus framework 视图背景 RenderEffect（静态方法，arg1 = 目标 View）。 */
    private const val CLASS_VIEW_BG_RENDER_EFFECT = "com.oplus.view.OplusViewBackgroundRenderEffect"
    private const val METHOD_SET_BACKGROUND_RENDER_EFFECT = "setBackgroundRenderEffect"

    /** B 族挂载点：framework 窗口背景模糊 drawable（本体 draw 空实现，合成层处理）。 */
    private const val CLASS_BACKGROUND_BLUR_DRAWABLE = "com.android.internal.graphics.drawable.BackgroundBlurDrawable"
    private const val METHOD_SET_BLUR_RADIUS = "setBlurRadius"

    /** 侧边栏面板模糊兜底半径：宿主建面板时显式设 0（utils/b.q 的 z10 分支），面板只剩半透明色板。 */
    private const val PANEL_BLUR_RADIUS_PX = 180

    /** COUI 弹窗模糊判定：所有 COUI 弹窗/对话框共用 RoundFrameLayout→此 builder，强制开系统模糊即统一上玻璃。 */
    private const val CLASS_COUI_BLUR_BUILDER = "com.coui.appcompat.uiutil.COUIBackgroundBlurBuilder"
    private const val METHOD_USE_BACKGROUND_BLUR = "useBackgroundBlur"
    private const val METHOD_IS_MATERIAL_BLUR_ENABLED = "isMaterialBlurEnabled"
    private const val METHOD_SET_BLUR_ENABLE = "setBlurEnable"
    private const val FIELD_COUI_SETTING_BLUR_STATE = "mSettingBlurState"
    private const val FIELD_COUI_WINDOW_BLUR_ENABLE = "mWindowBlurEnable"

    /** COUI 跨窗口模糊判定桥（静态桥 → `WindowManager.isCrossWindowBlurEnabled`）。 */
    private const val CLASS_COUI_UIUTIL_CROSS_WINDOW = "com.coui.appcompat.uiutil.c"
    private const val METHOD_CROSS_WINDOW_BLUR = "a"

    /** COUI 材质模糊参数：宿主用 COLORDODGE + 高不透明度 mix 把背板刷成实面色板，玻璃开时中性化为纯模糊 + 淡霜。 */
    private const val CLASS_OPLUS_BLUR_PARAM = "com.oplus.graphics.OplusBlurParam"
    private const val METHOD_SET_MATERIAL_PARAMS = "setMaterialParams"
    private const val METHOD_UPDATE_BLUR_STATE = "updateBlurState"
    private const val FIELD_COUI_BLUR_RADIUS = "mBlurRadius"

    /** 材质混合模式：0 = 默认（纯模糊，不做色相叠加）。 */
    private const val COUI_BLEND_MODE_DEFAULT = 0

    /** 玻璃霜面：白色、低 alpha（叠在模糊背板上当薄霜，不是实底）。 */
    private const val COUI_GLASS_FROST_ALPHA = 0.15f

    /** COUI 玻璃模糊半径上限（dp）：宿主 240dp 会把背板糊成一片，收窄到能看出背后形体的程度。 */
    private const val COUI_GLASS_BLUR_DP = 36f

    /** 相册按钮容器（图集页五类纯色钮共用类）：探针自调用挂载目标。 */
    private const val CLASS_BLUR_BUTTON_WRAPPER = "com.oplus.gallery.basebiz.widget.BlurButtonWrapperView"

    /** 目标包 → 玻璃开关键。 */
    private val SWITCH_KEYS = mapOf(
        XposedEntry.PACKAGE_GALLERY to Prefs.KEY_GALLERY_GLASS,
        XposedEntry.PACKAGE_CALCULATOR to Prefs.KEY_CALCULATOR_GLASS,
        XposedEntry.PACKAGE_SMART_SIDEBAR to Prefs.KEY_SMART_SIDEBAR_GLASS,
        XposedEntry.PACKAGE_ASSISTANT_SCREEN to Prefs.KEY_ASSISTANT_SCREEN_GLASS,
        XposedEntry.PACKAGE_QUICK_SEARCH_BOX to Prefs.KEY_QUICK_SEARCH_GLASS,
        XposedEntry.PACKAGE_CALENDAR to Prefs.KEY_CALENDAR_GLASS,
        XposedEntry.PACKAGE_NOTE to Prefs.KEY_NOTE_GLASS,
        XposedEntry.PACKAGE_WEATHER to Prefs.KEY_WEATHER_GLASS,
    )

    private val SWITCH_DEFAULTS = mapOf(
        Prefs.KEY_GALLERY_GLASS to Prefs.DEFAULT_GALLERY_GLASS,
        Prefs.KEY_CALCULATOR_GLASS to Prefs.DEFAULT_CALCULATOR_GLASS,
        Prefs.KEY_SMART_SIDEBAR_GLASS to Prefs.DEFAULT_SMART_SIDEBAR_GLASS,
        Prefs.KEY_ASSISTANT_SCREEN_GLASS to Prefs.DEFAULT_ASSISTANT_SCREEN_GLASS,
        Prefs.KEY_QUICK_SEARCH_GLASS to Prefs.DEFAULT_QUICK_SEARCH_GLASS,
        Prefs.KEY_CALENDAR_GLASS to Prefs.DEFAULT_CALENDAR_GLASS,
        Prefs.KEY_NOTE_GLASS to Prefs.DEFAULT_NOTE_GLASS,
        Prefs.KEY_WEATHER_GLASS to Prefs.DEFAULT_WEATHER_GLASS,
    )

    private var api: XposedInterface? = null

    @Volatile
    private var switchKey: String = ""

    @Volatile
    private var switchDefault: Boolean = false

    @Volatile
    private var cachedSwitch = false

    @Volatile
    private var cachedSwitchAtMs = 0L

    @Volatile
    private var switchLogged = false

    @Volatile
    private var cachedProbe = false

    @Volatile
    private var cachedProbeAtMs = 0L

    @Volatile
    private var probeLogged = false

    private var aFamilyMounted = false

    private var bFamilyMounted = false

    private var couiPopupMounted = false

    private var selfProbeMounted = false

    /** 自调用 setBackgroundRenderEffect 的反射句柄（install 期解析，调度路径直用）。 */
    @Volatile
    private var selfProbeSetBg: Method? = null

    /** 自调用进行中标记：旁路自家 A 族拦截，防重入。 */
    @Volatile
    private var selfProbeActive = false

    /** 探针效果按 w×h 编译缓存（RuntimeShader 编译昂贵，同尺寸效果对象复用）。 */
    private val probeEffectCache = ConcurrentHashMap<String, RenderEffect>()

    /** 已挂 preDraw 等布局的 View → 监听器（防尺寸变化回调重复调度叠监听）。 */
    private val selfProbeScheduled = WeakHashMap<View, ViewTreeObserver.OnPreDrawListener>()

    /** A 族拦截记录的宿主原 effect（view → 宿主设过的值；玻璃还原依据，原值无公开 getter）。 */
    private val lastHostEffect = WeakHashMap<View, RenderEffect?>()

    /** 五钮背板玻璃状态（持续 preDraw 同步启停，模式同 [BDecorState]）。 */
    private class ButtonGlassState(view: View) {
        val viewRef = WeakReference(view)
        var applied = false
        var compileFailed = false
        var instance: AppGlassBackdropShader.Instance? = null
        val listener = ViewTreeObserver.OnPreDrawListener {
            viewRef.get()?.let { syncButtonGlass(it) }
            true
        }
    }

    private val buttonGlassStates = WeakHashMap<View, ButtonGlassState>()

    /** 背板玻璃效果 w×h×corner 编译缓存（RuntimeShader 编译昂贵，同参数效果对象复用）。 */
    private val glassEffectCache = ConcurrentHashMap<String, RenderEffect>()

    /** A/B 族命中类名是否已打过日志（只打一次，防刷屏）。 */
    private val loggedClasses = ConcurrentHashMap.newKeySet<String>()

    /** 已登记过的元素（identityHashCode），防重复 bind 日志刷屏。 */
    private val boundElements = ConcurrentHashMap.newKeySet<Int>()

    /** B 族装饰层状态（View 弱引用键：值不得强引用键，否则 WeakHashMap 失效）。 */
    private class BDecorState(view: View) {
        val viewRef = WeakReference(view)
        val drawable = AppGlassDecorDrawable(view.resources.displayMetrics.density)
        var overlayAdded = false
        var lastW = 0
        var lastH = 0
        val listener = ViewTreeObserver.OnPreDrawListener {
            viewRef.get()?.let { syncBDecor(it) }
            true
        }
    }

    private val bDecorStates = WeakHashMap<View, BDecorState>()

    /** 已压过透明度的面板 blur drawable，防重复改色。 */
    private val panelAlphaAdjusted = WeakHashMap<Drawable, Boolean>()

    /** 已扫过的面板根，防滑出动画每帧重复遍历。 */
    private val panelTreeScanned = WeakHashMap<View, Boolean>()

    fun install(api: XposedInterface, classLoader: ClassLoader, packageName: String) {
        this.api = api
        val key = SWITCH_KEYS[packageName] ?: run {
            Lg.w(TAG, "unknown package $packageName, skip install")
            return
        }
        switchKey = key
        switchDefault = SWITCH_DEFAULTS[key] ?: false
        Lg.i(TAG, "installing app glass hook into $packageName (switch=$key default=$switchDefault)")
        mountBackgroundRenderEffectHook(api, classLoader)
        mountViewSetBackgroundHook(api)
        if (packageName == XposedEntry.PACKAGE_SMART_SIDEBAR) mountSidebarPanelBlurHook(api, classLoader)
        mountCouiPopupBlurHook(api, classLoader)
        if (switchKey == Prefs.KEY_GALLERY_GLASS) {
            mountSelfProbeHook(api, classLoader)
            Lg.i(TAG, "probe switch read=${probeEnabled()}")
        }
        PageGlassEngine.install(api, classLoader, packageName)
        try {
            AppGlassAgent.ensureStarted(api, packageName)
        } catch (_: Throwable) {
        }
    }

    /** A 族：hook 视图背景 RenderEffect 挂载点，命中即按 View 类登记组件。 */
    private fun mountBackgroundRenderEffectHook(api: XposedInterface, classLoader: ClassLoader) {
        if (aFamilyMounted) return
        val clazz = try {
            hostForName(CLASS_VIEW_BG_RENDER_EFFECT, classLoader)
        } catch (t: Throwable) {
            Lg.i(TAG, "$CLASS_VIEW_BG_RENDER_EFFECT unavailable in this process, A-family skipped")
            return
        }
        try {
            val method: Method = clazz.getMethod(
                METHOD_SET_BACKGROUND_RENDER_EFFECT, RenderEffect::class.java, View::class.java,
            )
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain -> aFamilyIntercept(chain) }
            aFamilyMounted = true
            selfProbeSetBg = method
            Lg.i(TAG, "mounted: $CLASS_VIEW_BG_RENDER_EFFECT#$METHOD_SET_BACKGROUND_RENDER_EFFECT(RenderEffect, View) (A-family)")
        } catch (t: Throwable) {
            Lg.e(TAG, "mount FAILED: $CLASS_VIEW_BG_RENDER_EFFECT#$METHOD_SET_BACKGROUND_RENDER_EFFECT", t)
        }
    }

    /** B 族：hook View.setBackground，背景是 BackgroundBlurDrawable 时按 View 类登记组件。 */
    private fun mountViewSetBackgroundHook(api: XposedInterface) {
        if (bFamilyMounted) return
        try {
            val method = View::class.java
                .getDeclaredMethod("setBackground", Drawable::class.java)
                .apply { isAccessible = true }
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain -> bFamilyIntercept(chain) }
            bFamilyMounted = true
            Lg.i(TAG, "mounted: android.view.View#setBackground(Drawable) (B-family $CLASS_BACKGROUND_BLUR_DRAWABLE)")
        } catch (t: Throwable) {
            Lg.e(TAG, "mount FAILED: android.view.View#setBackground", t)
        }
    }

    /**
     * 侧边栏面板模糊：宿主建面板时把背景模糊半径显式设 0（`utils/b.q` 的 z10 分支），
     * 面板只剩半透明色板。这里把 0 兜底成正常半径，让 SF 做跨窗口模糊。
     */
    private fun mountSidebarPanelBlurHook(api: XposedInterface, classLoader: ClassLoader) {
        val clazz = try {
            hostForName(CLASS_BACKGROUND_BLUR_DRAWABLE, classLoader)
        } catch (t: Throwable) {
            Lg.w(TAG, "$CLASS_BACKGROUND_BLUR_DRAWABLE unavailable in this process, panel blur skipped")
            return
        }
        try {
            val method = clazz.getDeclaredMethod(
                METHOD_SET_BLUR_RADIUS, Int::class.javaPrimitiveType,
            )
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val radius = (chain.getArg(0) as? Int) ?: 0
                    (chain.getThisObject() as? Drawable)?.let { applyPanelBackdropAlpha(it) }
                    if (radius <= 0) {
                        val args = chain.getArgs().toTypedArray()
                        args[0] = PANEL_BLUR_RADIUS_PX
                        logOnce(
                            "sidebar-panel-blur",
                            "panel blur radius forced $PANEL_BLUR_RADIUS_PX (host=$radius)",
                        )
                        return@intercept chain.proceed(args)
                    }
                    chain.proceed()
                }
            Lg.i(TAG, "mounted: $CLASS_BACKGROUND_BLUR_DRAWABLE#$METHOD_SET_BLUR_RADIUS (sidebar panel blur)")
        } catch (t: Throwable) {
            Lg.e(TAG, "mount FAILED: $CLASS_BACKGROUND_BLUR_DRAWABLE#$METHOD_SET_BLUR_RADIUS", t)
        }
        mountSidebarPanelDrawHook(api, clazz)
        mountSidebarPanelBlurGateHook(api, classLoader)
        mountSidebarPanelAttachHook(api)
    }

    /**
     * 面板视图在 hook 装载前就创建好时，前面的挂点全都赶不上；
     * 这里直接扫已存在的窗口视图 + 拦新窗口，拿到面板根后遍历子树改背景。
     */
    private fun mountSidebarPanelAttachHook(api: XposedInterface) {
        try {
            adjustExistingPanelWindows()
        } catch (t: Throwable) {
            Lg.w(TAG, "panel window scan failed", t)
        }
        try {
            val cls = Class.forName("android.view.WindowManagerImpl")
            val method = cls.getDeclaredMethod(
                "addView", View::class.java, ViewGroup.LayoutParams::class.java,
            )
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    val view = chain.getArg(0) as? View
                    if (view != null) view.post { adjustPanelViewTree(view) }
                    result
                }
            Lg.i(TAG, "mounted: android.view.WindowManagerImpl#addView (sidebar panel tree)")
        } catch (t: Throwable) {
            Lg.w(TAG, "mount skipped: WindowManagerImpl#addView", t)
        }
        try {
            val alphaMethod = View::class.java
                .getDeclaredMethod("setAlpha", Float::class.javaPrimitiveType)
            api.hook(alphaMethod)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    val view = chain.getThisObject() as? View
                    if (view != null) {
                        val bg = view.background
                        if (bg != null && bg.javaClass.name.endsWith("BackgroundBlurDrawable")) {
                            applyPanelBackdropAlpha(bg)
                        }
                        if (view.javaClass.name.contains("UserPanelView")) {
                            adjustPanelViewTree(view)
                        }
                    }
                    result
                }
            Lg.i(TAG, "mounted: android.view.View#setAlpha (sidebar panel color)")
        } catch (t: Throwable) {
            Lg.w(TAG, "mount skipped: View#setAlpha", t)
        }
    }

    /** 扫 WindowManagerGlobal 里已存在的窗口根视图。 */
    private fun adjustExistingPanelWindows() {
        val cls = Class.forName("android.view.WindowManagerGlobal")
        val instance = cls.getMethod("getInstance").invoke(null)
        val field = cls.getDeclaredField("mViews").apply { isAccessible = true }
        val views = field.get(instance) as? List<*> ?: return
        for (v in views) {
            if (v is View) adjustPanelViewTree(v)
        }
    }

    /** 遍历面板子树：命中 blur drawable 就改色，同时把树结构打到日志。 */
    private fun adjustPanelViewTree(root: View) {
        if (!root.javaClass.name.contains("PanelMainView") &&
            !root.javaClass.name.contains("UserPanelView")
        ) {
            return
        }
        if (panelTreeScanned.containsKey(root)) return
        panelTreeScanned[root] = true
        val names = ArrayList<String>()
        fun walk(v: View) {
            names.add(v.javaClass.simpleName)
            val bg = v.background
            if (bg != null && bg.javaClass.name.endsWith("BackgroundBlurDrawable")) {
                applyPanelBackdropAlpha(bg)
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(root)
        logOnce("sidebar-panel-tree", "panel tree=${names.joinToString(",")}")
    }

    /**
     * 侧边栏面板是否走模糊背景由 `utils.b.k()` 决定（= 模糊开关 && 平台高斯等级 && SF 支持）。
     * 任一不满足宿主就退化成实色灰板，强制放行让面板走 blurBgView。
     */
    private fun mountSidebarPanelBlurGateHook(api: XposedInterface, classLoader: ClassLoader) {
        val clazz = try {
            hostForName("com.oplus.smartsidebar.utils.b", classLoader)
        } catch (t: Throwable) {
            Lg.w(TAG, "com.oplus.smartsidebar.utils.b unavailable, panel blur gate skipped")
            return
        }
        try {
            val method = clazz.getDeclaredMethod("k")
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed() as? Boolean ?: false
                    logOnce("sidebar-panel-k", "panel blur gate k()=$result forced true")
                    true
                }
            Lg.i(TAG, "mounted: com.oplus.smartsidebar.utils.b#k (sidebar panel blur gate)")
        } catch (t: Throwable) {
            Lg.w(TAG, "mount skipped: com.oplus.smartsidebar.utils.b#k", t)
        }
    }

    /** 宿主不一定调 setBlurRadius，补一条 draw 挂点，首次绘制时改色。 */
    private fun mountSidebarPanelDrawHook(api: XposedInterface, clazz: Class<*>) {
        try {
            val method = clazz.getDeclaredMethod("draw", Canvas::class.java)
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    logOnce("sidebar-panel-draw", "panel draw hook hit")
                    (chain.getThisObject() as? Drawable)?.let { applyPanelBackdropAlpha(it) }
                    chain.proceed()
                }
            Lg.i(TAG, "mounted: $CLASS_BACKGROUND_BLUR_DRAWABLE#draw (sidebar panel color)")
        } catch (t: Throwable) {
            Lg.w(TAG, "mount skipped: $CLASS_BACKGROUND_BLUR_DRAWABLE#draw", t)
        }
    }

    /**
     * COUI 弹窗统一玻璃：hook [CLASS_COUI_BLUR_BUILDER] 的模糊判定，玻璃开时强制返 true。
     * RoundFrameLayout.onAttachedToWindow 据此自然 applyBlurBackground→设 BackgroundBlurDrawable，
     * 由 B 族 View.setBackground 挂点接住加边缘光学装饰。一个挂点覆盖所有 app 的 COUI 弹窗/对话框。
     */
    private fun mountCouiPopupBlurHook(api: XposedInterface, classLoader: ClassLoader) {
        if (couiPopupMounted) return
        val clazz = try {
            hostForName(CLASS_COUI_BLUR_BUILDER, classLoader)
        } catch (t: Throwable) {
            Lg.i(TAG, "$CLASS_COUI_BLUR_BUILDER unavailable in this process, COUI popup glass skipped")
            return
        }
        try {
            val method = clazz.getMethod(METHOD_USE_BACKGROUND_BLUR)
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (glassEnabled()) {
                        logOnce("coui-popup:force-blur", "COUI popup force background blur on (app glass enabled)")
                        true
                    } else {
                        chain.proceed()
                    }
                }
            couiPopupMounted = true
            Lg.i(TAG, "mounted: $CLASS_COUI_BLUR_BUILDER#$METHOD_USE_BACKGROUND_BLUR (COUI popup glass)")
        } catch (t: Throwable) {
            Lg.e(TAG, "mount FAILED: $CLASS_COUI_BLUR_BUILDER#$METHOD_USE_BACKGROUND_BLUR", t)
        }
        mountCouiBlurColorGates(api, classLoader, clazz)
        mountCouiMaterialGlass(api, classLoader, clazz)
    }

    /**
     * COUI 模糊着色门控：`setBlurEnable` 只在「材质模糊开关 && 跨窗口模糊可用」都真时选透明色，
     * 否则回落实底（夜间 #ff1e1e1e）把模糊整块遮死——表现就是只有边缘高光、没有玻璃面。
     * 三处一起放行：材质开关、跨窗口判定、以及 `setBlurEnable` 入口前把两个字段置真
     * （跨窗口监听回调会按系统真实值把字段改回 false，单靠前两处拦不住）。
     */
    private fun mountCouiBlurColorGates(
        api: XposedInterface,
        classLoader: ClassLoader,
        builder: Class<*>,
    ) {
        try {
            val method = builder.getMethod(METHOD_IS_MATERIAL_BLUR_ENABLED)
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (glassEnabled()) {
                        logOnce("coui-gate:material", "COUI material blur gate forced on")
                        true
                    } else {
                        chain.proceed()
                    }
                }
            Lg.i(TAG, "mounted: $CLASS_COUI_BLUR_BUILDER#$METHOD_IS_MATERIAL_BLUR_ENABLED (COUI blur gate)")
        } catch (t: Throwable) {
            Lg.w(TAG, "mount skipped: $CLASS_COUI_BLUR_BUILDER#$METHOD_IS_MATERIAL_BLUR_ENABLED", t)
        }

        try {
            val clazz = hostForName(CLASS_COUI_UIUTIL_CROSS_WINDOW, classLoader)
            val method = clazz.getMethod(METHOD_CROSS_WINDOW_BLUR, WindowManager::class.java)
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (glassEnabled()) {
                        logOnce("coui-gate:cross-window", "COUI cross-window blur gate forced on")
                        true
                    } else {
                        chain.proceed()
                    }
                }
            Lg.i(TAG, "mounted: $CLASS_COUI_UIUTIL_CROSS_WINDOW#$METHOD_CROSS_WINDOW_BLUR(WindowManager) (COUI blur gate)")
        } catch (t: Throwable) {
            Lg.w(TAG, "mount skipped: $CLASS_COUI_UIUTIL_CROSS_WINDOW#$METHOD_CROSS_WINDOW_BLUR", t)
        }

        try {
            val method = builder
                .getDeclaredMethod(METHOD_SET_BLUR_ENABLE, String::class.java)
                .apply { isAccessible = true }
            val settingField = builder
                .getDeclaredField(FIELD_COUI_SETTING_BLUR_STATE)
                .apply { isAccessible = true }
            val windowField = builder
                .getDeclaredField(FIELD_COUI_WINDOW_BLUR_ENABLE)
                .apply { isAccessible = true }
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (glassEnabled()) {
                        try {
                            val self = chain.getThisObject()
                            logOnce(
                                "coui-gate:set-blur-enable",
                                "COUI blur color gate forced (setting=${settingField.getBoolean(self)}, window=${windowField.getBoolean(self)})",
                            )
                            settingField.setBoolean(self, true)
                            windowField.setBoolean(self, true)
                        } catch (t: Throwable) {
                            Lg.w(TAG, "COUI blur gate field write failed", t)
                        }
                    }
                    chain.proceed()
                }
            Lg.i(TAG, "mounted: $CLASS_COUI_BLUR_BUILDER#$METHOD_SET_BLUR_ENABLE (COUI blur gate)")
        } catch (t: Throwable) {
            Lg.w(TAG, "mount skipped: $CLASS_COUI_BLUR_BUILDER#$METHOD_SET_BLUR_ENABLE", t)
        }
    }

    /**
     * COUI 材质玻璃化：宿主材质用 COLORDODGE（亮色）/ OVERLAY（暗色）配高不透明度 mix 色，
     * 把模糊背板刷成实面色板——玻璃开时改成默认混合 + 透明 blend + 低 alpha 白霜，
     * 并把 240dp 的模糊半径收窄，让背后形体透出来。
     */
    private fun mountCouiMaterialGlass(
        api: XposedInterface,
        classLoader: ClassLoader,
        builder: Class<*>,
    ) {
        try {
            val clazz = hostForName(CLASS_OPLUS_BLUR_PARAM, classLoader)
            val method = clazz.getMethod(
                METHOD_SET_MATERIAL_PARAMS,
                Int::class.javaPrimitiveType,
                FloatArray::class.java,
                FloatArray::class.java,
            )
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (glassEnabled()) {
                        val args = chain.getArgs().toTypedArray()
                        logOnce(
                            "coui-gate:material-params",
                            "COUI material params neutralized (mode=${args[0]}, blend=${args[1]}, mix=${args[2]})",
                        )
                        args[0] = COUI_BLEND_MODE_DEFAULT
                        args[1] = floatArrayOf(0f, 0f, 0f, 0f)
                        args[2] = floatArrayOf(1f, 1f, 1f, COUI_GLASS_FROST_ALPHA)
                        return@intercept chain.proceed(args)
                    }
                    chain.proceed()
                }
            Lg.i(TAG, "mounted: $CLASS_OPLUS_BLUR_PARAM#$METHOD_SET_MATERIAL_PARAMS (COUI material glass)")
        } catch (t: Throwable) {
            Lg.w(TAG, "mount skipped: $CLASS_OPLUS_BLUR_PARAM#$METHOD_SET_MATERIAL_PARAMS", t)
        }

        try {
            val method = builder
                .getDeclaredMethod(METHOD_UPDATE_BLUR_STATE)
                .apply { isAccessible = true }
            val radiusField = builder
                .getDeclaredField(FIELD_COUI_BLUR_RADIUS)
                .apply { isAccessible = true }
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (glassEnabled()) {
                        try {
                            val self = chain.getThisObject()
                            if (self != null) {
                                val cap =
                                    (COUI_GLASS_BLUR_DP * Resources.getSystem().displayMetrics.density).toInt()
                                val before = radiusField.getInt(self)
                                if (before > cap) {
                                    logOnce(
                                        "coui-gate:blur-radius",
                                        "COUI blur radius clamped $before -> $cap",
                                    )
                                    radiusField.setInt(self, cap)
                                }
                            }
                        } catch (t: Throwable) {
                            Lg.w(TAG, "COUI blur radius clamp failed", t)
                        }
                    }
                    chain.proceed()
                }
            Lg.i(TAG, "mounted: $CLASS_COUI_BLUR_BUILDER#$METHOD_UPDATE_BLUR_STATE (COUI blur radius)")
        } catch (t: Throwable) {
            Lg.w(TAG, "mount skipped: $CLASS_COUI_BLUR_BUILDER#$METHOD_UPDATE_BLUR_STATE", t)
        }
    }

    /**
     * 相册专属探针自调用挂载：BlurButtonWrapperView attach/尺寸就绪后由模块自己调
     * `setBackgroundRenderEffect` 换探针，不依赖宿主那条双重门控的调用。
     * 只挂该类自身声明的生命周期方法或构造器，禁 hook 框架 View 基类。
     */
    private fun mountSelfProbeHook(api: XposedInterface, classLoader: ClassLoader) {
        if (selfProbeMounted) return
        val clazz = try {
            hostForName(CLASS_BLUR_BUTTON_WRAPPER, classLoader)
        } catch (t: Throwable) {
            Lg.w(TAG, "$CLASS_BLUR_BUTTON_WRAPPER unavailable, self-probe skipped")
            return
        }
        val setBg = try {
            hostForName(CLASS_VIEW_BG_RENDER_EFFECT, classLoader)
                .getMethod(METHOD_SET_BACKGROUND_RENDER_EFFECT, RenderEffect::class.java, View::class.java)
        } catch (t: Throwable) {
            Lg.w(TAG, "$CLASS_VIEW_BG_RENDER_EFFECT unavailable, self-probe skipped")
            return
        }
        selfProbeSetBg = setBg
        val ownMethods = clazz.declaredMethods
        val onAttach = ownMethods.firstOrNull {
            it.name == "onAttachedToWindow" && it.parameterTypes.isEmpty()
        }
        val onSize = ownMethods.firstOrNull {
            it.name == "onSizeChanged" &&
                it.parameterTypes.size == 4 &&
                it.parameterTypes.all { p -> p == Integer.TYPE }
        }
        val lifecycle = onAttach ?: onSize
        if (lifecycle != null) {
            try {
                lifecycle.isAccessible = true
                api.hook(lifecycle)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val result = chain.proceed()
                        try {
                            (chain.getThisObject() as? View)?.let {
                                scheduleSelfProbe(it)
                                ensureButtonGlass(it)
                            }
                        } catch (t: Throwable) {
                            Lg.w(TAG, "self-probe schedule error", t)
                        }
                        result
                    }
                selfProbeMounted = true
                Lg.i(TAG, "self-probe mounted on ${clazz.name}#${lifecycle.name} (declared)")
                return
            } catch (t: Throwable) {
                Lg.w(TAG, "self-probe lifecycle hook FAILED ${clazz.name}#${lifecycle.name}", t)
            }
        }
        var hooked = 0
        for (ctor in clazz.declaredConstructors) {
            try {
                ctor.isAccessible = true
                api.hook(ctor)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val result = chain.proceed()
                        try {
                            (chain.getThisObject() as? View)?.let { v ->
                                v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                                    override fun onViewAttachedToWindow(attached: View) {
                                        attached.removeOnAttachStateChangeListener(this)
                                        scheduleSelfProbe(attached)
                                        ensureButtonGlass(attached)
                                    }

                                    override fun onViewDetachedFromWindow(detached: View) = Unit
                                })
                            }
                        } catch (t: Throwable) {
                            Lg.w(TAG, "self-probe attach listener error", t)
                        }
                        result
                    }
                hooked++
            } catch (t: Throwable) {
                Lg.w(TAG, "self-probe ctor hook FAILED ${clazz.name}", t)
            }
        }
        selfProbeMounted = hooked > 0
        Lg.i(TAG, "self-probe mounted on ${clazz.name} constructors x$hooked")
    }

    /** 调度自调用探针：挂一次性 preDraw 等首布局，尺寸有效且开关开时装探针。 */
    private fun scheduleSelfProbe(view: View) {
        if (selfProbeScheduled.containsKey(view)) return
        val observer = view.viewTreeObserver
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val current = view.viewTreeObserver
                if (!glassEnabled() || !probeEnabled()) {
                    removeSelfProbeListener(view, this, current, observer)
                    return true
                }
                if (view.width > 1 && view.height > 1) {
                    removeSelfProbeListener(view, this, current, observer)
                    applySelfProbe(view)
                }
                return true
            }
        }
        try {
            observer.addOnPreDrawListener(listener)
            selfProbeScheduled[view] = listener
        } catch (t: Throwable) {
            Lg.w(TAG, "self-probe preDraw add failed", t)
        }
    }

    private fun removeSelfProbeListener(
        view: View,
        listener: ViewTreeObserver.OnPreDrawListener,
        current: ViewTreeObserver,
        fallback: ViewTreeObserver,
    ) {
        selfProbeScheduled.remove(view)
        try {
            (if (current.isAlive) current else fallback).removeOnPreDrawListener(listener)
        } catch (_: Throwable) {
        }
    }

    /** 装探针：取缓存的探针效果，经静态挂载点写进 View 背景；自调用期间旁路 A 族拦截。 */
    private fun applySelfProbe(view: View) {
        val setBg = selfProbeSetBg ?: return
        val effect = cachedProbeEffect(view.width, view.height) ?: run {
            logOnce(
                "probe:size-skip:${view.javaClass.name}",
                "probe:size-skip view=${view.javaClass.name} ${view.width}x${view.height}",
            )
            return
        }
        selfProbeActive = true
        try {
            setBg.invoke(null, effect, view)
            logOnce(
                "probe:self-swap:${view.javaClass.name}",
                "self probe swapped view=${view.javaClass.name} ${view.width}x${view.height}",
            )
        } catch (t: Throwable) {
            logOnce("probe:self-error", "self probe invoke failed: ${t.message}")
        } finally {
            selfProbeActive = false
        }
    }

    /** 探针效果 w×h 编译缓存复用（每尺寸只编译一次 RuntimeShader）。 */
    private fun cachedProbeEffect(width: Int, height: Int): RenderEffect? {
        val key = "${width}x$height"
        probeEffectCache[key]?.let { return it }
        val effect = try {
            AppGlassProbeShader.createEffect(width, height)
        } catch (t: Throwable) {
            logOnce("probe:compile-error", "probe shader compile failed: ${t.message}")
            null
        }
        if (effect != null) {
            if (probeEffectCache.size >= 16) probeEffectCache.clear()
            probeEffectCache[key] = effect
        }
        return effect
    }

    /** 五钮背板玻璃挂载：首见建状态并挂持续 preDraw；重绑时换挂到当前 ViewTreeObserver。 */
    private fun ensureButtonGlass(view: View) {
        val existing = buttonGlassStates[view]
        if (existing != null) {
            try {
                view.viewTreeObserver.removeOnPreDrawListener(existing.listener)
            } catch (_: Throwable) {
            }
            try {
                view.viewTreeObserver.addOnPreDrawListener(existing.listener)
            } catch (t: Throwable) {
                Lg.w(TAG, "button glass preDraw re-add failed", t)
            }
            return
        }
        val state = ButtonGlassState(view)
        buttonGlassStates[view] = state
        try {
            view.viewTreeObserver.addOnPreDrawListener(state.listener)
        } catch (t: Throwable) {
            Lg.w(TAG, "button glass preDraw add failed", t)
        }
    }

    /**
     * preDraw 同步五钮背板玻璃：探针开 → 还原玻璃（探针优先，互斥）；玻璃关 → 还原宿主原 effect；
     * 玻璃开且尺寸就绪 → 施加背板玻璃。
     */
    private fun syncButtonGlass(view: View) {
        val state = buttonGlassStates[view] ?: return
        if (state.compileFailed) return
        // 渲染模式=SF：五钮玻璃四腿全关——已挂的换回宿主原 effect，不再施加
        if (SfGlassChannel.renderMode(api) == Prefs.RENDER_MODE_SF) {
            if (state.applied) restoreButtonGlass(view, state)
            logOnce("sf-gate:button-sync", "sf mode: button glass off (mode=sf entry=syncButtonGlass)")
            return
        }
        if (probeEnabled()) {
            if (state.applied) restoreButtonGlass(view, state)
            return
        }
        if (!glassEnabled()) {
            if (state.applied) restoreButtonGlass(view, state)
            return
        }
        if (state.applied) return
        // 已交给整页挂载器的元素（如带清实底条目的 BlurButtonWrapperView）让位，避免两套状态互抢
        if (PageGlassEngine.isApplied(view)) return
        if (view.width > 1 && view.height > 1) {
            glassifyButton(view, state)
        }
    }

    /** 施加背板玻璃：同 View 复用 shader 实例经静态挂载点写进 View 背景；编译失败转装饰层兜底并停试。 */
    private fun glassifyButton(view: View, state: ButtonGlassState) {
        val setBg = selfProbeSetBg ?: return
        val corner = resolveButtonCornerRadius(view)
        val instance = try {
            state.instance?.also { it.update(view.width, view.height, corner) }
                ?: AppGlassBackdropShader.createInstance(
                    view.width, view.height, corner, cornerIsConic = true,
                )?.also { state.instance = it }
        } catch (t: Throwable) {
            lastGlassCompileError = "${t.javaClass.name}: ${t.message}"
            null
        }
        if (instance == null) {
            state.compileFailed = true
            Lg.w(TAG, "button glass compile failed, fallback decor view=${view.javaClass.name} error=$lastGlassCompileError")
            ensureBDecor(view)
            return
        }
        selfProbeActive = true
        try {
            setBg.invoke(null, instance.effect, view)
            state.applied = true
            registerElement(view, view.javaClass.name, "G")
            logOnce(
                "glass:button:${view.javaClass.name}",
                "button glass applied view=${view.javaClass.name} ${view.width}x${view.height} corner=$corner",
            )
        } catch (t: Throwable) {
            logOnce("glass:button-error", "button glass invoke failed: ${t.message}")
        } finally {
            selfProbeActive = false
        }
    }

    /** 还原宿主原 effect（A 族拦截记录值，无记录 = null 清效果）。 */
    private fun restoreButtonGlass(view: View, state: ButtonGlassState) {
        val setBg = selfProbeSetBg ?: return
        val orig = lastHostEffect[view]
        selfProbeActive = true
        try {
            setBg.invoke(null, orig, view)
            state.applied = false
            logOnce(
                "glass:button-restore:${view.javaClass.name}",
                "button glass restored view=${view.javaClass.name} origEffect=${if (orig == null) "null" else "held"}",
            )
        } catch (t: Throwable) {
            logOnce("glass:button-restore-error", "button glass restore failed: ${t.message}")
        } finally {
            selfProbeActive = false
        }
    }

    /** 最近一次背板 shader 编译失败全文（compile failed 日志回显真凶）。 */
    @Volatile
    internal var lastGlassCompileError: String? = null
        private set

    /** 外部（页挂载器）编译失败时回填真凶，compile failed 日志统一从 [lastGlassCompileError] 取。 */
    internal fun noteGlassCompileError(t: Throwable) {
        lastGlassCompileError = "${t.javaClass.name}: ${t.message}"
    }

    /** 五钮换回专用：复用实例按当前尺寸/圆角热更 uniform；无实例则退回编译缓存。 */
    private fun freshButtonEffect(view: View, state: ButtonGlassState): RenderEffect? {
        val instance = state.instance ?: return cachedGlassEffect(
            view.width, view.height, resolveButtonCornerRadius(view),
        )
        instance.update(view.width, view.height, resolveButtonCornerRadius(view))
        return instance.effect
    }

    /** 背板玻璃效果 w×h×corner 编译缓存（失败不缓存，由 [ButtonGlassState.compileFailed] 停试）。 */
    internal fun cachedGlassEffect(width: Int, height: Int, cornerRadius: Float): RenderEffect? {
        val key = "${width}x$height@${cornerRadius.toInt()}"
        glassEffectCache[key]?.let { return it }
        val effect = try {
            AppGlassBackdropShader.createEffect(width, height, cornerRadius, cornerIsConic = true)
        } catch (t: Throwable) {
            lastGlassCompileError = "${t.javaClass.name}: ${t.message}"
            null
        }
        if (effect != null) {
            if (glassEffectCache.size >= 16) glassEffectCache.clear()
            glassEffectCache[key] = effect
        }
        return effect
    }

    /**
     * 五钮圆角解析：outline provider 优先（ColorOS 钮多为胶囊/圆钮）；
     * 兜底短边 ≤96px 取 min/2（胶囊），大元素取短边×0.3（防圆团）。
     */
    internal fun resolveButtonCornerRadius(view: View): Float {
        val w = view.width
        val h = view.height
        val short = minOf(w, h).toFloat()
        try {
            val outline = Outline()
            view.outlineProvider.getOutline(view, outline)
            val r = outline.radius
            if (r > 0f && r <= short) return r
        } catch (_: Throwable) {
        }
        return if (short <= 96f) short * 0.5f else short * 0.3f
    }

    /** A 族拦截体：登记元素；记档宿主原 effect；已玻璃化元素被覆写时换回玻璃；探针开关开时换探针。 */
    private fun aFamilyIntercept(chain: XposedInterface.Chain): Any? {
        try {
            if (selfProbeActive) return chain.proceed()
            val view = try {
                chain.getArg(1) as? View
            } catch (t: Throwable) {
                null
            }
            if (view != null) {
                // 宿主原 effect 记档：本调用经上方旁路 return 后必来自宿主，arg0 即还原值
                val orig = try {
                    chain.getArg(0) as? RenderEffect
                } catch (t: Throwable) {
                    null
                }
                lastHostEffect[view] = orig
                logOnce(
                    "afam:${view.javaClass.name}:${view.width}x${view.height}",
                    "a-family call view=${view.javaClass.name} ${view.width}x${view.height} effect=${orig != null}",
                )
                // 渲染模式=SF：A 族四腿全关——不登记/不挂玻璃/不换探针，放行宿主原调用；
                // 已挂的由 preDraw 同步门（syncButtonGlass / syncPageGlass）还原
                if (SfGlassChannel.renderMode(api) == Prefs.RENDER_MODE_SF) {
                    logOnce(
                        "sf-gate:a-family",
                        "sf mode: A-family four-leg off (mode=sf entry=setBackgroundRenderEffect)",
                    )
                    return chain.proceed()
                }
                if (glassEnabled()) {
                    // hideHost 条目（宿主自身是模糊层）不登记成玻璃元素，避免污染点选表
                    val matched = GlassElementRegistry.matchAnchor(view)
                    val hideHost = matched?.let { (it.overrides["hideHost"] ?: 0f) >= 0.5f } == true
                    if (hideHost) {
                        // 吞掉宿主的模糊施加：只靠 alpha=0 会被宿主动画改回来，玻璃采到的仍是糊背板
                        logOnce(
                            "hide-host:swallow:${view.javaClass.name}",
                            "hide host effect swallowed view=${view.javaClass.name} ${view.width}x${view.height}",
                        )
                        return null
                    }
                    // 容器内子项：宿主材质模糊压在容器玻璃上会画出一块块暗底，玻璃开时整块吞掉
                    val swallowHostEffect =
                        matched?.let { (it.overrides["swallowHostEffect"] ?: 0f) >= 0.5f } == true
                    if (swallowHostEffect) {
                        // 宿主材质底（setBackgroundColor(0) 的透明底）会留成黑底，一并摘掉
                        try {
                            if (view.background != null) view.background = null
                        } catch (_: Throwable) {
                        }
                        logOnce(
                            "host-effect:swallow:${view.javaClass.name}",
                            "host material effect swallowed view=${view.javaClass.name} ${view.width}x${view.height}",
                        )
                        return null
                    }
                    registerElement(view, view.javaClass.name, "A")
                    val state = buttonGlassStates[view]
                    if (state != null && state.applied && !state.compileFailed && !probeEnabled()) {
                        // 宿主覆写已玻璃化元素：换回玻璃（复用实例热更 uniform；宿主新值已记档）
                        freshButtonEffect(view, state)
                            ?.let { glass ->
                                val args = chain.getArgs().toTypedArray()
                                args[0] = glass
                                logOnce(
                                    "glass:remount:${view.javaClass.name}",
                                    "button glass remount view=${view.javaClass.name}",
                                )
                                return chain.proceed(args)
                            }
                    }
                    if (switchKey == Prefs.KEY_GALLERY_GLASS && probeEnabled()) {
                        val probe = cachedProbeEffect(view.width, view.height)
                        if (probe != null) {
                            val args = chain.getArgs().toTypedArray()
                            args[0] = probe
                            logOnce(
                                "probe:swap:${view.javaClass.name}",
                                "A probe swapped view=${view.javaClass.name} ${view.width}x${view.height}",
                            )
                            return chain.proceed(args)
                        }
                        logOnce(
                            "probe:size-skip:${view.javaClass.name}",
                            "probe:size-skip view=${view.javaClass.name} ${view.width}x${view.height}",
                        )
                    }
                }
                // 整页玻璃元素被宿主覆写：换回挂载器玻璃（实例热更；记档已在上方完成）
                if (PageGlassEngine.isApplied(view)) {
                    PageGlassEngine.freshGlassEffect(view)
                        ?.let { glass ->
                            val args = chain.getArgs().toTypedArray()
                            args[0] = glass
                            logOnce(
                                "page-remount:${view.javaClass.name}",
                                "page glass remount view=${view.javaClass.name}",
                            )
                            return chain.proceed(args)
                        }
                }
            }
        } catch (t: Throwable) {
            Lg.e(TAG, "A-family intercept error", t)
        }
        return chain.proceed()
    }

    /** B 族拦截体：登记元素并确保边缘装饰层挂载（装饰随 App 玻璃开关启停，preDraw 同步）。 */
    private fun bFamilyIntercept(chain: XposedInterface.Chain): Any? {
        try {
            // 渲染模式=SF：B 族四腿全关——不登记/不挂装饰层，放行宿主原调用；
            // 已挂装饰由 preDraw 同步门（syncBDecor）摘除
            if (SfGlassChannel.renderMode(api) == Prefs.RENDER_MODE_SF) {
                logOnce(
                    "sf-gate:b-family",
                    "sf mode: B-family four-leg off (mode=sf entry=View.setBackground)",
                )
                return chain.proceed()
            }
            val view = chain.getThisObject() as? View
            // 背景变更 = 点选引擎扫描触发信号（引擎自查总闸与扫描节流）
            if (view != null) PageGlassEngine.onHostBackgroundSet(view)
            if (glassEnabled()) {
                val hideHost = view != null && GlassElementRegistry.matchAnchor(view)
                    ?.let { (it.overrides["hideHost"] ?: 0f) >= 0.5f } == true
                if (hideHost && view != null) {
                    // 宿主模糊层：连 SF 模糊背景也不给挂，否则玻璃采到的仍是糊背板
                    logOnce(
                        "hide-host:bg-swallow:${view.javaClass.name}",
                        "hide host background swallowed view=${view.javaClass.name}",
                    )
                    return null
                }
                val bg = try {
                    chain.getArg(0) as? Drawable
                } catch (t: Throwable) {
                    null
                }
                val bgCls = bg?.javaClass?.name
                if (view != null && bg != null && bgCls != null &&
                    (bgCls == CLASS_BACKGROUND_BLUR_DRAWABLE || bgCls.endsWith("BackgroundBlurDrawable"))
                ) {
                    logOnce(
                        "b-blur:${view.javaClass.name}",
                        "b blur view=${view.javaClass.name} bg=$bgCls parent=${view.parent?.javaClass?.name}",
                    )
                    // 面板背景只挂装饰层：宿主 SF 模糊是跨窗口的，窗口内 RenderEffect 采样不到背板
                    val backdropEntry = GlassElementRegistry.peekAnchor(view)
                    val panelBackdrop = backdropEntry != null &&
                        (backdropEntry.overrides["panelBackdropDecor"] ?: 0f) >= 0.5f
                    registerElement(view, view.javaClass.name, "B")
                    if (panelBackdrop) {
                        applyPanelBackdropAlpha(bg)
                        logOnce(
                            "b-panel:${view.javaClass.name}",
                            "b panel backdrop decor view=${view.javaClass.name} (host sf blur kept)",
                        )
                    }
                    ensureBDecor(view)
                }
            }
        } catch (t: Throwable) {
            Lg.e(TAG, "B-family intercept error", t)
        }
        return chain.proceed()
    }

    /** 页面引擎命中面板背景条目时回调：打印背景类型并去灰。 */
    internal fun onPanelBackdropHit(view: View) {
        val bg = view.background
        logOnce(
            "sidebar-panel-bg",
            "panel view=${view.javaClass.name} bg=${bg?.javaClass?.name}",
        )
        if (bg != null && bg.javaClass.name.endsWith("BackgroundBlurDrawable")) {
            applyPanelBackdropAlpha(bg)
        }
        try {
            view.javaClass
                .getMethod("setCardBackgroundColor", Int::class.javaPrimitiveType)
                .invoke(view, 0)
            logOnce("sidebar-panel-clear", "panel card background cleared")
        } catch (_: Throwable) {
        }
    }

    /**
     * 面板底色压到半透明：宿主 surface 色不透明度太高，SF 跨窗口模糊透不出来，
     * 面板看起来就是一坨实色。C16 的 drawable 用 `mBlurColor` + `setBlurColor`，没有 getColor。
     */
    private fun applyPanelBackdropAlpha(bg: Drawable) {
        if (panelAlphaAdjusted.containsKey(bg)) return
        panelAlphaAdjusted[bg] = true
        try {
            val cls = bg.javaClass
            val field = cls.getDeclaredField("mBlurColor").apply { isAccessible = true }
            val cur = field.getInt(bg)
            val alpha = (cur ushr 24) and 0xFF
            val newColor = cur and 0x00FFFFFF
            val applied = try {
                cls.getMethod("setBlurColor", Int::class.javaPrimitiveType).invoke(bg, newColor)
                true
            } catch (_: Throwable) {
                field.setInt(bg, newColor)
                bg.invalidateSelf()
                true
            }
            if (applied) {
                logOnce(
                    "sidebar-panel-alpha",
                    "panel blur color alpha $alpha -> 0",
                )
            }
        } catch (t: Throwable) {
            Lg.w(TAG, "panel color alpha adjust failed", t)
        }
    }

    /** B 族装饰层挂载：首次建状态并挂 preDraw 监听；重绑时换挂到当前 ViewTreeObserver。 */
    internal fun ensureBDecor(view: View) {
        val existing = bDecorStates[view]
        if (existing != null) {
            try {
                view.viewTreeObserver.removeOnPreDrawListener(existing.listener)
            } catch (_: Throwable) {
            }
            try {
                view.viewTreeObserver.addOnPreDrawListener(existing.listener)
            } catch (t: Throwable) {
                Lg.w(TAG, "preDraw listener re-add failed", t)
            }
            return
        }
        val state = BDecorState(view)
        bDecorStates[view] = state
        try {
            view.viewTreeObserver.addOnPreDrawListener(state.listener)
        } catch (t: Throwable) {
            Lg.w(TAG, "preDraw listener add failed", t)
        }
    }

    /** preDraw 同步装饰层：开关开 → 补挂 overlay 并跟随尺寸；开关关 → 摘除。 */
    private fun syncBDecor(view: View) {
        val state = bDecorStates[view] ?: return
        // 渲染模式=SF：B 族装饰层四腿全关——已挂的摘除 overlay，不再补挂
        if (SfGlassChannel.renderMode(api) == Prefs.RENDER_MODE_SF) {
            if (state.overlayAdded) {
                try {
                    view.overlay.remove(state.drawable)
                } catch (_: Throwable) {
                }
                state.overlayAdded = false
            }
            logOnce("sf-gate:decor-sync", "sf mode: B decor off (mode=sf entry=syncBDecor)")
            return
        }
        if (!glassEnabled() && !PageGlassEngine.pageGlassEnabled()) {
            if (state.overlayAdded) {
                try {
                    view.overlay.remove(state.drawable)
                } catch (_: Throwable) {
                }
                state.overlayAdded = false
            }
            return
        }
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return
        if (w != state.lastW || h != state.lastH) {
            state.lastW = w
            state.lastH = h
            state.drawable.bounds = Rect(0, 0, w, h)
            try {
                val outline = Outline()
                view.outlineProvider?.getOutline(view, outline)
                if (outline.radius > 0f) state.drawable.setCornerRadiusPx(outline.radius)
            } catch (_: Throwable) {
            }
        }
        if (!state.overlayAdded) {
            try {
                view.overlay.add(state.drawable)
                state.overlayAdded = true
                logOnce(
                    "b-decor:${view.javaClass.name}",
                    "B decor overlay added view=${view.javaClass.name} ${w}x${h}",
                )
            } catch (t: Throwable) {
                Lg.w(TAG, "overlay add failed", t)
            }
        }
    }

    /** 把命中元素按 [viewClass] 登记进组件清单（view 与背景 drawable 双键，任一命中都能按组件取预设）。 */
    internal fun registerElement(view: View, viewClass: String, family: String) {
        val viewKey = System.identityHashCode(view)
        if (boundElements.add(viewKey)) {
            if (boundElements.size > 512) boundElements.clear()
            GlassRegistry.bind(viewKey, view, viewClass)
            logOnce("view:$viewClass", "glass element [$family] view=$viewClass w=${view.width} h=${view.height}")
        }
        val bg = try {
            view.background
        } catch (t: Throwable) {
            null
        } ?: return
        val bgKey = System.identityHashCode(bg)
        if (boundElements.add(bgKey)) {
            if (boundElements.size > 512) boundElements.clear()
            GlassRegistry.bind(bgKey, bg, viewClass)
        }
    }

    /** A 族静态挂载点句柄（整页挂载器写 View 背景玻璃用；未解析时返回 null）。 */
    internal fun glassSetBgMethod(): Method? = selfProbeSetBg

    /** 经静态挂载点施加玻璃 effect（旁路 A 族拦截，防把玻璃自身记档成宿主原值）。 */
    internal fun applyGlassEffect(view: View, effect: RenderEffect): Boolean {
        val setBg = selfProbeSetBg ?: return false
        selfProbeActive = true
        return try {
            setBg.invoke(null, effect, view)
            true
        } catch (t: Throwable) {
            Lg.w(TAG, "applyGlassEffect failed view=${view.javaClass.name}", t)
            false
        } finally {
            selfProbeActive = false
        }
    }

    /** 还原宿主原 effect（A 族拦截记档值；无记录 = null 清效果）。 */
    internal fun restoreHostEffect(view: View): Boolean {
        val setBg = selfProbeSetBg ?: return false
        val orig = lastHostEffect[view]
        selfProbeActive = true
        return try {
            setBg.invoke(null, orig, view)
            true
        } catch (t: Throwable) {
            Lg.w(TAG, "restoreHostEffect failed view=${view.javaClass.name}", t)
            false
        } finally {
            selfProbeActive = false
        }
    }

    /** App 玻璃材质参数快照（与设置页材质参数同源）。 */
    internal data class AppGlassMaterial(
        val highlight: Float,
        val highlightWidth: Float,
        val highlightFalloff: Float,
        val highlightFloor: Float,
        val highlightEnhance: Boolean,
        val lightAngleRad: Float,
        val vibrancy: Float,
        val depth: Float,
        val dispersion: Float,
    )

    @Volatile
    private var cachedAppMaterial: AppGlassMaterial? = null

    @Volatile
    private var cachedAppMaterialAt = 0L

    private const val APP_MATERIAL_TTL_MS = 1000L

    /** 读 App 玻璃材质参数（1s TTL 缓存；prefs 不可用回默认值）。 */
    internal fun appGlassMaterial(): AppGlassMaterial {
        val now = SystemClock.uptimeMillis()
        cachedAppMaterial?.let { if (now - cachedAppMaterialAt < APP_MATERIAL_TTL_MS) return it }
        val m = try {
            val prefs = api?.let { Prefs.read(it) }
            if (prefs == null) {
                defaultAppMaterial()
            } else {
                AppGlassMaterial(
                    highlight = prefs.getFloat(Prefs.KEY_HIGHLIGHT, Prefs.DEFAULT_HIGHLIGHT),
                    highlightWidth = prefs.getFloat(Prefs.KEY_HIGHLIGHT_WIDTH, Prefs.DEFAULT_HIGHLIGHT_WIDTH),
                    highlightFalloff = prefs.getFloat(Prefs.KEY_HIGHLIGHT_FALLOFF, Prefs.DEFAULT_HIGHLIGHT_FALLOFF),
                    highlightFloor = prefs.getFloat(Prefs.KEY_HIGHLIGHT_FLOOR, Prefs.DEFAULT_HIGHLIGHT_FLOOR),
                    highlightEnhance = Prefs.readFloatCompat(
                        prefs,
                        Prefs.KEY_HIGHLIGHT_ENHANCE,
                        if (Prefs.DEFAULT_HIGHLIGHT_ENHANCE) 1f else 0f,
                    ) > 0.5f,
                    lightAngleRad = Math.toRadians(
                        prefs.getFloat(Prefs.KEY_LIGHT_ANGLE, Prefs.DEFAULT_LIGHT_ANGLE).toDouble(),
                    ).toFloat(),
                    vibrancy = prefs.getFloat(Prefs.KEY_VIBRANCY, Prefs.DEFAULT_VIBRANCY).coerceIn(1f, 3f),
                    depth = prefs.getFloat(Prefs.KEY_DEPTH, Prefs.DEFAULT_DEPTH),
                    dispersion = prefs.getFloat(Prefs.KEY_DISPERSION, Prefs.DEFAULT_DISPERSION),
                )
            }
        } catch (t: Throwable) {
            Lg.w(TAG, "app material read failed, use defaults", t)
            defaultAppMaterial()
        }
        cachedAppMaterial = m
        cachedAppMaterialAt = now
        return m
    }

    private fun defaultAppMaterial() = AppGlassMaterial(
        highlight = Prefs.DEFAULT_HIGHLIGHT,
        highlightWidth = Prefs.DEFAULT_HIGHLIGHT_WIDTH,
        highlightFalloff = Prefs.DEFAULT_HIGHLIGHT_FALLOFF,
        highlightFloor = Prefs.DEFAULT_HIGHLIGHT_FLOOR,
        highlightEnhance = Prefs.DEFAULT_HIGHLIGHT_ENHANCE,
        lightAngleRad = Math.toRadians(Prefs.DEFAULT_LIGHT_ANGLE.toDouble()).toFloat(),
        vibrancy = Prefs.DEFAULT_VIBRANCY,
        depth = Prefs.DEFAULT_DEPTH,
        dispersion = Prefs.DEFAULT_DISPERSION,
    )

    /** 玻璃开关（TTL [SWITCH_TTL_MS] 重读，改动无需重启目标 App）。 */
    private fun glassEnabled(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - cachedSwitchAtMs > SWITCH_TTL_MS) {
            cachedSwitchAtMs = now
            val before = cachedSwitch
            cachedSwitch = try {
                api?.let { Prefs.read(it).getBoolean(switchKey, switchDefault) } ?: false
            } catch (t: Throwable) {
                Lg.w(TAG, "prefs read $switchKey failed, default false", t)
                false
            }
            val shouldLog = cachedSwitch != before || !switchLogged
            switchLogged = true
            if (shouldLog) Lg.i(TAG, "switch $switchKey = $cachedSwitch")
        }
        return cachedSwitch
    }

    /** 探针开关（TTL [SWITCH_TTL_MS] 重读，语义同 [glassEnabled]）。 */
    private fun probeEnabled(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - cachedProbeAtMs > SWITCH_TTL_MS) {
            cachedProbeAtMs = now
            val before = cachedProbe
            cachedProbe = try {
                api?.let {
                    Prefs.read(it).getBoolean(Prefs.KEY_GALLERY_SHADER_PROBE, Prefs.DEFAULT_GALLERY_SHADER_PROBE)
                } ?: false
            } catch (t: Throwable) {
                Lg.w(TAG, "prefs read ${Prefs.KEY_GALLERY_SHADER_PROBE} failed, default false", t)
                false
            }
            val shouldLog = cachedProbe != before || !probeLogged
            probeLogged = true
            if (shouldLog) Lg.i(TAG, "switch ${Prefs.KEY_GALLERY_SHADER_PROBE} = $cachedProbe")
        }
        return cachedProbe
    }

    /** 同类日志只打一次（挂载期/首命中诊断，防高频拦截刷屏）。 */
    private fun logOnce(key: String, msg: String) {
        if (!loggedClasses.add(key)) return
        Lg.i(TAG, msg)
    }

    // 宿主 ClassLoader 加载 hide/宿主类：模块类做 caller 会按模块签名判 hidden API 名单被拦成 CNFE
    private fun hostForName(name: String, fallbackLoader: ClassLoader?): Class<*> {
        fallbackLoader?.let { cl ->
            try {
                return Class.forName(name, false, cl)
            } catch (_: ClassNotFoundException) {
            }
        }
        return Class.forName(name)
    }
}
