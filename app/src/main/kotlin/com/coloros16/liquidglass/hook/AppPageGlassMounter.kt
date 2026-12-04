package com.coloros16.liquidglass.hook

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Path
import android.graphics.RenderEffect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.VectorDrawable
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import com.coloros16.liquidglass.config.GlassElementEntry
import com.coloros16.liquidglass.config.GlassElementRegistry
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.entry.XposedEntry
import com.coloros16.liquidglass.hook.spec.EngineLog
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.sf.SfGlassChannel
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 点选元素玻璃挂载引擎：按 [GlassElementRegistry] 固化表匹配 View 树并挂背板玻璃。
 *
 * - 触发：Activity.onResume（进页）+ View.setBackground（背景变更信号），延迟一帧到 idle 扫描；
 *   固化写入后经 [rescanNow] 立即热挂。
 * - 匹配：类名全等 + id（含包）+ 父链 + 尺寸区间（[GlassElementRegistry.matchAnchor]）。
 * - 挂载：全部条目走背景 RenderEffect 直挂（[AppGlassHook.applyGlassEffect] 通道）。
 * - 抑制：条目 suppressMode 驱动——THROAT = 族类 onDraw 架抑制桥 + 咽喉方法条件化跳过
 *   （仅已玻璃化宿主抑制，未命中元素自绘照常）；FULL = 该类 onDraw 对已挂玻璃宿主整段跳过。
 * - 旧形态规则自动发现降为候选提示：命中形态但未固化 → 只打节流日志，不挂。
 */
object PageGlassEngine {

    private const val TAG = "AppPageGlass"

    private const val SWITCH_TTL_MS = 500L

    private const val SCAN_MIN_INTERVAL_MS = 500L

    /** 锚类出现补扫合并窗口：布局动画里尺寸逐帧变也只补扫一次。 */
    private const val ANCHOR_SCAN_MIN_INTERVAL_MS = 250L

    private const val MAX_SCAN_DEPTH = 40

    private const val MAX_SCAN_NODES = 3000

    private const val GUARD_THROTTLE_MS = 2000L

    /** 候选提示最小短边（dp）：挡 divider / 小图标底。 */
    private const val MIN_SHORT_EDGE_DP = 24f

    /** 页卡圆角链兜底值（dp）：不按短边比例（钮观感），大卡套小圆角会画成大胶囊角。 */
    private const val DEFAULT_CORNER_DP = 28f

    /** 旧整页开关键（读兼容；总闸 [Prefs.KEY_ELEMENT_GLASS_ENABLE] 与之 OR）。 */
    private val COMPAT_SWITCH_KEYS = mapOf(
        XposedEntry.PACKAGE_ASSISTANT_SCREEN to Prefs.KEY_ASSISTANT_PAGE_GLASS,
        XposedEntry.PACKAGE_QUICK_SEARCH_BOX to Prefs.KEY_QUICK_SEARCH_PAGE_GLASS,
    )

    /** 按 App 玻璃开关：用户在玻璃页开「相册/速览/搜索/计算器/侧边栏」即驱动本进程页玻璃，不必另开总闸。 */
    private val APP_SWITCH_KEYS = mapOf(
        XposedEntry.PACKAGE_GALLERY to Prefs.KEY_GALLERY_GLASS,
        XposedEntry.PACKAGE_CALCULATOR to Prefs.KEY_CALCULATOR_GLASS,
        XposedEntry.PACKAGE_SMART_SIDEBAR to Prefs.KEY_SMART_SIDEBAR_GLASS,
        XposedEntry.PACKAGE_ASSISTANT_SCREEN to Prefs.KEY_ASSISTANT_SCREEN_GLASS,
        XposedEntry.PACKAGE_QUICK_SEARCH_BOX to Prefs.KEY_QUICK_SEARCH_GLASS,
        XposedEntry.PACKAGE_CALENDAR to Prefs.KEY_CALENDAR_GLASS,
        XposedEntry.PACKAGE_NOTE to Prefs.KEY_NOTE_GLASS,
        XposedEntry.PACKAGE_WEATHER to Prefs.KEY_WEATHER_GLASS,
    )

    private val COMPAT_SWITCH_DEFAULTS = mapOf(
        Prefs.KEY_ASSISTANT_PAGE_GLASS to Prefs.DEFAULT_ASSISTANT_PAGE_GLASS,
        Prefs.KEY_QUICK_SEARCH_PAGE_GLASS to Prefs.DEFAULT_QUICK_SEARCH_PAGE_GLASS,
    )

    private var api: XposedInterface? = null

    private var hostClassLoader: ClassLoader? = null

    @Volatile
    private var compatSwitchKey: String? = null

    @Volatile
    private var compatSwitchDefault: Boolean = false

    @Volatile
    private var appSwitchKey: String? = null

    @Volatile
    private var cachedSwitch = false

    @Volatile
    private var cachedSwitchAtMs = 0L

    @Volatile
    private var switchLogged = false

    @Volatile
    private var lastScanAtMs = 0L

    private var anchorScanAtMs = 0L

    private var anchorScanPending = false

    private var hooksMounted = false

    /** 填充抑制桥：已玻璃化宿主 set（同线程顺序调用，onDraw 返回即清）。 */
    private val suppressHost = ThreadLocal<View?>()

    /** 已挂 onDraw 桥 / 咽喉 hook 的目标（按类名去重，registry 增量补挂）。 */
    private val onDrawBridged = ConcurrentHashMap.newKeySet<String>()

    private val throatHooked = ConcurrentHashMap.newKeySet<String>()

    private class PageGlassState(view: View, var entry: GlassElementEntry) {
        val viewRef = WeakReference(view)
        var applied = false
        var compileFailed = false
        var logged = false
        var lastShape: GlassShape? = null
        var instance: AppGlassBackdropShader.Instance? = null
        /** 被清掉的宿主不透明底（原 drawable），开关关/元素退役时还原。 */
        var clearedBg: Drawable? = null
        var bgCleared = false
        val listener = ViewTreeObserver.OnPreDrawListener {
            viewRef.get()?.let { syncPageGlass(it) }
            true
        }
    }

    /**
     * 玻璃形状相对节点的几何：节点尺寸 + 形状尺寸 + 形状中心偏移。
     * 容器里居中的胶囊（节点有左右留白）或宿主背景自带的圆形，都要用形状而不是整个节点。
     */
    internal class GlassShape(
        val nodeW: Int,
        val nodeH: Int,
        val w: Int,
        val h: Int,
        val ox: Float,
        val oy: Float,
    ) {
        fun sameAs(o: GlassShape?): Boolean = o != null &&
            nodeW == o.nodeW && nodeH == o.nodeH && w == o.w && h == o.h &&
            kotlin.math.abs(ox - o.ox) < 1f && kotlin.math.abs(oy - o.oy) < 1f

        override fun toString(): String = "node=${nodeW}x$nodeH shape=${w}x$h off=${ox.toInt()},${oy.toInt()}"
    }

    /** 已挂载/在同步的控件（全主线程访问：扫描 / preDraw / setBackground 均 UI 线程）。 */
    private val states = WeakHashMap<View, PageGlassState>()

    /** 宿主模糊层（hideHost 条目）：原 alpha 记档，玻璃关/条目失效时还原。 */
    private val hiddenHosts = WeakHashMap<View, Float>()

    /** hideHost 逐帧复位监听：宿主会把 alpha 动画改回来，绘制前再压回 0。 */
    private val hiddenHostListeners = WeakHashMap<View, ViewTreeObserver.OnPreDrawListener>()

    /** 近期扫描过的窗口根（rescanNow 热挂目标）。 */
    private val knownRoots = ArrayList<WeakReference<View>>()

    private val loggedKeys = ConcurrentHashMap.newKeySet<String>()

    private val diagAtMs = ConcurrentHashMap<String, Long>()

    fun install(api: XposedInterface, classLoader: ClassLoader, packageName: String) {
        this.api = api
        this.hostClassLoader = classLoader
        compatSwitchKey = COMPAT_SWITCH_KEYS[packageName]
        compatSwitchKey?.let { compatSwitchDefault = COMPAT_SWITCH_DEFAULTS[it] ?: false }
        appSwitchKey = APP_SWITCH_KEYS[packageName]
        GlassElementRegistry.attach(api)
        EngineLog.attach { Prefs.read(api) }
        if (hooksMounted) return
        hooksMounted = true
        Lg.i(TAG, "installing page glass engine into $packageName (compat switch=$compatSwitchKey)")
        EngineLog.log("PageGlass", "install pkg=$packageName compatSwitch=$compatSwitchKey")
        mountResumeScanHook(api)
        mountAnchorAppearHooks(api)
        precompileSelfCheck()
        ensureRuntimeHooks()
    }

    /** install 期预编译自检：固定样例触发 shader 编译，装机日志直接见编译真凶。 */
    private fun precompileSelfCheck() {
        try {
            val effect = AppGlassBackdropShader.createEffect(100, 100, 20f, cornerIsConic = true)
            if (effect != null) {
                Lg.i(TAG, "page shader precompile OK")
            } else {
                Lg.w(TAG, "page shader precompile skipped: createEffect returned null")
            }
        } catch (t: Throwable) {
            Lg.w(TAG, "page shader precompile failed: ${t.javaClass.name}: ${t.message}")
        }
    }

    /** 固化表增量补挂：启用条目需要的 onDraw 桥与咽喉 hook（已挂的类跳过）。 */
    fun ensureRuntimeHooks() {
        for (cls in GlassElementRegistry.suppressedClasses()) ensureOnDrawBridge(cls)
        for (entry in GlassElementRegistry.enabledThroats()) ensureThroatHook(entry)
    }

    /** 抑制桥：条目类 onDraw 前置——FULL 整段跳过 / THROAT 架桥（无命中零干预）。 */
    private fun ensureOnDrawBridge(clsName: String) {
        if (!onDrawBridged.add(clsName)) {
            logGuard("guard:bridge-already:$clsName", "onDraw bridge skipped: already mounted $clsName", fullDetail = true)
            return
        }
        val cl = hostClassLoader ?: run {
            logGuard("guard:bridge-cl-null", "onDraw bridge skipped: classloader missing $clsName", fullDetail = true)
            return
        }
        val clazz = try {
            hostForName(clsName, cl)
        } catch (t: Throwable) {
            Lg.w(TAG, "$clsName unavailable, onDraw bridge skipped")
            return
        }
        try {
            val onDraw = clazz.getMethod("onDraw", Canvas::class.java)
            api?.hook(onDraw)
                ?.setExceptionMode(ExceptionMode.PROTECTIVE)
                ?.intercept { chain ->
                    val view = chain.getThisObject() as? View
                    var suppressFull = false
                    var bridge = false
                    if (view != null && pageGlassEnabled()) {
                        val entry = GlassElementRegistry.matchAnchor(view)
                        if (entry != null && isApplied(view)) {
                            when (entry.suppressMode) {
                                GlassElementEntry.SUPPRESS_FULL -> suppressFull = true
                                GlassElementEntry.SUPPRESS_THROAT -> bridge = true
                            }
                        }
                    }
                    when {
                        suppressFull -> {
                            logPageDiag(
                                "page-suppress-full:${view?.javaClass?.name}",
                                "onDraw full suppressed view=${view?.javaClass?.name}",
                                2000L,
                            )
                            null
                        }
                        bridge -> {
                            suppressHost.set(view)
                            try {
                                chain.proceed()
                            } finally {
                                suppressHost.remove()
                            }
                        }
                        else -> chain.proceed()
                    }
                }
            Lg.i(TAG, "mounted onDraw suppression bridge: $clsName")
        } catch (t: Throwable) {
            onDrawBridged.remove(clsName)
            Lg.w(TAG, "onDraw bridge hook FAILED $clsName", t)
        }
    }

    /** 咽喉抑制：条目提供的方法签名锚全部命中才挂（防混淆错位），锚不过则不挂。 */
    private fun ensureThroatHook(entry: GlassElementEntry) {
        val clsName = entry.throatClass ?: run {
            logGuard("guard:throat-null", "fill suppression skipped: throatClass null label=${entry.label}")
            return
        }
        if (!throatHooked.add(clsName)) {
            logGuard("guard:throat-already:$clsName", "fill suppression skipped: already mounted $clsName", fullDetail = true)
            return
        }
        val cl = hostClassLoader ?: run {
            logGuard("guard:throat-cl-null", "fill suppression skipped: classloader missing $clsName", fullDetail = true)
            return
        }
        val clazz = try {
            hostForName(clsName, cl)
        } catch (t: Throwable) {
            Lg.w(TAG, "$clsName unavailable, fill suppression skipped")
            return
        }
        try {
            val anchors = parseThroatAnchors(entry.throatSignature, entry.throatMethod, clazz, cl)
            val primary = anchors.first()
            api?.hook(primary)
                ?.setExceptionMode(ExceptionMode.PROTECTIVE)
                ?.intercept { chain ->
                    val host = suppressHost.get()
                    if (host != null) {
                        logPageDiag(
                            "page-suppress:${host.javaClass.name}",
                            "fill suppressed view=${host.javaClass.name}",
                            2000L,
                        )
                        null
                    } else {
                        chain.proceed()
                    }
                }
            Lg.i(TAG, "mounted fill suppression: $clsName#${primary.name} (anchors=${anchors.size} OK)")
        } catch (t: Throwable) {
            throatHooked.remove(clsName)
            Lg.w(TAG, "fill suppression hook FAILED $clsName: ${t.message}")
        }
    }

    /** 解析咽喉锚串："name(Type,Type);..."；分号分隔多项、全部 getMethod 命中才通过。 */
    private fun parseThroatAnchors(
        signature: String?,
        method: String?,
        clazz: Class<*>,
        cl: ClassLoader,
    ): List<java.lang.reflect.Method> {
        if (!signature.isNullOrBlank()) {
            val out = ArrayList<java.lang.reflect.Method>()
            for (piece in signature.split(';')) {
                val s = piece.trim()
                if (s.isEmpty()) continue
                val paren = s.indexOf('(')
                if (paren <= 0 || !s.endsWith(')')) throw IllegalArgumentException("bad anchor $s")
                val name = s.substring(0, paren)
                val typesRaw = s.substring(paren + 1, s.length - 1)
                val params = if (typesRaw.isBlank()) {
                    emptyArray()
                } else {
                    typesRaw.split(',').map { resolveParamType(it.trim(), cl) }.toTypedArray()
                }
                out.add(clazz.getMethod(name, *params))
            }
            if (out.isEmpty()) throw IllegalArgumentException("empty throat signature")
            return out
        }
        if (!method.isNullOrBlank()) return listOf(clazz.getMethod(method))
        throw IllegalArgumentException("no throat anchor on ${clazz.name}")
    }

    /** 咽喉锚参数类型解析：原始类型 + 常见简单名映射，其余按全限定名走宿主 ClassLoader。 */
    private val PARAM_TYPE_ALIASES = mapOf(
        "Canvas" to "android.graphics.Canvas",
        "Path" to "android.graphics.Path",
        "View" to "android.view.View",
        "Bitmap" to "android.graphics.Bitmap",
        "Paint" to "android.graphics.Paint",
        "Rect" to "android.graphics.Rect",
        "RectF" to "android.graphics.RectF",
        "Drawable" to "android.graphics.drawable.Drawable",
        "String" to "java.lang.String",
    )

    private fun resolveParamType(name: String, cl: ClassLoader): Class<*> = when (name) {
        "void" -> Void.TYPE
        "int" -> Integer.TYPE
        "long" -> java.lang.Long.TYPE
        "float" -> java.lang.Float.TYPE
        "double" -> java.lang.Double.TYPE
        "boolean" -> java.lang.Boolean.TYPE
        "short" -> java.lang.Short.TYPE
        "byte" -> java.lang.Byte.TYPE
        "char" -> java.lang.Character.TYPE
        else -> hostForName(PARAM_TYPE_ALIASES[name] ?: name, cl)
    }

    /** 进页扫描触发：onResume → 延迟一帧 → 主线程 idle 执行扫描。 */
    private fun mountResumeScanHook(api: XposedInterface) {
        try {
            val onResume = Activity::class.java.getDeclaredMethod("onResume")
            api.hook(onResume)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    try {
                        (chain.getThisObject() as? Activity)?.window?.decorView?.let { scheduleScan(it) }
                    } catch (t: Throwable) {
                        Lg.w(TAG, "resume scan schedule error", t)
                    }
                    result
                }
            Lg.i(TAG, "mounted scan trigger: android.app.Activity#onResume")
        } catch (t: Throwable) {
            Lg.w(TAG, "Activity#onResume hook FAILED", t)
        }
    }

    /** 锚类视图出现信号（挂窗 / 首次量到尺寸）：元素晚于进页扫描创建时补扫，事件驱动零轮询。 */
    private fun mountAnchorAppearHooks(api: XposedInterface) {
        try {
            val onSizeChanged = View::class.java.getDeclaredMethod(
                "onSizeChanged",
                Integer.TYPE, Integer.TYPE, Integer.TYPE, Integer.TYPE,
            )
            api.hook(onSizeChanged)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    try {
                        (chain.getThisObject() as? View)?.let { onAnchorViewAppeared(it) }
                    } catch (_: Throwable) {
                    }
                    result
                }
            Lg.i(TAG, "mounted appear trigger: android.view.View#onSizeChanged")
        } catch (t: Throwable) {
            Lg.w(TAG, "View#onSizeChanged hook FAILED", t)
        }
        try {
            val onAttached = View::class.java.getDeclaredMethod("onAttachedToWindow")
            api.hook(onAttached)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    try {
                        (chain.getThisObject() as? View)?.let { onAnchorViewAppeared(it) }
                    } catch (_: Throwable) {
                    }
                    result
                }
            Lg.i(TAG, "mounted appear trigger: android.view.View#onAttachedToWindow")
        } catch (t: Throwable) {
            Lg.w(TAG, "View#onAttachedToWindow hook FAILED", t)
        }
    }

    /** 锚类视图出现：只对未挂载且命中固化表的视图补扫（已在册的交给 preDraw 热更）。 */
    private fun onAnchorViewAppeared(view: View) {
        if (api == null || !pageGlassEnabled()) return
        if (view.width <= 1 || view.height <= 1) return
        if (states[view] != null) return
        if (GlassElementRegistry.matchAnchor(view) == null) return
        scheduleAnchorScan(view.rootView)
    }

    /** 锚类补扫：250ms 合并窗口，窗口内多次出现只补一次（单飞，防布局动画逐帧扫描）。 */
    private fun scheduleAnchorScan(root: View) {
        noteRoot(root)
        val now = SystemClock.uptimeMillis()
        val wait = ANCHOR_SCAN_MIN_INTERVAL_MS - (now - anchorScanAtMs)
        if (wait <= 0L) {
            anchorScanAtMs = now
            postIdleScan(root)
            return
        }
        if (anchorScanPending) return
        anchorScanPending = true
        root.postDelayed({
            anchorScanPending = false
            anchorScanAtMs = SystemClock.uptimeMillis()
            postIdleScan(root)
        }, wait)
    }

    private fun postIdleScan(root: View) {
        root.post {
            Looper.myQueue().addIdleHandler {
                try {
                    if (root.isAttachedToWindow) scan(root)
                } catch (t: Throwable) {
                    Lg.w(TAG, "scan error", t)
                }
                false
            }
            true
        }
    }

    /** 背景变更信号（AppGlassHook 的 setBackground 拦截转发）：候选出现即调度扫描。 */
    internal fun onHostBackgroundSet(view: View) {
        if (api == null) {
            logGuard("guard:onbg-api-null", "background signal dropped: engine not installed", fullDetail = true)
            return
        }
        scheduleScan(view.rootView)
    }

    /** 固化 append 后立即热挂：补挂 hook + 对已知窗口根无节流重扫。 */
    @JvmStatic
    fun rescanNow() {
        ensureRuntimeHooks()
        val roots = knownRoots.mapNotNull { it.get() }.filter { it.isAttachedToWindow }
        for (root in roots) {
            root.post {
                Looper.myQueue().addIdleHandler {
                    try {
                        if (root.isAttachedToWindow) scan(root)
                    } catch (t: Throwable) {
                        Lg.w(TAG, "rescan error", t)
                    }
                    false
                }
                true
            }
        }
        Lg.i(TAG, "rescanNow roots=${roots.size} entries=${GlassElementRegistry.load().size}")
        EngineLog.log("PageGlass", "rescanNow roots=${roots.size} entries=${GlassElementRegistry.load().size}")
    }

    private fun scheduleScan(root: View) {
        if (!pageGlassEnabled()) {
            logGuard("guard:scan-schedule-off", "scan skipped: switch off (root=${root.javaClass.simpleName})")
            return
        }
        noteRoot(root)
        val now = SystemClock.uptimeMillis()
        if (now - lastScanAtMs < SCAN_MIN_INTERVAL_MS) {
            logGuard("guard:scan-throttle", "scan skipped: min-interval throttle", fullDetail = true)
            return
        }
        lastScanAtMs = now
        postIdleScan(root)
    }

    private fun noteRoot(root: View) {
        knownRoots.removeAll { it.get() == null }
        if (knownRoots.any { it.get() === root }) return
        if (knownRoots.size >= 8) knownRoots.removeAt(0)
        knownRoots.add(WeakReference(root))
    }

    private fun scan(root: View) {
        if (!pageGlassEnabled()) {
            logGuard("guard:scan-off", "scan aborted: switch off (root=${root.javaClass.simpleName})")
            restoreHiddenHosts()
            return
        }
        noteRoot(root)
        ensureRuntimeHooks()
        restoreStaleHiddenHosts()
        var hits = 0
        fun walk(view: View, depth: Int) {
            if (depth > MAX_SCAN_DEPTH || hits > MAX_SCAN_NODES) {
                logGuard("guard:scan-cap", "scan truncated depth=$depth hits=$hits", fullDetail = true)
                return
            }
            // root 是 decorView：窗口背景不参与匹配，只递归子节点
            if (view !== root) {
                val entry = GlassElementRegistry.matchAnchor(view)
                val hideHost = entry != null && (entry.overrides["hideHost"] ?: 0f) >= 0.5f
                val swallowHostEffect = entry != null && (entry.overrides["swallowHostEffect"] ?: 0f) >= 0.5f
                if (hideHost) {
                    hits++
                    applyHideHost(view, entry!!)
                } else if (swallowHostEffect) {
                    // 子项不单独挂玻璃：只由 A 族吞掉宿主材质，玻璃由容器统一铺
                } else if (entry != null &&
                    (entry.overrides["pageGlassSkip"] ?: 0f) < 0.5f
                ) {
                    hits++
                    ensurePageState(view, entry)
                } else if (entry != null) {
                    // 面板背景由 B 族接管：独立窗口内 A 族采不到背板，挂上反而把背景变透明
                    AppGlassHook.onPanelBackdropHit(view)
                    logGuard(
                        "guard:page-skip:${entry.label}",
                        "page glass skipped by pageGlassSkip entry=${entry.label}",
                        fullDetail = true,
                    )
                } else {
                    maybeLogCandidate(view)
                }
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    walk(view.getChildAt(i), depth + 1)
                }
            }
        }
        walk(root, 0)
        logPageDiag(
            "page-scan",
            "scan root=${root.javaClass.simpleName} hits=$hits states=${states.size}",
            10_000L,
        )
        EngineLog.log("PageGlass", "scan root=${root.javaClass.simpleName} hits=$hits states=${states.size}")
    }

    /** 旧形态规则降级：形态像背板但未固化 → 只打节流候选日志，不挂。 */
    private fun maybeLogCandidate(view: View) {
        if (view.width <= 0 || view.height <= 0) return
        val bg = try {
            view.background
        } catch (t: Throwable) {
            null
        } ?: return
        val d = unwrapInset(bg)
        val solid = when (d) {
            is GradientDrawable -> true
            is VectorDrawable -> true
            is ColorDrawable -> d.alpha > 0
            else -> false
        }
        if (!solid) return
        val minPx = MIN_SHORT_EDGE_DP * view.resources.displayMetrics.density
        if (minOf(view.width, view.height) < minPx) return
        logPageDiag(
            "page-candidate:${view.javaClass.name}",
            "page-candidate ${view.javaClass.name} ${view.width}x${view.height}",
            30_000L,
        )
    }

    private fun unwrapInset(drawable: Drawable): Drawable {
        var cur = drawable
        var guard = 0
        while (cur is InsetDrawable && guard < 4) {
            val inner = cur.drawable ?: break
            cur = inner
            guard++
        }
        return cur
    }

    private fun viewIdName(view: View): String = try {
        if (view.id == View.NO_ID) "-" else view.resources.getResourceEntryName(view.id)
    } catch (_: Throwable) {
        "-"
    }

    private fun ensurePageState(view: View, entry: GlassElementEntry) {
        val existing = states[view]
        if (existing != null) {
            existing.entry = entry
            try {
                view.viewTreeObserver.removeOnPreDrawListener(existing.listener)
            } catch (_: Throwable) {
            }
            try {
                view.viewTreeObserver.addOnPreDrawListener(existing.listener)
            } catch (t: Throwable) {
                Lg.w(TAG, "page preDraw re-add failed", t)
            }
            return
        }
        val state = PageGlassState(view, entry)
        states[view] = state
        try {
            view.viewTreeObserver.addOnPreDrawListener(state.listener)
        } catch (t: Throwable) {
            Lg.w(TAG, "page preDraw add failed", t)
        }
        Lg.i(TAG, "page element matched [${entry.mountType}] view=${view.javaClass.name} label=${entry.label}")
        EngineLog.log("PageGlass", "matched [${entry.mountType}] view=${view.javaClass.name} label=${entry.label}")
    }

    /** hideHost 条目：宿主自身是模糊层，隐藏后玻璃才能采到清晰背板（不挂 effect，只改 alpha）。 */
    private fun applyHideHost(view: View, entry: GlassElementEntry) {
        if (hiddenHosts.containsKey(view)) {
            if (view.alpha != 0f) view.alpha = 0f
            return
        }
        hiddenHosts[view] = view.alpha
        try {
            view.alpha = 0f
            val listener = ViewTreeObserver.OnPreDrawListener {
                try {
                    if (view.alpha != 0f) view.alpha = 0f
                } catch (_: Throwable) {
                }
                true
            }
            hiddenHostListeners[view] = listener
            view.viewTreeObserver.addOnPreDrawListener(listener)
            logPageDiag(
                "page-hide-host:${view.javaClass.name}",
                "host blur hidden view=${view.javaClass.name} label=${entry.label}",
                5000L,
            )
        } catch (t: Throwable) {
            hiddenHosts.remove(view)
            Lg.w(TAG, "hide host failed view=${view.javaClass.name}", t)
        }
    }

    /** 摘掉 hideHost 的逐帧复位监听（还原前必须摘，否则会立刻再压回 0）。 */
    private fun detachHiddenHostListener(view: View) {
        val l = hiddenHostListeners.remove(view) ?: return
        try {
            view.viewTreeObserver.removeOnPreDrawListener(l)
        } catch (_: Throwable) {
        }
    }

    /** 条目删除/禁用/失配的隐藏层还原（扫描时逐窗复查）。 */
    private fun restoreStaleHiddenHosts() {
        if (hiddenHosts.isEmpty()) return
        val it = hiddenHosts.keys.iterator()
        while (it.hasNext()) {
            val v = it.next()
            val e = GlassElementRegistry.matchAnchor(v)
            if (e == null || (e.overrides["hideHost"] ?: 0f) < 0.5f) {
                val a = hiddenHosts[v] ?: 1f
                detachHiddenHostListener(v)
                try {
                    v.alpha = a
                } catch (_: Throwable) {
                }
                it.remove()
            }
        }
    }

    private fun restoreHiddenHosts() {
        if (hiddenHosts.isEmpty()) return
        for ((v, a) in hiddenHosts) {
            detachHiddenHostListener(v)
            try {
                v.alpha = a
            } catch (_: Throwable) {
            }
        }
        hiddenHosts.clear()
    }

    /** preDraw 同步：开关关 / 条目失配还原；开且尺寸就绪挂载；已挂且 bounds 变走 uniform 热更。 */
    private fun syncPageGlass(view: View) {
        val state = states[view] ?: run {
            logGuard("guard:state-missing", "preDraw sync skip: state missing view=${view.javaClass.name}", fullDetail = true)
            return
        }
        if (state.compileFailed) {
            logGuard(
                "guard:compile-stopped:${view.javaClass.name}",
                "preDraw skip: compile failed view=${view.javaClass.name}",
            )
            return
        }
        // 渲染模式=SF：整页玻璃四腿全关——已挂的还原，不再施加/热更
        if (SfGlassChannel.renderMode(api) == Prefs.RENDER_MODE_SF) {
            if (state.applied) restorePageGlass(view, state)
            logOnce("sf-gate:page", "sf mode: page glass off (mode=sf entry=syncPageGlass)")
            return
        }
        val entry = GlassElementRegistry.matchAnchor(view)
        if (!pageGlassEnabled()) {
            if (state.applied) restorePageGlass(view, state)
            else logGuard("guard:sync-switch-off:${view.javaClass.name}", "sync idle: switch off view=${view.javaClass.name} (not applied)")
            return
        }
        if (entry == null) {
            if (state.applied) restorePageGlass(view, state)
            else logGuard("guard:anchor-lost:${view.javaClass.name}", "sync idle: anchor unmatched view=${view.javaClass.name} (entry removed/disabled/resized)")
            return
        }
        state.entry = entry
        if (view.width <= 1 || view.height <= 1) {
            logGuard("guard:size-not-ready:${view.javaClass.name}", "sync wait: size not ready view=${view.javaClass.name} ${view.width}x${view.height}")
            return
        }
        if (state.applied) {
            val cur = try {
                view.background
            } catch (_: Throwable) {
                null
            }
            if (cur != null) {
                state.bgCleared = false
                clearOpaqueBg(view, state)
            }
            val shape = resolveShape(view, state.entry)
            if (!shape.sameAs(state.lastShape)) {
                val (corner, _) = resolveCorner(view, state.entry, shape)
                val updated = state.instance?.update(
                    shape.nodeW, shape.nodeH, shape.w, shape.h, shape.ox, shape.oy, corner,
                ) == true
                state.lastShape = shape
                if (updated) {
                    logPageDiag(
                        "page-uniform:${view.javaClass.name}",
                        "page glass uniform-update $shape corner=$corner",
                        2000L,
                    )
                    EngineLog.log(
                        "PageGlass",
                        "uniform-update view=${view.javaClass.name} $shape",
                    )
                }
            }
            return
        }
        applyPageGlass(view, state)
    }

    private fun applyPageGlass(view: View, state: PageGlassState) {
        if (AppGlassHook.glassSetBgMethod() == null) {
            logGuard("guard:setbg-null", "apply skipped: A-family mount point unresolved view=${view.javaClass.name}")
            return
        }
        val shape = resolveShape(view, state.entry)
        if ((state.entry.overrides["shapeFitChildren"] ?: 0f) >= 0.5f && view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val c = view.getChildAt(i) ?: continue
                logPageDiag(
                    "page-child:${view.javaClass.name}:$i",
                    "page child[$i] ${c.javaClass.name} ${c.width}x${c.height} vis=${c.visibility} " +
                        "bg=${c.background?.javaClass?.name}",
                    10_000L,
                )
            }
        }
        val (corner, cornerSource) = resolveCorner(view, state.entry, shape)
        val instance = try {
            state.instance?.also {
                it.update(shape.nodeW, shape.nodeH, shape.w, shape.h, shape.ox, shape.oy, corner)
            }
                ?: AppGlassBackdropShader.createInstance(
                    shape.nodeW, shape.nodeH, shape.w, shape.h, shape.ox, shape.oy, corner,
                    cornerIsConic = true,
                )?.also { state.instance = it }
        } catch (t: Throwable) {
            AppGlassHook.noteGlassCompileError(t)
            null
        }
        if (instance == null) {
            state.compileFailed = true
            Lg.w(TAG, "page glass compile failed, decor fallback view=${view.javaClass.name} error=${AppGlassHook.lastGlassCompileError}")
            AppGlassHook.ensureBDecor(view)
            return
        }
        if (!AppGlassHook.applyGlassEffect(view, instance.effect)) {
            logGuard("guard:apply-failed:${view.javaClass.name}", "applyGlassEffect failed view=${view.javaClass.name} (detail in AppGlass log)")
            return
        }
        clearOpaqueBg(view, state)
        state.applied = true
        state.lastShape = shape
        AppGlassHook.registerElement(view, view.javaClass.name, state.entry.mountType)
        EngineLog.log("PageGlass", "applied [${state.entry.mountType}] view=${view.javaClass.name} $shape corner=$corner[$cornerSource] label=${state.entry.label}")
        if (!state.logged) {
            state.logged = true
            Lg.i(
                TAG,
                "page glass applied [${state.entry.mountType}] view=${view.javaClass.name} " +
                    "id=${viewIdName(view)} $shape corner=$corner[$cornerSource] label=${state.entry.label} " +
                    "bg=${view.background?.javaClass?.simpleName}",
            )
        }
    }

    /**
     * 玻璃形状解析：①条目 shapeFitChildren = 可见子项并集（容器里的胶囊）②shapeFitCircle = 节点中心内接正方形
     * ③shapeFitOutline = 宿主 outline 矩形 ④shapeFitBackground = 背景 drawable bounds
     * ⑤shapeScaleRatio = 节点按比例内缩（贴合宿主可见图标）⑥默认整节点。
     * 形状小于节点时中心偏移进 uniform。
     */
    private fun resolveShape(view: View, entry: GlassElementEntry): GlassShape {
        val nw = view.width
        val nh = view.height
        var l = 0
        var t = 0
        var r = nw
        var b = nh
        var fit = false
        if ((entry.overrides["shapeFitChildren"] ?: 0f) >= 0.5f && view is ViewGroup) {
            var cl = Int.MAX_VALUE
            var ct = Int.MAX_VALUE
            var cr = Int.MIN_VALUE
            var cb = Int.MIN_VALUE
            for (i in 0 until view.childCount) {
                val c = view.getChildAt(i) ?: continue
                if (c.visibility != View.VISIBLE || c.width <= 0 || c.height <= 0) continue
                cl = minOf(cl, c.left)
                ct = minOf(ct, c.top)
                cr = maxOf(cr, c.right)
                cb = maxOf(cb, c.bottom)
            }
            if (cr > cl && cb > ct) {
                l = cl
                t = ct
                r = cr
                b = cb
                fit = true
            }
        }
        if (!fit && (entry.overrides["shapeFitCircle"] ?: 0f) >= 0.5f) {
            // 圆形底钮：宿主按固定半径在节点中心画圆，节点变宽时玻璃要跟圆心不跟外框
            val side = minOf(nw, nh)
            l = (nw - side) / 2
            t = (nh - side) / 2
            r = l + side
            b = t + side
            fit = true
        }
        if (!fit && (entry.overrides["shapeFitOutline"] ?: 0f) >= 0.5f) {
            try {
                val outline = Outline()
                view.outlineProvider.getOutline(view, outline)
                val or = android.graphics.Rect()
                if (outline.getRect(or) && !or.isEmpty &&
                    (or.width() < nw - 2 || or.height() < nh - 2)
                ) {
                    l = or.left
                    t = or.top
                    r = or.right
                    b = or.bottom
                    fit = true
                }
            } catch (_: Throwable) {
            }
        }
        if (!fit && (entry.overrides["shapeFitBackground"] ?: 0f) >= 0.5f) {
            val bb = try {
                view.background?.bounds
            } catch (_: Throwable) {
                null
            }
            if (bb != null && bb.width() > 1 && bb.height() > 1 &&
                (bb.width() < nw - 2 || bb.height() < nh - 2)
            ) {
                l = bb.left
                t = bb.top
                r = bb.right
                b = bb.bottom
                fit = true
            }
        }
        if (!fit) {
            // ⑥ 按节点比例内缩：宿主可见图形（图标）比可点击框小很多时贴合可见图形
            val scale = entry.overrides["shapeScaleRatio"] ?: 0f
            if (scale > 0.01f && scale < 1f) {
                val sw = (nw * scale).toInt().coerceAtLeast(1)
                val sh = (nh * scale).toInt().coerceAtLeast(1)
                l = (nw - sw) / 2
                t = (nh - sh) / 2
                r = l + sw
                b = t + sh
            } else {
                l = 0
                t = 0
                r = nw
                b = nh
            }
        }
        val w = (r - l).coerceAtLeast(1)
        val h = (b - t).coerceAtLeast(1)
        return GlassShape(
            nodeW = nw,
            nodeH = nh,
            w = w,
            h = h,
            ox = (l + r) * 0.5f - nw * 0.5f,
            oy = (t + b) * 0.5f - nh * 0.5f,
        )
    }

    /**
     * 页卡圆角解析链：①条目 overrides ②outline 实测 ③背景 drawable 圆角 ④兜底 28dp。
     * 返回 (值, 来源标记)，来源进挂载日志对照。
     */
    internal fun resolveCorner(
        view: View,
        entry: GlassElementEntry,
        shape: GlassShape? = null,
    ): Pair<Float, String> {
        val short = minOf(shape?.w ?: view.width, shape?.h ?: view.height).toFloat()
        entry.overrides["cornerRadius"]?.let { return it to "overrides" }
        entry.overrides["cornerRadiusDp"]?.let { return it * view.resources.displayMetrics.density to "overrides" }
        // 按短边比例取圆角：0.5 = 正圆/胶囊，按钮类形状跟宿主一致
        entry.overrides["cornerRadiusRatio"]?.let {
            return it * short to "overrides-ratio"
        }
        try {
            val outline = Outline()
            view.outlineProvider.getOutline(view, outline)
            val r = outline.radius
            if (r > 0f && r <= short) return r to "outline"
        } catch (_: Throwable) {
        }
        drawableCorner(view)?.let { return it to "drawable" }
        // 按钮类条目（清实底）兜底走钮链：短边≤96px 取胶囊半短边，大元素取短边×0.3（防圆团）
        if (entry.clearOpaqueBg) return AppGlassHook.resolveButtonCornerRadius(view) to "button-fallback"
        return DEFAULT_CORNER_DP * view.resources.displayMetrics.density to "default"
    }

    /** 背景 drawable 圆角：unwrap Inset 后取 GradientDrawable 四角最大值 / 单角值。 */
    private fun drawableCorner(view: View): Float? {
        val bg = try {
            view.background
        } catch (_: Throwable) {
            null
        } ?: return null
        return drawableCornerOf(unwrapInset(bg))
    }

    private fun drawableCornerOf(d: Drawable): Float? {
        if (d is android.graphics.drawable.LayerDrawable) {
            for (i in 0 until d.numberOfLayers) {
                val layer = try {
                    d.getDrawable(i)
                } catch (_: Throwable) {
                    null
                } ?: continue
                drawableCornerOf(unwrapInset(layer))?.let { return it }
            }
            return null
        }
        if (d is GradientDrawable) {
            val radii = try {
                d.cornerRadii
            } catch (_: Throwable) {
                null
            }
            if (radii != null) {
                val maxR = radii.maxOrNull() ?: 0f
                if (maxR > 0f) return maxR
            }
            val single = try {
                d.cornerRadius
            } catch (_: Throwable) {
                0f
            }
            if (single > 0f) return single
        }
        return null
    }

    /** A 族覆写换回专用：复用该 View 实例按当前形状/圆角热更 uniform，返回可换回的 effect。 */
    internal fun freshGlassEffect(view: View): RenderEffect? {
        val state = states[view] ?: return null
        if (!state.applied) return null
        val instance = state.instance ?: return null
        val shape = resolveShape(view, state.entry)
        instance.update(
            shape.nodeW, shape.nodeH, shape.w, shape.h, shape.ox, shape.oy,
            resolveCorner(view, state.entry, shape).first,
        )
        return instance.effect
    }

    /**
     * 清宿主背景 drawable：有背景的节点在玻璃形状外会渲染成黑底，且实底会盖死玻璃输出。
     * 暂存原 drawable 后置 null，开关关/退役时还原。
     */
    private fun clearOpaqueBg(view: View, state: PageGlassState) {
        if (state.bgCleared) return
        val bg = try {
            view.background
        } catch (_: Throwable) {
            null
        } ?: return
        state.clearedBg = bg
        try {
            view.background = null
            state.bgCleared = true
            logPageDiag(
                "page-bg-clear:${view.javaClass.name}",
                "page bg cleared view=${view.javaClass.name} bg=${bg.javaClass.simpleName} (glass unblocked)",
                2000L,
            )
        } catch (t: Throwable) {
            state.clearedBg = null
            Lg.w(TAG, "page bg clear failed view=${view.javaClass.name}", t)
        }
    }

    /** 还原被清的宿主不透明底。 */
    private fun restoreOpaqueBg(view: View, state: PageGlassState) {
        if (!state.bgCleared) return
        try {
            view.background = state.clearedBg
        } catch (_: Throwable) {
        }
        state.bgCleared = false
        state.clearedBg = null
        logPageDiag("page-bg-restore:${view.javaClass.name}", "page bg restored view=${view.javaClass.name}", 2000L)
    }

    private fun restorePageGlass(view: View, state: PageGlassState) {
        if (!state.applied) {
            logGuard("guard:restore-idle", "restore no-op: not applied view=${view.javaClass.name}", fullDetail = true)
            return
        }
        AppGlassHook.restoreHostEffect(view)
        restoreOpaqueBg(view, state)
        state.applied = false
        logOnce(
            "page-restore:${view.javaClass.name}",
            "page glass restored view=${view.javaClass.name} (switch off or entry gone)",
        )
        EngineLog.log("PageGlass", "restored view=${view.javaClass.name} label=${state.entry.label}")
    }

    /** 元素是否已被本引擎施加玻璃（A 族拦截换回与抑制桥共用判定）。 */
    internal fun isApplied(view: View): Boolean = states[view]?.applied == true

    /** 点选元素玻璃总闸（总键 OR 旧整页键，TTL [SWITCH_TTL_MS] 重读）。 */
    internal fun pageGlassEnabled(): Boolean {
        if (api == null) {
            logGuard("guard:engine-api-null", "pageGlassEnabled false: engine not installed", fullDetail = true)
            return false
        }
        val now = SystemClock.uptimeMillis()
        if (now - cachedSwitchAtMs > SWITCH_TTL_MS) {
            cachedSwitchAtMs = now
            val before = cachedSwitch
            cachedSwitch = try {
                val prefs = Prefs.read(api!!)
                prefs.getBoolean(Prefs.KEY_ELEMENT_GLASS_ENABLE, Prefs.DEFAULT_ELEMENT_GLASS_ENABLE) ||
                    appSwitchKey?.let { prefs.getBoolean(it, false) } == true ||
                    compatSwitchKey?.let {
                        prefs.getBoolean(it, compatSwitchDefault)
                    } == true
            } catch (t: Throwable) {
                Lg.w(TAG, "prefs read element glass switch failed, default false", t)
                false
            }
            val shouldLog = cachedSwitch != before || !switchLogged
            switchLogged = true
            if (shouldLog) Lg.i(TAG, "switch element_glass=$cachedSwitch (app=$appSwitchKey compat=$compatSwitchKey)")
        }
        return cachedSwitch
    }

    private fun logOnce(key: String, msg: String) {
        if (!loggedKeys.add(key)) return
        if (loggedKeys.size > 512) loggedKeys.clear()
        Lg.i(TAG, msg)
    }

    /** 守卫诊断：2s 节流；关键守卫 Lg.i，琐碎匹配/幂等失败 fullDetail=Lg.d。 */
    private fun logGuard(key: String, msg: String, fullDetail: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        val prev = diagAtMs[key] ?: 0L
        if (now - prev < GUARD_THROTTLE_MS) return
        diagAtMs[key] = now
        if (diagAtMs.size > 256) diagAtMs.clear()
        if (fullDetail) Lg.d(TAG, "[$key] $msg") else Lg.i(TAG, "[$key] $msg")
    }

    /** 时间窗节流诊断（key 回显进正文，按消息文本可 grep）。 */
    private fun logPageDiag(key: String, msg: String, windowMs: Long) {
        val now = SystemClock.uptimeMillis()
        val prev = diagAtMs[key] ?: 0L
        if (now - prev < windowMs) return
        diagAtMs[key] = now
        if (diagAtMs.size > 256) diagAtMs.clear()
        Lg.i(TAG, "[$key] $msg")
    }

    // 宿主 ClassLoader 加载宿主/混淆类：模块类做 caller 会按模块签名判 hidden API 名单被拦成 CNFE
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
