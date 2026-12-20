package com.coloros16.liquidglass.hook.aod

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Choreographer
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.FrameLayout
import com.coloros16.liquidglass.BuildConfig
import com.coloros16.liquidglass.config.EffectConfigStore
import com.coloros16.liquidglass.config.ElementOffsetStore
import com.coloros16.liquidglass.config.LayoutConfigStore
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.AodClockEntry
import com.coloros16.liquidglass.engine.AodClockTargetPolicy
import com.coloros16.liquidglass.engine.AodClockVisibility
import com.coloros16.liquidglass.engine.AodDrift
import com.coloros16.liquidglass.engine.AodDriftSchedule
import com.coloros16.liquidglass.engine.AodFramePacing
import com.coloros16.liquidglass.engine.AodMotionWindow
import com.coloros16.liquidglass.engine.AodSpinGate
import com.coloros16.liquidglass.engine.AodStageAnchors
import com.coloros16.liquidglass.engine.AodStaticSource
import com.coloros16.liquidglass.engine.AodStaticSurfacePolicy
import com.coloros16.liquidglass.engine.AodNotificationVisibility
import com.coloros16.liquidglass.engine.WallpaperRoute
import com.coloros16.liquidglass.engine.BouncerVeilPolicy
import com.coloros16.liquidglass.engine.EdgeResumePolicy
import com.coloros16.liquidglass.engine.LazyMountPolicy
import com.coloros16.liquidglass.engine.AodSurfaceGate
import com.coloros16.liquidglass.engine.ClockAnchor
import com.coloros16.liquidglass.engine.ClockAnchorCompose
import com.coloros16.liquidglass.engine.ClockLayoutBridge
import com.coloros16.liquidglass.engine.HandPaintLayout
import com.coloros16.liquidglass.engine.ClockAnchorMapper
import com.coloros16.liquidglass.engine.ClockHandoffPolicy
import com.coloros16.liquidglass.engine.ClockPose
import com.coloros16.liquidglass.engine.ClockStateMachine
import com.coloros16.liquidglass.engine.ContentLayerMapper
import com.coloros16.liquidglass.engine.ContentMotionSource
import com.coloros16.liquidglass.engine.DozingEntryGate
import com.coloros16.liquidglass.engine.EffectOverlayPolicy
import com.coloros16.liquidglass.engine.effect.EffectCatalog
import com.coloros16.liquidglass.engine.effect.EffectFamily
import com.coloros16.liquidglass.engine.KeyedTtlCache
import com.coloros16.liquidglass.engine.LockOnlyLayerPolicy
import com.coloros16.liquidglass.engine.LockPanelVisibility
import com.coloros16.liquidglass.engine.MoonLandingGate
import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.PhotoStyleMotion
import com.coloros16.liquidglass.engine.SailLensMotion
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SceneSkyMath
import com.coloros16.liquidglass.engine.StageOverlayFadePolicy
import com.coloros16.liquidglass.engine.StageOverlayReleasePolicy
import com.coloros16.liquidglass.engine.StageRenderSnapshot
import com.coloros16.liquidglass.engine.StageSnapshotEvaluator
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.DirectUnlockPolicy
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.WallpaperZoomSettle
import com.coloros16.liquidglass.engine.TransitionParams
import com.coloros16.liquidglass.engine.TransitionStartDelay
import com.coloros16.liquidglass.engine.edit.ClockLayout
import com.coloros16.liquidglass.hook.liveOnLock
import com.coloros16.liquidglass.engine.edit.ClockStyle
import com.coloros16.liquidglass.engine.edit.EditSurface
import com.coloros16.liquidglass.engine.edit.ElementLayout
import com.coloros16.liquidglass.engine.edit.ElementOffset
import com.coloros16.liquidglass.engine.edit.ElementOffsetTimeline
import com.coloros16.liquidglass.engine.edit.ExtraPillMath
import com.coloros16.liquidglass.engine.edit.LockLayoutSettings
import com.coloros16.liquidglass.engine.edit.WidgetCatalog
import com.coloros16.liquidglass.engine.effect.AodDisplayGate
import com.coloros16.liquidglass.engine.effect.AodDisplayMode
import com.coloros16.liquidglass.engine.effect.AodMotion
import com.coloros16.liquidglass.engine.effect.AodMotionState
import com.coloros16.liquidglass.engine.effect.EffectParams
import com.coloros16.liquidglass.engine.effect.EffectCapabilities
import com.coloros16.liquidglass.engine.effect.EffectResolver
import com.coloros16.liquidglass.engine.effect.panoramaAodActiveOf
import com.coloros16.liquidglass.engine.from
import com.coloros16.liquidglass.engine.to
import com.coloros16.liquidglass.hook.AodHandoffHook
import com.coloros16.liquidglass.hook.DesktopClockAnchorBridge
import com.coloros16.liquidglass.hook.DeviceClockFont
import com.coloros16.liquidglass.hook.HookAssetSource
import com.coloros16.liquidglass.hook.WallpaperEffectHook
import com.coloros16.liquidglass.hook.spec.EngineLog
import com.coloros16.liquidglass.hook.aod.v2.TransitionSignalBus
import com.coloros16.liquidglass.ui.aod.AiunitMattingSource
import com.coloros16.liquidglass.ui.aod.AodSceneCatalog
import com.coloros16.liquidglass.ui.aod.AodSceneSpec
import com.coloros16.liquidglass.ui.aod.AodStyleCatalog
import com.coloros16.liquidglass.ui.aod.AodForm
import com.coloros16.liquidglass.ui.aod.ClockGlyphPainter
import com.coloros16.liquidglass.ui.aod.ClockTypefaces
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.wallpaper.Lg3DWallpaperService
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 三态转场舞台挂载：把自绘层挂进 AOD 根布局，逐帧喂引擎输出。
 *
 * 锚点 = AOD 根布局（`aod_off_layout`）的 attach/detach；找不到则退到窗口根。
 * 事件驱动，无轮询；全链 fail-open，任一解析失败只降级本功能。
 */
object AodStageHook {

    private const val TAG = "LgAodStage"
    private const val PKG_SYSTEMUI = AodStageAnchors.PKG_SYSTEMUI
    private const val PKG_MODULE = "com.coloros16.liquidglass"
    private const val ID_AOD_ROOT = AodStageAnchors.ID_AOD_ROOT
    private const val ID_PANEL_PAGER = "panel_view_pager"
    private const val ID_LOCK_ROOT = AodStageAnchors.ID_LOCK_ROOT
    private const val CLASS_AOD_CLOCK_SUFFIX = AodStageAnchors.SUFFIX_AOD_CLOCK
    private const val CLASS_LOCK_CLOCK_SUFFIX = AodStageAnchors.SUFFIX_LOCK_CLOCK
    private const val ID_LOCK_CLOCK = AodStageAnchors.ID_LOCK_CLOCK
    private const val MAX_CLOCK_DEPTH = 8
    private const val SCAN_MAX_DEPTH = 40

    /** 由编辑配置合成的两端锚点；桌面锚点由桌面桥按真机矩形自己维护。 */
    private val CLOCK_ANCHOR_STATES = arrayOf(SceneState.AOD, SceneState.LOCK)

    private data class HomeKey(val x: Float, val y: Float, val scale: Float, val alpha: Float)

    private var homeAnchorKey: HomeKey? = null

    private val SECURE_SUFFIXES = AodStageAnchors.SECURE_SUFFIXES
    private const val CLASS_AOD_ROOT = AodStageAnchors.CLASS_AOD_ROOT
    private const val CLASS_AOD_BASE = AodStageAnchors.CLASS_AOD_BASE
    private const val CLASS_SHADE_ROOT = AodStageAnchors.CLASS_SHADE_ROOT
    private const val ID_KEYGUARD_BOUNCER = "keyguard_bouncer_container"
    private const val GATE_TTL_MS = 500L
    private const val EFFECT_TTL_MS = 500L

    /** 面板显示态缓存：只在已有帧路径里读，按 TTL 复用；不是定时轮询。 */
    private const val DISPLAY_DOZE_TTL_MS = 500L

    /** 交互态缓存：同上，只在已有帧路径里读。 */
    private const val AWAKE_PROBE_TTL_MS = 500L

    /** 已亮但宿主仍是息屏根的稳定窗：越过它才翻成锁屏，防入息屏边末段假翻转。 */
    private const val AOD_TO_LOCK_STABLE_MS = 400L
    private const val CLOCK_OFFSET_TTL_MS = 500L
    private const val SCENE3D_TTL_MS = 10_000L
    private const val THROTTLE_MS = 2000L
    private const val FAST_THROTTLE_MS = 120L
    /** 边内断帧判定阈值：超过两个 vsync 仍没有落屏帧即记一条，用来量「冻一下」的频率。 */
    private const val EDGE_FRAME_GAP_MS = 100L
    /** 同一条边最多打几条断帧：真出病态也只在 logcat 里占固定几行。 */
    private const val EDGE_GAP_LOG_MAX = 6
    private const val SPIN_GATE_LOG_MS = 1000L
    private const val LAYER_TAG = "lg-aod-stage"
    private const val WIDGET_LAYER_TAG = "lg-lock-widgets"
    private const val EXTRA_PILL_LAYER_TAG = "lg-extra-pills"

    /** 锁屏→桌面专用覆盖窗口：状态栏子面板层（base 181000）高于通知面板，解锁期不随面板销毁。 */
    private const val OVERLAY_TAG = "lg-aod-overlay"
    private const val OVERLAY_WINDOW_TYPE = 2017

    private const val OVERLAY_CLEAR_GRACE_MS = 400L

    /** 预建窗未上屏时的重试间隔：帧泵逐帧会调，不能每帧都建窗。 */
    private const val PREWARM_RETRY_MS = 2000L

    /** 换宿主等待新边的帧数上限（60fps 下约 2s），只防边一直不来。 */
    private const val HOLD_MAX_FRAMES = 120

    /** 息屏时钟由本层自绘（置 false 即整条交回系统时钟）。 */
    private const val SELF_DRAW_CLOCK = true

    /** 息屏完全自绘：隐藏系统 AOD 内容子树（电池/充电/通知等），只留本层像素。 */
    private const val HIDE_SYSTEM_AOD_CONTENT = true

    private val fastAt = HashMap<String, Long>()
    private var fastDoneEdge: TransitionEdge? = null

    private var edgeStartMs = 0L
    private var edgeStartEdge: TransitionEdge? = null
    private var lockExitLastEased = -1f

    /**
     * 本次「进入息屏」整条链的起点。
     *
     * 息屏可能先发 HOME_TO_AOD、再改发 LOCK_TO_AOD（真机两条边都见过），
     * 中途还会夹一条自播的 HOME_TO_LOCK；而 ROM 的息屏时钟进场动画从第一次目标为息屏时就开始，
     * 改发不重启它。用独立的链起点记时钟，才不会在改发时把时钟拉回 0.85 重走。
     */
    private var aodEntryStartMs = 0L

    private var playEdge: TransitionEdge? = null
    private var playEdgeMs: Long = 0L
    /** 本停写期已接管续播的边；系统恢复写入置空，避免每帧重复接管。 */
    private var stallResumeEdge: TransitionEdge? = null
    private var stallResumeAtMs = 0L
    private var stallResumeFrames = 0
    /** 上一帧落屏时刻：算边内帧间隔（断帧诊断与引擎全量日志共用）。 */
    private var lastEdgeFrameAtMs = 0L
    /** 边内断帧计数：同一停帧事件可能连打多条，按边计数并在边结束时归零。 */
    private var edgeGapEdge: TransitionEdge? = null
    private var edgeGapCount = 0
    private var clockDoneEdge: TransitionEdge? = null
    /** 原地淡出复用的姿态实例：桌面没有承接钟时用，逐帧不分配。 */
    private val inPlacePose = ClockPose()
    private var lastDriftWeight = 0f
    private val throttleAt = ConcurrentHashMap<String, Long>()
    private val mounted = WeakHashMap<View, AodTransitionLayer>()
    private val systemAodRoots = WeakHashMap<AodTransitionLayer, List<ViewGroup>>()
    private val systemAodAlpha = WeakHashMap<View, Float>()
    private val hiddenLockClocks = WeakHashMap<View, Float>()
    private val lockClockGuards = WeakHashMap<AodTransitionLayer, LockClockGuard>()
    private val aodRootGuards = WeakHashMap<AodTransitionLayer, LockClockGuard>()
    private val ids = ConcurrentHashMap<String, Int>()
    private var aodTreeDumped = false

    @Volatile private var installed = false
    @Volatile private var gateEnabled = false
    @Volatile private var gateReadAt = 0L
    @Volatile private var screenShow = Prefs.DEFAULT_ALIVE_AOD_SCREEN
    @Volatile private var lockShow = Prefs.DEFAULT_ALIVE_AOD_LOCK_SHOW
    @Volatile private var attachHits = 0
    @Volatile private var detachHits = 0
    @Volatile private var effectReadAt = 0L
    @Volatile private var effectSlot = EffectSlot(null, null, 1f)
    @Volatile private var gyroCached: Boolean? = null
    @Volatile private var scene3dCached: Boolean? = null
    @Volatile private var scene3dReadAt = 0L
    @Volatile private var lastEffectGateKey = ""
    @Volatile private var lastEffectInputKey = ""
    @Volatile private var homeLogged = false
    /** 内容来源诊断的后半段采样：每条边只补一条 t≥0.5 的样本，早段仍走节流。 */
    private var contentSrcLateEdge: TransitionEdge? = null
    @Volatile private var lastInteractAt = 0L
    @Volatile private var displayVisible = true
    @Volatile private var displayReason = "always"

    private class LayoutEntry(val settings: LockLayoutSettings, val readAtMs: Long)

    private val layoutCache = ConcurrentHashMap<EditSurface, LayoutEntry>()

    private data class DisplayEntry(
        val mode: AodDisplayMode,
        val startMinute: Int,
        val endMinute: Int,
        val timeoutMs: Long,
        val allowDynamic: Boolean,
        val readAtMs: Long,
    )

    private val DEFAULT_DISPLAY = DisplayEntry(
        AodDisplayMode.ALWAYS, 22 * 60, 7 * 60,
        AodDisplayGate.DEFAULT_POWER_SAVE_TIMEOUT_MS, false, 0L,
    )

    @Volatile private var displayCache: DisplayEntry? = null

    private data class StyleEntry(val styleId: String, val readAtMs: Long, val partial: Boolean)

    @Volatile private var styleCache: StyleEntry? = null

    private data class BoolEntry(val value: Boolean, val readAtMs: Long)

    @Volatile private var clockHiddenCache: BoolEntry? = null
    @Volatile private var clockHiddenLogged: Boolean? = null
    private val widgetNames = ConcurrentHashMap<String, String>()

    @Volatile private var widgetLayer: LockWidgetLayer? = null
    private val panelVisibility = LockPanelVisibility()
    private var widgetOnAod = false
    @Volatile private var extraPillLayer: ExtraPillLayer? = null

    /** 解锁界面（密码盘）在场：自绘钟与锁屏小组件让位，层内铺压暗。 */
    @Volatile private var bouncerVisible = false

    private var api: XposedInterface? = null
    private val sceneLayers = SystemSceneMotion.Layers()
    private val moonLandingGate = MoonLandingGate()
    /** 幕布独立门：旧链静止帧会重置共享门，共用会退化成每帧重读落地点。 */
    private val v2MoonLandingGate = MoonLandingGate()
    private var moonLandingLock = 0
    private var moonLandingHome = 0
    /** 入边补间：进边第一帧的缩放与上一静止态不同时补一段（`HOME_TO_LOCK` 起点 1.0、边内恒 1.1）。 */
    private var enterZoomFrom = 0f
    private var enterZoomTo = 0f
    private var enterZoomStartMs = 0L
    private var enterZoomEdge: TransitionEdge? = null
    private val enterFromLayers = SystemSceneMotion.Layers()
    private val contentPoses = ContentLayerMapper.Poses()
    private val hiddenLockPose = ContentLayerMapper.Pose()

    private fun logThrottled(key: String, msg: String) {
        val now = SystemClock.uptimeMillis()
        val last = throttleAt[key]
        if (last != null && now - last < THROTTLE_MS) return
        throttleAt[key] = now
        if (throttleAt.size > 128) throttleAt.clear()
        Lg.i(TAG, "$key: $msg")
    }

    /** 转场期专用低节流诊断：只在播放路径里调用，静止态零输出。 */
    private fun logFast(key: String, msg: String, minMs: Long = FAST_THROTTLE_MS) {
        val now = SystemClock.uptimeMillis()
        val last = fastAt[key]
        if (last != null && now - last < minMs) return
        fastAt[key] = now
        if (fastAt.size > 32) fastAt.clear()
        Lg.i(TAG, "$key: $msg")
    }

    private var releaseLayoutWatch: (() -> Unit)? = null
    private val layoutChanged = Runnable {
        if (installed && releaseLayoutWatch != null) refreshStyle()
    }

    // 布局和局部偏移由独立编辑器写入，按一次主线程消息合并重绑。
    private fun watchLayout(api: XposedInterface) {
        runCatching {
            val prefs = Prefs.read(api)
            val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == null || key == Prefs.KEY_LOCK_LAYOUT_CONFIG || key == Prefs.KEY_AOD_LAYOUT_CONFIG ||
                    key == Prefs.KEY_EFFECT_CONFIG || key == Prefs.KEY_AOD_CLOCK_HIDDEN ||
                    key == Prefs.KEY_ALIVE_AOD_GLASS || key == Prefs.KEY_ALIVE_AOD_WALLPAPER ||
                    ((key.startsWith("lock.") || key.startsWith("aod.")) && ".elem." in key)
                ) {
                    mainHandler.removeCallbacks(layoutChanged)
                    mainHandler.post(layoutChanged)
                }
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            releaseLayoutWatch = { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }.onFailure { Lg.w(TAG, "stage layout observer unavailable", it) }
    }

    fun install(api: XposedInterface, classLoader: ClassLoader) {
        if (installed) {
            logThrottled("stage-dup", "已装载 attach=$attachHits detach=$detachHits")
            return
        }
        this.api = api
        AodEffectOverlay.bind(api)
        AodWorldLayer.bind(api)
        WallpaperEffectHook.setFrameListener { invalidateSharedWallpaperLayers() }
        refreshGate()
        var hook = 0
        val loader = hostLoader(classLoader)
        hook += mountLifecycle(api, loader, CLASS_SHADE_ROOT, "窗口根")
        hook += mountAodInvalidate(api, loader)
        installed = hook > 0
        if (installed) {
            mountPanelSignals(api, loader)
            watchLayout(api)
        }
        val stale = sweepStaleOnInstall()
        Lg.i(TAG, "stage-install hook=$hook/3 installed=$installed gate=${refreshGate()} stale=$stale")
    }

    // 监听原厂锁屏快捷设置进度与状态栏实际落位
    private fun mountPanelSignals(api: XposedInterface, loader: ClassLoader) {
        runCatching {
            val cls = Class.forName("com.android.systemui.statusbar.phone.StatusBarKeyguardViewManager", false, loader)
            val method = cls.getDeclaredMethod("setQsExpansion", Float::class.javaPrimitiveType)
            api.hook(method).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed()
                val fraction = chain.getArg(0) as? Float
                if (fraction != null) onPanelSignal(fraction, null)
                result
            }
            Lg.i(TAG, "stage-panel-hook setQsExpansion")
        }.onFailure { Lg.i(TAG, "stage-panel-miss setQsExpansion ${it.javaClass.simpleName}") }
        runCatching {
            val cls = Class.forName("com.android.systemui.statusbar.StatusBarStateControllerImpl", false, loader)
            val method = cls.getDeclaredMethod("setState", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
            val current = cls.getMethod("getState")
            api.hook(method).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed()
                val state = runCatching { current.invoke(chain.getThisObject()) as? Int }.getOrNull()
                if (state != null) onPanelSignal(null, state)
                result
            }
            Lg.i(TAG, "stage-panel-hook setState")
        }.onFailure { Lg.i(TAG, "stage-panel-miss setState ${it.javaClass.simpleName}") }
    }

    // 开合边沿同步舞台与独立组件，收起直接复用原有绘制状态
    private fun onPanelSignal(fraction: Float?, state: Int?) {
        if (!installed) return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { onPanelSignal(fraction, state) }
            return
        }
        val changed = if (fraction != null) panelVisibility.updateQs(fraction)
            else panelVisibility.updateStatus(state ?: return)
        if (!changed) return
        for (layer in mounted.values.toList()) syncPanelStage(layer)
        syncPanelExtras()
        Lg.i(TAG, "stage-panel qs=$fraction state=$state covered=${panelVisibility.covered(false)} layers=${mounted.size}")
    }

    // 舞台保持挂载与帧泵，密码盘仍由原有压暗层接管
    private fun syncPanelStage(layer: AodTransitionLayer) {
        val covered = panelVisibility.covered(layer.surface == SceneState.AOD, layer.transitionPlaying)
        val alpha = if (covered && !bouncerVisible) 0f else 1f
        if (layer.alpha != alpha) layer.alpha = alpha
    }

    // 附加层不可见时不参与触摸分发
    private fun syncPanelExtras() {
        widgetLayer?.let { setPanelVisibility(it, panelVisibility.covered(widgetOnAod)) }
        extraPillLayer?.let { setPanelVisibility(it, panelVisibility.covered(false)) }
    }

    private fun setPanelVisibility(view: View, covered: Boolean) {
        val next = if (covered || bouncerVisible) View.INVISIBLE else View.VISIBLE
        if (view.visibility != next) view.visibility = next
    }

    /** 壁纸引擎新帧落定：只重绘正在消费共享效果帧的锁屏舞台层。 */
    private fun invalidateSharedWallpaperLayers() {
        val task = Runnable {
            for (layer in mounted.values.toList()) {
                if (layer.sharedWallpaperBound()) layer.invalidate()
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) task.run() else mainHandler.post(task)
    }

    /**
     * 宿主 loader 解析：入参加载不到窗口根就退到进程 Application loader。
     *
     * 热重载线程的 contextClassLoader 可能是模块自己的，用它加载宿主类必然 CNFE。
     */
    private fun hostLoader(fallback: ClassLoader): ClassLoader {
        if (canLoad(fallback, CLASS_SHADE_ROOT)) return fallback
        val host = runCatching { Lg.processContext()?.classLoader }.getOrNull()
        if (host != null && canLoad(host, CLASS_SHADE_ROOT)) {
            Lg.i(TAG, "stage-loader 入参不可用，改用宿主 Application loader")
            return host
        }
        logThrottled("stage-loader-miss", "两种 loader 都加载不到窗口根类")
        return fallback
    }

    private fun canLoad(loader: ClassLoader, name: String): Boolean =
        runCatching { Class.forName(name, false, loader) }.isSuccess

    /** 窗口根负责挂层/摘层：它的 attach/detach 是稳定锚点（反编译实证声明）。 */
    private fun mountLifecycle(
        api: XposedInterface,
        loader: ClassLoader,
        className: String,
        label: String,
    ): Int {
        val cls = try {
            Class.forName(className, false, loader)
        } catch (t: Throwable) {
            Lg.i(TAG, "stage-class-miss $label ${t.javaClass.simpleName}: ${t.message}")
            return 0
        }
        var n = 0
        if (mount(api, cls, "onAttachedToWindow", true)) n++
        if (mount(api, cls, "onDetachedFromWindow", false)) n++
        return n
    }

    /**
     * AOD 根布局的 onInvalidated：AOD 内容变化时被调用，用作「舞台已就绪」的补挂时机。
     *
     * 方法声明在 BaseRootLayout（子类不声明），必须按声明类取，否则 getDeclaredMethod 必 miss。
     */
    private fun mountAodInvalidate(api: XposedInterface, loader: ClassLoader): Int {
        val cls = try {
            Class.forName(CLASS_AOD_BASE, false, loader)
        } catch (t: Throwable) {
            Lg.i(TAG, "stage-class-miss AOD 根基类 ${t.javaClass.simpleName}: ${t.message}")
            return 0
        }
        val m = try {
            cls.getDeclaredMethod("onInvalidated")
        } catch (t: Throwable) {
            Lg.i(TAG, "stage-method-miss BaseRootLayout#onInvalidated ${t.javaClass.simpleName}")
            return 0
        }
        return try {
            api.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed()
                try {
                    (chain.getThisObject() as? View)?.let { onAttach(it) }
                } catch (t: Throwable) {
                    Lg.e(TAG, "stage-invalidate-err ${t.javaClass.simpleName}: ${t.message}", t)
                }
                result
            }
            Lg.i(TAG, "stage-mount $CLASS_AOD_BASE#onInvalidated")
            1
        } catch (t: Throwable) {
            Lg.e(TAG, "stage-mount-fail onInvalidated ${t.javaClass.simpleName}: ${t.message}", t)
            0
        }
    }

    private fun mount(
        api: XposedInterface,
        cls: Class<*>,
        name: String,
        attach: Boolean,
    ): Boolean {
        val m = try {
            cls.getDeclaredMethod(name)
        } catch (t: Throwable) {
            Lg.i(TAG, "stage-method-miss ${cls.simpleName}#$name ${t.javaClass.simpleName}")
            return false
        }
        return try {
            api.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed()
                try {
                    val view = chain.getThisObject() as? View
                    if (view != null) {
                        if (attach) onAttach(view) else onDetach(view)
                    }
                } catch (t: Throwable) {
                    Lg.e(TAG, "stage-callback-err $name ${t.javaClass.simpleName}: ${t.message}", t)
                }
                result
            }
            Lg.i(TAG, "stage-mount ${cls.name}#$name")
            true
        } catch (t: Throwable) {
            Lg.e(TAG, "stage-mount-fail $name ${t.javaClass.simpleName}: ${t.message}", t)
            false
        }
    }

    private fun onAttach(host: View) {
        attachHits++
        noteRoot(host)
        if (!refreshGate()) {
            logThrottled("stage-gate", "门控关闭，不挂层 attach=$attachHits")
            return
        }
        // 自建覆盖窗口刚 addView 时还没上屏：挂载任务走 post，等 attach 后再落树
        if (!host.isAttachedToWindow && host.tag != OVERLAY_TAG) {
            logThrottled("stage-notattached", "宿主未上屏 ${host.javaClass.simpleName}")
            return
        }
        val forced = forceStage
        val forcedSurface = forceSurface
        forceStage = null
        forceSurface = null
        val stage = forced ?: resolveStage(host)
        if (stage == null) {
            logThrottled("stage-nostage", "找不到 AOD 根布局 host=${host.javaClass.simpleName}")
            return
        }
        if (stage !is ViewGroup) {
            logThrottled("stage-notgroup", "舞台不是 ViewGroup ${stage.javaClass.simpleName}")
            return
        }
        val paintSurface = forcedSurface ?: stateOfStage(stage)
        if (!surfaceGate(paintSurface)) {
            logThrottled("stage-surface-gate", "该面开关关闭，不挂层 stage=${stage.javaClass.simpleName} surface=$paintSurface")
            return
        }
        if (paintSurface == SceneState.AOD && !displayAllowsAod()) {
            logThrottled("stage-display-gate", "息屏显示门控判否，不挂层 reason=$displayReason")
            return
        }
        val existing = findLayer(stage)
        if (existing != null) {
            existing.surface = paintSurface
            existing.bindBouncerVeil(bouncerVisible)
            existing.stillReplayWake = ::wakeStillReplayFrames
            mounted[host] = existing
            layerStage[existing] = stage
            logThrottled("stage-reuse", "复用已挂层 attach=$attachHits")
            scheduleMount(existing, host, stage)
            return
        }
        val ctx = stage.context ?: run {
            logThrottled("stage-noctx", "舞台 context 为空")
            return
        }
        val layer = AodTransitionLayer(ctx)
        layer.tag = LAYER_TAG
        layer.id = View.generateViewId()
        layer.surface = paintSurface
        layer.bindBouncerVeil(bouncerVisible)
        layer.stillReplayWake = ::wakeStillReplayFrames
        mounted[host] = layer
        layerStage[layer] = stage
        scheduleMount(layer, host, stage)
    }

    /**
     * 延迟挂载：attach 与失效回调可能落在父容器的布局过程中。
     *
     * 当口增删兄弟视图会把父容器正在遍历的子视图数组写坏（layoutChildren 空槽 NPE），
     * 必须等本次遍历结束再动树；挂载点也到那一刻重算，树可能已经变了。
     */
    private fun scheduleMount(layer: AodTransitionLayer, host: View, stage: ViewGroup) {
        val task = Runnable { mountLayerNow(layer, host, stage) }
        if (!stage.post(task)) {
            logThrottled("stage-post-fail", "挂载任务未排上 stage=${stage.javaClass.simpleName}")
            mounted.remove(host)
            layer.release()
        }
    }

    /**
     * 立即把层挂上舞台：转场中途主线程被系统动画占满时，post 排队会错过整条边。
     *
     * 只允许在 pre-draw / 帧回调里调（那时改树是安全的）；其它时机仍走 [scheduleMount]。
     */
    private fun mountLayerNow(layer: AodTransitionLayer, host: View, stage: ViewGroup): Boolean {
        if (mounted[host] !== layer) return false
        // 已停画的旧宿主不能由先前排队的挂载任务重新驱动。
        if (unlockHandoff?.sources?.any { it.first === host && it.second === layer } == true) return false
        val point = mountPointOf(stage)
        val parent = point.parent
        if (!parent.isAttachedToWindow) {
            logThrottled("stage-mount-detached", "挂载点未上屏 ${parent.javaClass.simpleName}")
            return false
        }
        if (mountSatisfied(layer, point)) {
            layerMount[layer] = point
            armFrameLoop(layer)
            resumeSystemEdge(layer)
            return true
        }
        if (layer.parent == null) {
            val orphan = sweepTagged(stage.rootView ?: stage, LAYER_TAG, skip = layer)
            if (orphan > 0) {
                Lg.i(TAG, "stage-orphan-swept kind=stage n=$orphan host=${host.javaClass.simpleName}")
            }
        }
        if (layer.parent != null) {
            val observer = frameLoops.remove(layer)
            if (observer != null && layer.viewTreeObserver.isAlive) {
                layer.viewTreeObserver.removeOnPreDrawListener(observer)
            }
            (layer.parent as? ViewGroup)?.removeView(layer)
        }
        // 重新挂载时重新绑定已释放的小组件和布局监听。
        settledLayers.remove(layer)
        lastPumpNanos.remove(layer)
        val fresh = mountPointOf(stage)
        fresh.parent.addView(
            layer,
            fresh.index.coerceIn(0, fresh.parent.childCount),
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        layerMount[layer] = fresh
        Lg.i(
            TAG,
            "stage-mounted host=${host.javaClass.simpleName} stage=${stage.javaClass.simpleName} " +
                "size=${stage.width}x${stage.height} " +
                "at=${fresh.parent.javaClass.simpleName}#${fresh.parent.indexOfChild(layer)}",
        )
        armFrameLoop(layer)
        resumeSystemEdge(layer)
        return true
    }

    /** 挂载点是否已满足：index 是插入位，插入后层应落在 index 前一位（index=0 即首子位）。 */
    private fun mountSatisfied(layer: AodTransitionLayer, point: MountPoint): Boolean {
        if (layer.parent !== point.parent) return false
        val at = point.parent.indexOfChild(layer)
        if (at < 0) return false
        if (point.index == Int.MAX_VALUE) return at == point.parent.childCount - 1
        return at == if (point.index == 0) 0 else point.index - 1
    }

    /** 层刚挂上时若系统边已在跑，补武装帧回调（建边事件早于挂层会漏掉）。 */
    private fun resumeSystemEdge(layer: AodTransitionLayer) {
        val edge = AodHandoffHook.currentEdgeOrNull() ?: return
        if (!refreshGate()) return
        val state = AodHandoffHook.bridgeOrNull()?.clock?.state()
        if (!EdgeResumePolicy.needsResume(edge, state)) return
        if (startChoreographer(layer)) {
            logThrottled("stage-sysedge-resume", "挂层补武装系统边 edge=$edge t=${state?.t}")
        }
    }

    private fun onDetach(host: View, transferClock: Boolean = false) {
        unlockHandoff?.takeIf { it.overlay === host }?.finish("overlay-detach")
        detachHits++
        val layer = mounted.remove(host) ?: return
        disarmFrameLoop(layer)
        releaseContentLayers(layer)
        ContentLayerApply.forget(layer.parent as? View)
        ContentLayerApply.forget(findLockRoot(layer))
        (layer.parent as? ViewGroup)?.let {
            ClockAnchorApply.forget(aodClockTarget(it))
            ClockAnchorApply.forget(findLockClock(it))
        }
        aodClockBound = null
        PillPlacementApply.forget(layer.rootView)
        releaseWidgets()
        releaseExtraPills()
        syncSystemAodContent(layer, active = false, forceRestore = true)
        if (transferClock) {
            removeLockClockGuard(layer)
            // 恢复位置可能同时写回原透明度，交接时仍由独立窗持有压钟账本。
            (layer.parent as? ViewGroup)?.let(::findLockClock)?.let(::hideLockClock)
        } else {
            syncLockClockHidden(layer, active = false, forceRestore = true)
        }
        layer.release()
        (layer.parent as? ViewGroup)?.removeView(layer)
        if (mounted.isEmpty()) {
            AodEffectOverlay.clear()
            AodSubjectOverlay.clear()
        }
        Lg.i(TAG, "stage-unmounted detach=$detachHits")
    }

    /**
     * 热重载前撤层：卸 hook 不会撤已挂进宿主树的自绘层，必须显式摘掉。
     *
     * 逐层撤帧回调/延迟任务、还原写过的属性、从树上移除，并清静态账本，
     * 使新一代 install 从干净状态开始（避免旧实例带着旧求值逻辑继续跑）。
     */
    fun shutdownForHotReload() {
        runCatching { releaseLayoutWatch?.invoke() }
        releaseLayoutWatch = null
        mainHandler.removeCallbacks(layoutChanged)
        removeOverlayStage("hot-reload")
        val roots = (sweepRoots() + windowRoots()).distinctBy { System.identityHashCode(it) }
        val hosts = ArrayList(mounted.keys)
        var removed = 0
        for (host in hosts) {
            val layer = mounted.remove(host) ?: continue
            runCatching {
                disarmFrameLoop(layer)
                releaseContentLayers(layer)
                ContentLayerApply.forget(layer.parent as? View)
                ContentLayerApply.forget(findLockRoot(layer))
                (layer.parent as? ViewGroup)?.let {
                    ClockAnchorApply.forget(aodClockTarget(it))
                    ClockAnchorApply.forget(findLockClock(it))
                }
                aodClockBound = null
                PillPlacementApply.forget(layer.rootView)
                syncSystemAodContent(layer, active = false, forceRestore = true)
                syncLockClockHidden(layer, active = false, forceRestore = true)
                layer.release()
                (layer.parent as? ViewGroup)?.removeView(layer)
                removed++
            }
        }
        runCatching { releaseWidgets() }
        runCatching { releaseExtraPills() }
        var swept = 0
        for (root in roots) {
            swept += runCatching { sweepTagged(root, LAYER_TAG) }.getOrDefault(0)
            swept += runCatching { sweepTagged(root, WIDGET_LAYER_TAG) }.getOrDefault(0)
            swept += runCatching { sweepTagged(root, EXTRA_PILL_LAYER_TAG) }.getOrDefault(0)
        }
        runCatching { AodEffectOverlay.clear() }
        runCatching { AodSubjectOverlay.clear() }
        runCatching { AodWorldLayer.release() }
        runCatching { HookAssetSource.reset() }
        runCatching { DeviceClockFont.reset() }
        worldCache = null
        ids.clear()
        layoutCache.clear()
        anchorKeys.clear()
        throttleAt.clear()
        widgetNames.clear()
        panelVisibility.reset()
        widgetOnAod = false
        displayCache = null
        styleCache = null
        clockHiddenCache = null
        clockHiddenLogged = null
        systemAodRoots.clear()
        systemAodAlpha.clear()
        effectReadAt = 0L
        gyroCached = null
        scene3dCached = null
        scene3dReadAt = 0L
        lastEffectGateKey = ""
        lastEffectInputKey = ""
        spinGateAt.clear()
        clockTails.clear()
        clockTailDone.clear()
        fastDoneEdge = null
        clockDoneEdge = null
        playEdge = null
        playEdgeMs = 0L
        lensSpinDeg = 0f
        lensSpinAtMs = 0L
        settingsCache = null
        settingsReadAt = 0L
        gateReadAt = 0L
        clockSource = ""
        clockSourceClass = ""
        installed = false
        Lg.i(TAG, "stage-hotreload-shutdown removed=$removed hosts=${hosts.size} swept=$swept roots=${roots.size}")
    }

    /** 舞台优先取 AOD 根布局；取不到退到宿主自身（窗口根）。 */
    private fun resolveStage(host: View): View? {
        val id = id(ID_AOD_ROOT)
        if (id != 0) {
            val root = host.rootView ?: host
            val found = root.findViewById<View>(id)
            if (found != null) return found
        }
        return host as? ViewGroup
    }

    /**
     * 同一窗口里已挂的层即复用：舞台可能从窗口根换成息屏根，层不必重建。
     *
     * 重建要走「摘旧层 + 重新插」，而这两步一旦落在父容器的布局过程中就会写坏子视图数组。
     */
    private fun findLayer(stage: ViewGroup): AodTransitionLayer? {
        val win = stage.rootView
        return mounted.values.firstOrNull {
            it.parent != null && (layerStage[it] === stage || (win != null && layerStage[it]?.rootView === win))
        }
    }

    /**
     * 按 tag 扫本模块自绘层（含旧代次实例）：热重载换类后 `is` 判型对旧实例恒假。
     *
     * 旧实例的帧泵与延迟任务仍挂在宿主上，只清账本摘不掉它，必须按 tag 找到并从树上移除。
     */
    private fun sweepTagged(root: View?, tag: String, depth: Int = 0, skip: View? = null): Int {
        if (root !is ViewGroup || depth > SCAN_MAX_DEPTH) return 0
        var removed = 0
        for (i in root.childCount - 1 downTo 0) {
            val child = root.getChildAt(i) ?: continue
            if (child === skip) continue
            if (child.tag == tag) {
                runCatching {
                    child.visibility = View.GONE
                    root.removeView(child)
                    removed++
                }
                continue
            }
            removed += sweepTagged(child, tag, depth + 1, skip)
        }
        return removed
    }

    /**
     * 扫孤儿层的起点：记住每次 attach 过的窗口根。
     *
     * 不能只从 mounted 取 —— 热重载后新类 mounted 为空而旧层仍挂树上，
     * 那正是最需要清扫的时刻，按 mounted 取根会恒空。
     */
    private fun sweepRoots(): List<View> {
        val roots = ArrayList<View>()
        for (ref in seenRoots) {
            val r = ref.get() ?: continue
            if (roots.none { it === r }) roots.add(r)
        }
        for (host in mounted.keys) {
            val r = runCatching { host.rootView }.getOrNull() ?: continue
            if (roots.none { it === r }) roots.add(r)
        }
        return roots
    }

    /**
     * 装载即清扫：从进程窗口根找旧代次留下的自绘层。
     *
     * 旧层的帧泵与延迟任务仍挂宿主，且新类账本为空找不到它们；
     * 唯一跨代次不变的锚点是宿主视图树，故按 WindowManagerGlobal 的 mViews 取全部窗口根。
     */
    private fun sweepStaleOnInstall(): Int {
        val roots = windowRoots()
        var n = 0
        for (root in roots) {
            if (root.tag == OVERLAY_TAG) {
                // 旧代次的覆盖窗口没有账本可查，只能按 tag 认出来再整窗摘掉
                runCatching {
                    (root.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.removeView(root)
                }
                n++
                continue
            }
            n += runCatching { sweepTagged(root, LAYER_TAG) }.getOrDefault(0)
            n += runCatching { sweepTagged(root, WIDGET_LAYER_TAG) }.getOrDefault(0)
            n += runCatching { sweepTagged(root, EXTRA_PILL_LAYER_TAG) }.getOrDefault(0)
        }
        if (n > 0 || roots.isNotEmpty()) {
            Lg.i(TAG, "stage-stale-sweep n=$n roots=${roots.size}")
        }
        return n
    }

    /** 进程内全部窗口根：WindowManagerGlobal.mViews 每项是 ViewRootImpl，取其 mView。 */
    private fun windowRoots(): List<View> {
        val out = ArrayList<View>()
        runCatching {
            val global = Class.forName("android.view.WindowManagerGlobal")
            val inst = global.getDeclaredMethod("getInstance").invoke(null) ?: return@runCatching
            val viewsField = global.getDeclaredField("mViews").apply { isAccessible = true }
            val views = viewsField.get(inst) as? java.util.ArrayList<*> ?: return@runCatching
            val rootClass = Class.forName("android.view.ViewRootImpl")
            val viewField = rootClass.getDeclaredField("mView").apply { isAccessible = true }
            for (item in views) {
                if (item == null) continue
                val v = runCatching { viewField.get(item) as? View }.getOrNull() ?: continue
                if (out.none { it === v }) out.add(v)
            }
        }.onFailure {
            logThrottled("stage-windowroots", "窗口根枚举失败 ${it.javaClass.simpleName}")
        }
        return out
    }

    private val seenRoots = ArrayList<java.lang.ref.WeakReference<View>>()

    /** 记下窗口根供后续清扫；已记过或已回收的不重复登记。 */
    private fun noteRoot(view: View?) {
        val r = runCatching { view?.rootView }.getOrNull() ?: return
        seenRoots.removeAll { it.get() == null || it.get() === r }
        seenRoots.add(java.lang.ref.WeakReference(r))
        if (seenRoots.size > 8) seenRoots.removeAt(0)
    }

    private val frameLoops = WeakHashMap<AodTransitionLayer, ViewTreeObserver.OnPreDrawListener>()

    /**
     * 落位记账的键：**边 + 落位时的舞台面 + 效果槽身份**。
     *
     * 静止值随面变（息屏 0.62 压暗 + 世界层，锁屏 0.30），只记边会在换面后
     * 命中旧账跳过静止态 —— 换面后第一次泵必须重新落一遍。效果槽变化同样要重落，
     * 否则共享壁纸下锁屏叠加帧不会换到新效果。
     */
    private data class SettledKey(
        val edge: TransitionEdge?,
        val surface: SceneState,
        val effect: String,
    )

    private fun settledKey(edge: TransitionEdge?, surface: SceneState): SettledKey {
        val slot = effectiveEffects()
        return SettledKey(
            edge,
            surface,
            "${slot.id}|${slot.specialId}|${slot.intensity}|${slot.spIntensity}|${slot.wallBlur}",
        )
    }

    /** 已按静止态收尾的层：命中即跳过本帧，避免重推自己续帧。 */
    private val settledLayers = WeakHashMap<AodTransitionLayer, SettledKey>()

    /** 落位帧已交付的边：先画一帧终点，下一帧才收静止态，末帧不被吞。 */
    private val doneEdges = WeakHashMap<AodTransitionLayer, TransitionEdge>()

    /**
     * 帧泵：跟随宿主绘制节奏取参数；内部时间轴播放期用 Choreographer 续帧。
     *
     * 静止时不武装任何回调，只有转场在跑才逐帧（无固定间隔轮询）。
     */
    private fun armFrameLoop(layer: AodTransitionLayer) {
        if (frameLoops.containsKey(layer)) return
        val listener = ViewTreeObserver.OnPreDrawListener {
            try {
                layer.bindCurtainCovered(TransitionSignalBus.curtainShowing())
                if (frameDue(layer, System.nanoTime())) {
                    pump(layer, "pre")
                } else {
                    ensureStillFrameDriver(layer)
                }
                syncPanelStage(layer)
            } catch (t: Throwable) {
                Lg.e(TAG, "stage-pump-err ${t.javaClass.simpleName}: ${t.message}", t)
            }
            true
        }
        frameLoops[layer] = listener
        layer.viewTreeObserver.addOnPreDrawListener(listener)
        logThrottled("stage-arm", "帧泵已挂")
    }

    /**
     * 节拍门挡下 pre-draw 本帧时，静止自转不能断帧：交给防烧屏帧回调按同一节拍续。
     *
     * 本帧不再 invalidate，下一帧只能由动画回调发起，否则循环停在半路。
     */
    private fun ensureStillFrameDriver(layer: AodTransitionLayer) {
        if (staticState(layer) != SceneState.AOD) return
        if (!stillWorldAnimating(layer)) return
        startDriftFrames(layer)
    }

    private fun disarmFrameLoop(layer: AodTransitionLayer) {
        val listener = frameLoops.remove(layer) ?: return
        runCatching { layer.viewTreeObserver.removeOnPreDrawListener(listener) }
        stopChoreographer(layer)
        disarmDrift(layer)
        disarmDisplayWake(layer)
        clockTails.remove(layer)
        cancelV2ClockTail(layer)
        settledLayers.remove(layer)
        doneEdges.remove(layer)
        logThrottled("stage-disarm", "帧泵已撤")
    }

    /**
     * 入边补间求值：只在刚进边那一帧起一段，与预览侧同一套 160ms 曲线。
     *
     * 世界层底与效果层取景都吃这个缩放，不补的话按锁屏键第一帧整屏跳 10%。
     */
    private fun enterZoomOf(edge: TransitionEdge, t: Float, sampled: Float): Float {
        if (enterZoomEdge != edge) {
            enterZoomEdge = edge
            // 起点必须是该边的起点态，不能取「上一次见过的静止值」：
            // 设备在 LOCK 停过就会把 1.1 一直挂着，连两端都是 1.0 的边也被补成 1.1→1.0
            SystemSceneMotion.sampleStatic(edge.from, enterFromLayers)
            val from = enterFromLayers.wallpaperScale
            if (t < 0.02f && from > 0f && kotlin.math.abs(from - sampled) > 1e-3f) {
                enterZoomFrom = from
                enterZoomTo = sampled
                enterZoomStartMs = SystemClock.uptimeMillis()
                logThrottled("stage-enter-zoom", "入边补间起 from=$from to=$sampled edge=$edge")
            } else {
                enterZoomFrom = 0f
            }
        }
        if (enterZoomFrom <= 0f) return sampled
        val elapsed = SystemClock.uptimeMillis() - enterZoomStartMs
        if (WallpaperZoomSettle.done(elapsed)) {
            enterZoomFrom = 0f
            return sampled
        }
        return WallpaperZoomSettle.zoomAt(enterZoomFrom, enterZoomTo, elapsed)
    }

    private val choreoCallbacks = WeakHashMap<AodTransitionLayer, Choreographer.FrameCallback>()

    /** 层 → 上次真正出帧的 vsync 时刻。 */
    private val lastPumpNanos = WeakHashMap<AodTransitionLayer, Long>()

    /** 层 → 当前是否已被节拍门限速（只用于一次性诊断）。 */
    private val frameCapped = WeakHashMap<AodTransitionLayer, Boolean>()

    /** 层 → 出帧间隔统计：[帧数, 累计纳秒, 最小间隔, 超过 21ms 的帧数]。 */
    private val paceStat = WeakHashMap<AodTransitionLayer, LongArray>()

    /**
     * 出帧节拍门：单帧成本高于 120Hz 的 8.3ms 槽，逐 vsync 抢帧会让帧间隔在
     * 8.3/16.6/25ms 之间跳（2/2/3 节拍），看起来一顿一顿；隔一个 vsync 出一次
     * 即得到整齐的 16.6ms 节拍。60Hz 屏上 vsync 间隔本就 ≥16.6ms，门恒开。
     */
    private fun frameDue(layer: AodTransitionLayer, frameTimeNanos: Long): Boolean {
        val last = lastPumpNanos[layer] ?: 0L
        if (AodFramePacing.due(last, frameTimeNanos)) {
            if (last > 0L && frameTimeNanos > last) recordPace(layer, frameTimeNanos - last)
            lastPumpNanos[layer] = frameTimeNanos
            frameCapped.remove(layer)
            return true
        }
        if (frameCapped[layer] != true) {
            frameCapped[layer] = true
            logThrottled("stage-frame-pacing", "单帧成本高于 120Hz 槽，出帧限到 60Hz 节拍")
        }
        return false
    }

    /** 累积出帧间隔，每 120 帧打一条汇总：平均/最小间隔与掉槽帧数直接反映观感是否均匀。 */
    private fun recordPace(layer: AodTransitionLayer, gapNanos: Long) {
        val stat = paceStat[layer] ?: LongArray(4).also { it[2] = Long.MAX_VALUE; paceStat[layer] = it }
        stat[0]++
        stat[1] += gapNanos
        if (gapNanos < stat[2]) stat[2] = gapNanos
        if (gapNanos > 21_000_000L) stat[3]++
        if (stat[0] < 120L) return
        Lg.i(TAG, "stage-pace n=${stat[0]} avg=${stat[1] / stat[0] / 1_000_000L}ms min=${stat[2] / 1_000_000L}ms over21=${stat[3]}")
        stat[0] = 0L
        stat[1] = 0L
        stat[2] = Long.MAX_VALUE
        stat[3] = 0L
    }

    /** 层 → 挂载舞台：转场中途宿主会把子视图全摘掉，靠这份账本把层挂回去。 */
    private val layerStage = WeakHashMap<AodTransitionLayer, ViewGroup>()

    /** 层 → 实际挂载点：息屏根压住系统时钟时，层挂在息屏根之外。 */
    private val layerMount = WeakHashMap<AodTransitionLayer, MountPoint>()

    private class MountPoint(val parent: ViewGroup, val index: Int)

    /** 内部时间轴需要自己续帧：宿主静止时不会重绘，只靠 OnPreDraw 会停在中途。 */
    private fun startChoreographer(layer: AodTransitionLayer): Boolean {
        if (choreoCallbacks.containsKey(layer)) {
            logThrottled("stage-choreo-rearm", "帧回调本就在位，不重复武装 att=${layer.isAttachedToWindow}")
            return false
        }
        // 建边事件走 binder 线程，取不到 Looper 时不能把回调留在账本里：残留会让主线程后续武装被当成「已在位」
        val choreo = try {
            Choreographer.getInstance()
        } catch (t: Throwable) {
            logThrottled(
                "stage-choreo-nolooper",
                "当前线程无 Looper，帧回调不在此武装 ${t.javaClass.simpleName}",
            )
            return false
        }
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!frameDue(layer, frameTimeNanos)) {
                    if (layer.isAttachedToWindow) {
                        runCatching { choreo.postFrameCallback(this) }
                    } else {
                        choreoCallbacks.remove(layer)
                    }
                    return
                }
                val playing = try {
                    pump(layer, "choreo")
                } catch (t: Throwable) {
                    Lg.e(TAG, "stage-choreo-err ${t.javaClass.simpleName}: ${t.message}", t)
                    false
                }
                if (playing && layer.isAttachedToWindow) {
                    runCatching { choreo.postFrameCallback(this) }
                } else {
                    choreoCallbacks.remove(layer)
                    logThrottled("stage-choreo-stop", "转场收尾，帧回调已撤")
                }
            }
        }
        choreoCallbacks[layer] = callback
        if (!runCatching { choreo.postFrameCallback(callback) }.isSuccess) {
            choreoCallbacks.remove(layer)
            logThrottled("stage-choreo-nolooper", "帧回调投递失败，已清账本")
            return false
        }
        logThrottled("stage-choreo-start", "内部时间轴起播，帧回调已武装")
        return true
    }

    private fun stopChoreographer(layer: AodTransitionLayer) {
        val callback = choreoCallbacks.remove(layer) ?: return
        runCatching { Choreographer.getInstance().removeFrameCallback(callback) }
    }

    /**
     * 宿主切换三态时会把舞台子视图整体摘掉，自绘层随之 detach（转场期内 onDraw 不再执行）。
     * 每帧只在「已 detach 且舞台仍上屏」时挂回一次，静止态由调用方保证不会走到这里。
     */
    private fun reattachIfDetached(layer: AodTransitionLayer) {
        if (layer.isAttachedToWindow) return
        val stage = layerStage[layer] ?: run {
            logThrottled("stage-reattach-nostage", "层已脱离且无舞台记录，无法挂回")
            return
        }
        if (!stage.isAttachedToWindow) {
            logThrottled(
                "stage-reattach-stagegone",
                "层已脱离且舞台已下屏 stage=${stage.javaClass.simpleName}",
            )
            return
        }
        if (layer.parent != null) return
        val point = layerMount[layer] ?: MountPoint(stage, 0)
        point.parent.addView(
            layer,
            point.index.coerceIn(0, point.parent.childCount),
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        logThrottled("stage-reattach", "层被宿主摘掉，已挂回 stage=${stage.javaClass.simpleName}")
    }

    /** 返回本帧是否仍在播放（供帧回调决定是否续帧）；via 标明本次调用的驱动方。 */
    private fun pump(layer: AodTransitionLayer, via: String): Boolean {
        if (!refreshGate()) {
            logThrottled("stage-pump-gate", "帧泵空转：门控关闭，本帧直接退出")
            settledLayers.remove(layer)
            doneEdges.remove(layer)
            layer.bind(null, null, playing = false)
            layer.bindEffect(null, 0f)
            layer.bindWorld(null, SceneState.AOD, null, 0f, 0f, 0f, false, 0f)
            handBackSystemContent(layer)
            releaseContentLayers(layer)
            clockTails.remove(layer)
            cancelV2ClockTail(layer)
            return false
        }
        reattachIfDetached(layer)
        if (layer.heldSurface != null && holdUntilNewEdge(layer)) return true
        val pumpSurface = surfaceStateOf(layer)
        // 放行面＝本帧真正在画的那一面，不等于宿主面：
        // ① 息屏边整条边按息屏面画（预挂到窗口根、改挂覆盖窗时宿主类名都判不出息屏面）；
        // ② 宿主与落位面不一致时（已亮而宿主仍是息屏根）按落位面，避免越权画锁屏。
        val edgeNow = AodHandoffHook.currentEdgeOrNull()
        val gateSurface = if (AodStaticSurfacePolicy.edgeHitsAod(edgeNow)) {
            SceneState.AOD
        } else {
            staticState(layer)
        }
        if (!surfaceGate(gateSurface)) {
            logThrottled("stage-surface-off", "该面开关关闭，撤效果 surface=$gateSurface host=$pumpSurface")
            settledLayers.remove(layer)
            doneEdges.remove(layer)
            layer.bind(null, null, playing = false)
            layer.bindEffect(null, 0f)
            layer.bindWorld(null, SceneState.AOD, null, 0f, 0f, 0f, false, 0f)
            handBackSystemContent(layer)
            releaseContentLayers(layer)
            clockTails.remove(layer)
            disarmDrift(layer)
            disarmDisplayWake(layer)
            return false
        }
        if (gateSurface == SceneState.AOD && !displayAllowsAod()) {
            releaseForDisplay(layer)
            settledLayers.remove(layer)
            doneEdges.remove(layer)
            return false
        }
        // 桌面不在本进程：息屏→桌面整条边只能由自建覆盖窗承载。
        // 唤醒直达桌面时宿主面板全程不可见，不搬窗这条边一帧都落不到屏上，只能看到系统硬切。
        // 边已走完不再补挂：收尾后重建窗口只会闪出一块空窗，白耗一次布局。
        val edgeLeft = AodHandoffHook.bridgeOrNull()?.clock?.state()?.let { it.t < 1f } ?: true
        if (edgeNow == TransitionEdge.AOD_TO_HOME && !layer.isShown && edgeLeft &&
            overlayEdge != edgeNow
        ) {
            val ownHost = mounted.entries.firstOrNull { it.value === layer }?.key
            if (ownHost != null && mountOverlayAfterDetach(edgeNow, ownHost)) {
                logThrottled("stage-aod-home-ov", "息屏→桌面宿主不可见，改挂覆盖窗")
                return true
            }
        }
        // 息屏在屏时就把覆盖窗建好：临场建窗要等布局，唤醒边首帧会画在未上屏的窗口上。
        // 静止态可能一直不落位（镜片自转让世界层常动），不能只靠 applyStatic 触发。
        if (pumpSurface == SceneState.AOD && aodRootVisible(layer)) prewarmOverlayStage()
        if (pumpSurface == SceneState.AOD && !aodRootVisible(layer)) {
            // 层挂在息屏根之外时，息屏根 GONE 就代表不在息屏态，不能把世界层留在锁屏/桌面上。
            // 目标是锁屏的边例外：窗口根就是合法舞台，撤层这一刻改挂过去续播，否则整条边零帧。
            val exitEdge = AodHandoffHook.currentEdgeOrNull()
            val handover = when {
                LazyMountPolicy.continuesOnLockStage(exitEdge) -> mountLockStageForAodExit(exitEdge!!)
                LazyMountPolicy.continuesOnOverlayStage(exitEdge) -> mountOverlayStageForAodExit(exitEdge!!)
                else -> false
            }
            logThrottled(
                "stage-aod-hidden",
                "息屏根不可见，撤效果 handover=$handover edge=$exitEdge " +
                    "att=${layer.isAttachedToWindow} shown=${layer.isShown} " +
                    "parent=${layer.parent?.javaClass?.simpleName ?: "null"} " +
                    "stage=${layerStage[layer]?.javaClass?.simpleName ?: "null"} " +
                    "stageShown=${layerStage[layer]?.isShown}",
            )
            if (!handover) {
                settledLayers.remove(layer)
                doneEdges.remove(layer)
                layer.bind(null, null, playing = false)
                layer.bindEffect(null, 0f)
                layer.bindWorld(null, SceneState.AOD, null, 0f, 0f, 0f, false, 0f)
                handBackSystemContent(layer)
                releaseContentLayers(layer)
                clockTails.remove(layer)
                cancelV2ClockTail(layer)
                disarmDrift(layer)
                disarmDisplayWake(layer)
                stopChoreographer(layer)
                return false
            }
            // 改挂成功但新边还没起播：这段时间钉住息屏面继续出像素。
            // 撤层会让迁移窗口整屏空（实测黑 2 帧）；就地按旧边收尾则会先闪一帧锁屏静止态。
            holdAodSurface(layer, exitEdge!!)
            return true
        }
        if (secureInputUnderLayer(layer)) {
            logThrottled("stage-secure", "安全输入界面会被本层盖住，撤效果")
            settledLayers.remove(layer)
            doneEdges.remove(layer)
            layer.bind(null, null, playing = false)
            layer.bindEffect(null, 0f)
            layer.bindWorld(null, SceneState.AOD, null, 0f, 0f, 0f, false, 0f)
            handBackSystemContent(layer)
            releaseContentLayers(layer)
            clockTails.remove(layer)
            cancelV2ClockTail(layer)
            return false
        }
        val bridge = AodHandoffHook.bridgeOrNull()
        if (bridge == null) {
            logThrottled("stage-nobridge", "求值桥未就绪")
            settledLayers.remove(layer)
            doneEdges.remove(layer)
            layer.bind(null, null, playing = false)
            layer.bindEffect(null, 0f)
            layer.bindWorld(null, SceneState.AOD, null, 0f, 0f, 0f, false, 0f)
            handBackSystemContent(layer)
            releaseContentLayers(layer)
            clockTails.remove(layer)
            cancelV2ClockTail(layer)
            return false
        }
        AodHandoffHook.refreshRevealCapability()
        bridge.advance()
        // 系统泵中途停写（实测熄屏换边后冻在上一个 t 约 200ms）时当场改由内部时间轴续播：
        // 帧回调触发、每个停写期只接管一次，系统一恢复写入就由系统进度覆盖回来。不是定时轮询。
        if (!TransitionSignalBus.gateOpen()) {
            val stalledEdge = bridge.clock.state().edge
            if (bridge.clock.pumpStalled() && stalledEdge != null) {
                if (stallResumeEdge != stalledEdge) {
                    stallResumeEdge = stalledEdge
                    stallResumeAtMs = SystemClock.uptimeMillis()
                    stallResumeFrames = 0
                    logThrottled(
                        "stage-stall-resume",
                        "系统泵停写，内部时间轴从当前进度续播 edge=$stalledEdge " +
                            "t=${"%.3f".format(bridge.clock.state().t)}",
                    )
                    playEdge(layer, stalledEdge)
                }
            } else if (stallResumeEdge != null) {
                // 停写期实际出了几帧决定「续播有没有用」：0 帧说明这段确实没有绘制机会。
                Lg.i(
                    TAG,
                    "stage-stall-summary: edge=$stallResumeEdge frames=$stallResumeFrames " +
                        "ms=${SystemClock.uptimeMillis() - stallResumeAtMs}",
                )
                stallResumeEdge = null
            }
        }
        val params = bridge.evaluateNow()
        val edge = params.edge
        // 预挂的解锁窗只消费解锁边，旧边清空时由原宿主保留末帧。
        if (unlockHandoff?.target === layer && edge != TransitionEdge.LOCK_TO_HOME) return false
        // 已离开锁屏才兜底撤压暗：完结的旧边会一直挂在桥上，按「有边就撤」会在密码盘出现时撤掉让位。
        // V2 门开时旧桥停在冻结边（可能正是 LOCK_TO_HOME），让位只能由 V2 或系统显隐信号清。
        if (!TransitionSignalBus.gateOpen() && BouncerVeilPolicy.clearOnEdge(edge)) {
            clearBouncerVeil("edge=$edge")
        }
        val cs = bridge.clock.state()
        logFast(
            "stage-pump-tick",
            "edge=$edge t=${"%.3f".format(params.t)} ct=${"%.3f".format(cs.t)} " +
                "src=${cs.source} playing=${cs.playing} saw=${bridge.clock.pumpSawMovement()} " +
                "active=${params.active} surface=$pumpSurface att=${layer.isAttachedToWindow} " +
                "via=$via choreo=${choreoCallbacks.containsKey(layer)}",
        )
        // 灭屏边默认交回系统的平滑熄屏动画：本层再压一遍会与系统错相（回弹闪一下）。
        // 但系统那条路中间会关屏（本机约 0.6s 纯黑）；模块接管显示状态后由本层自己演这条边。
        if (DozingEntryGate.defersToSystem(
                pumpSurface,
                edge,
                isDozingOnLockHost(layer),
                AodContinuousHook.active(),
            )
        ) {
            if (settledLayers[layer] != settledKey(edge, SceneState.LOCK)) {
                settledLayers[layer] = settledKey(edge, SceneState.LOCK)
                doneEdges.remove(layer)
                layer.bind(null, null, playing = false)
                layer.bindEffect(null, 0f)
                layer.bindWorld(null, SceneState.LOCK, null, 0f, 0f, 0f, false, 0f)
                layer.bindSelfClock(null)
                syncSystemAodContent(layer, active = false)
                syncLockClockHidden(layer, active = false)
                releaseContentLayers(layer)
                clockTails.remove(layer)
                cancelV2ClockTail(layer)
                logThrottled(
                    "stage-dozing-sysanim",
                    "灭屏边交回系统平滑动画 edge=$edge surface=$pumpSurface",
                )
            }
            return false
        }
        if (edge != null && !AodSurfaceGate.edge(gateEnabled, edge, screenShow, lockShow)) {
            // 该边被开关挡住时也是静止态：同一「边+面」只落一次，否则「撤 → 重推压暗」每帧互相续帧
            if (settledLayers[layer] == settledKey(edge, staticState(layer))) return false
            logThrottled("stage-edge-gate", "该边两端均未开，不起播 edge=$edge")
            layer.bind(null, null, playing = false)
            clockTails.remove(layer)
            applyStatic(layer)
            settledLayers[layer] = settledKey(edge, staticState(layer))
            return false
        }
        // V2 门开时系统泵不再推进旧桥，桥会停在最后一条非息屏边；照它取层会把息屏世界画成全透明，
        // 压暗也按那条边的终点态给。幕布收起后交给静止链，幕布在画时仍留给幕布，避免两套输入写同一层。
        if (TransitionSignalBus.gateOpen() && !TransitionSignalBus.curtainShowing()) {
            if (settledLayers[layer] == settledKey(null, staticState(layer))) return false
            layer.bind(null, null, playing = false)
            clockTails.remove(layer)
            applyStatic(layer)
            settledLayers[layer] = settledKey(null, staticState(layer))
            logThrottled(
                "stage-static-v2-${staticState(layer).name}",
                "V2 下静止链接管 state=${staticState(layer)} 旧边=$edge " +
                    "dim=${"%.2f".format(sceneLayers.dim)} aod=${"%.2f".format(sceneLayers.aodAlpha)} " +
                    "lk=${"%.2f".format(sceneLayers.lockAlpha)} ha=${"%.2f".format(sceneLayers.homeAlpha)} " +
                    "wp=${"%.3f".format(sceneLayers.wallpaperScale)}",
            )
            return false
        }
        if (edge == null || !params.active) {
            if (settledLayers[layer] == settledKey(null, staticState(layer))) return false
            layer.bind(null, null, playing = false)
            clockTails.remove(layer)
            applyStatic(layer)
            settledLayers[layer] = settledKey(null, staticState(layer))
            Lg.i(TAG, "stage-static: edge=$edge active=${params.active} state=${staticState(layer)}")
            return false
        }
        val running = clockTails[layer]
        if (running != null && running.edge != edge) clockTails.remove(layer)
        // 退场/时钟进场与逐帧日志必须用同一个取时点，且要在清边起点之前取，否则边末帧取不到实测值
        val elapsedNow = if (edgeStartMs > 0L) SystemClock.uptimeMillis() - edgeStartMs else -1L
        // 息屏时钟从整条息屏链起算（改发不重启）；退场窗仍按本边起点
        val clockElapsed = aodEntryElapsedMs().let { if (it >= 0L) it else elapsedNow }
        val edgeDone = params.t >= 1f
        if (!edgeDone) clockTailDone.remove(layer)
        if (edgeDone) {
            if (overlayEdge == edge) scheduleOverlayRemoval("edge-done")
            noteClockTail(layer, edge, clockElapsed)
            if (edge.to == SceneState.AOD) aodEntryStartMs = 0L
            clearEdgeStart()
        }
        // 非息屏舞台落位后按静止态收尾：求值器会把 active 一直挂到系统收边，
        // 继续按末帧参数整层铺会把压暗与效果层永久留在锁屏/桌面上。
        // 息屏舞台同样收：世界层不再随时间变化时继续整屏重算只会把 OnPreDraw 拖成满帧。
        val aodWorldIdle = staticState(layer) == SceneState.AOD && !stillWorldAnimating(layer)
        val settleNow = edgeDone && !cs.playing && !clockTails.containsKey(layer) &&
            enterZoomFrom <= 0f && (staticState(layer) != SceneState.AOD || aodWorldIdle)
        if (settleNow) {
            if (settledLayers[layer] == settledKey(edge, staticState(layer))) return false
            if (doneEdges[layer] == edge) {
                settledLayers[layer] = settledKey(edge, staticState(layer))
                applyStatic(layer)
                Lg.i(TAG, "stage-settle: edge=$edge state=${staticState(layer)} worldIdle=$aodWorldIdle")
                dumpAodTree(layer, "settle-${staticState(layer).name}")
                return false
            }
            doneEdges[layer] = edge
        } else {
            doneEdges.remove(layer)
        }
        settledLayers.remove(layer)
        val edgeMs = stageEdgeMs(edge)
        SystemSceneMotion.sample(edge, params.t, sceneLayers, edgeMs = edgeMs, elapsedMs = elapsedNow, clockElapsedMs = clockElapsed)
        applyLockExitElapsed(edge, elapsedNow)
        sceneLayers.wallpaperScale = WallpaperZoomSettle.edgeZoom(
            edge, params.t, enterZoomOf(edge, params.t, sceneLayers.wallpaperScale),
        )
        // 本层不画桌面图标：内容段整窗不透明，末尾短淡出让真桌面接手，避免图标被压住整条边。
        // 淡的是层内内容，不是整窗：自绘钟要飞到落点再交接，跟窗一起淡会在半路消失。
        val overlay = overlayHost
        if (overlay != null && mounted[overlay] === layer) {
            if (overlayEdge == edge) {
                // 一律走尾淡：息屏→桌面也不能按息屏进度提前淡，桌面窗口合成前淡完会露黑底
                val fade = if (layer.unlockPaint == DirectUnlockPolicy.Paint.NORMAL) {
                    StageOverlayFadePolicy.alpha(edge, params.t, sceneLayers.homeAlpha)
                } else 0f
                layer.veilOverHome = edge == TransitionEdge.AOD_TO_HOME
                if (overlay.alpha != 1f) overlay.alpha = 1f
                layer.bindContentAlpha(fade)
                logFast(
                    "stage-overlay-state",
                    "hid=${System.identityHashCode(overlay)} alpha=${"%.3f".format(fade)} " +
                        "att=${overlay.isAttachedToWindow} shown=${overlay.isShown} " +
                        "size=${overlay.width}x${overlay.height} t=${"%.3f".format(params.t)} ha=${"%.3f".format(sceneLayers.homeAlpha)}",
                    FAST_THROTTLE_MS,
                )
            }
        } else {
            layer.veilOverHome = false
            layer.bindContentAlpha(1f)
        }
        val targetState = staticState(layer)
        layer.surface = targetState
        layer.bind(params, sceneLayers, playing = true)
        // 边已走完的息屏静止段按静止语义绑世界层：继续带已结束的边会让世界层永远按边内末帧渲染
        // （手绘不再逐帧补点、镜片自转门被关）。
        val worldEdge = if (edgeDone && pumpSurface == SceneState.AOD) null else edge
        applyWorld(layer, staticState(layer), worldEdge, params.t, sceneLayers.aodAlpha)
        val appliedClock = applyClockAnchor(layer, edge, params.t, sceneLayers.aodClockScale)
        applyEffect(
            layer,
            EffectOverlayPolicy.visibilityAt(
                staticState(layer), edge, params.t,
                aodWallpaper = aodGlassWallpaper(),
            ),
            sceneLayers.wallpaperScale,
        )
        applyContentLayers(layer, params, sceneLayers, edge)
        applyPills(layer)
        applyWidgets(layer)
        if (stallResumeEdge != null) stallResumeFrames++
        // 边内逐帧间隔：断帧本身就要能统计（不依赖全量日志开关），全量日志再额外记每帧一行。
        val edgeTicking = edge != null && params.t < 1f
        if (edgeTicking) {
            val nowMs = SystemClock.uptimeMillis()
            val dt = if (lastEdgeFrameAtMs == 0L) -1L else nowMs - lastEdgeFrameAtMs
            lastEdgeFrameAtMs = nowMs
            if (dt >= EDGE_FRAME_GAP_MS) {
                if (edgeGapEdge != edge) {
                    edgeGapEdge = edge
                    edgeGapCount = 0
                }
                edgeGapCount++
                if (edgeGapCount <= EDGE_GAP_LOG_MAX) {
                    Lg.i(
                        TAG,
                        "stage-edge-gap edge=$edge dt=${dt}ms t=${"%.3f".format(params.t)} " +
                            "src=${bridge.clock.state().source} n=$edgeGapCount",
                    )
                }
            }
            if (EngineLog.fullLogEnabled()) {
                EngineLog.log(
                    "AodStage",
                    "edge-frame edge=$edge t=${"%.3f".format(params.t)} dt=$dt " +
                        "src=${bridge.clock.state().source} wp=${"%.3f".format(sceneLayers.wallpaperScale)}",
                )
            }
        } else {
            edgeGapEdge = null
            edgeGapCount = 0
            lastEdgeFrameAtMs = 0L
        }
        if (edgeDone && targetState == SceneState.AOD && stillWorldAnimating(layer)) {
            ensureStillFrameDriver(layer)
        }
        if (clockTails.containsKey(layer) || enterZoomFrom > 0f) startChoreographer(layer)
        logThrottled(
            "stage-frame",
            "edge=$edge t=${"%.3f".format(params.t)} mask=${params.maskEnabled} byFrame=${params.maskByFrame} r=${"%.0f".format(params.maskRadius)} dim=${"%.2f".format(sceneLayers.dim)} clock=${"%.3f".format(sceneLayers.aodClockScale)}",
        )
        // 记实际落到屏幕上的姿态（原地淡出时它就是恒定的本端锚点），
        // 不记状态机插值：无承接钟时插值结果不参与渲染，照它打日志会判成「钟在飞」
        val fallbackPose = DesktopClockAnchorBridge.machine.pose
        val clockCx = appliedClock?.centerX ?: fallbackPose.centerX
        val clockCy = appliedClock?.centerY ?: fallbackPose.centerY
        val clockScale = appliedClock?.scale ?: fallbackPose.scale
        val clockAlpha = appliedClock?.alpha ?: fallbackPose.alpha
        val fastLine = "edge=$edge t=${"%.3f".format(params.t)} em=$edgeMs el=$elapsedNow dim=${"%.3f".format(sceneLayers.dim)} " +
            "wp=${"%.3f".format(sceneLayers.wallpaperScale)} aod=${"%.3f".format(sceneLayers.aodAlpha)} " +
            "cx=${"%.4f".format(clockCx)} cy=${"%.4f".format(clockCy)} " +
            "s=${"%.4f".format(clockScale)} a=${"%.3f".format(clockAlpha)} " +
            "maskR=${"%.0f".format(params.maskRadius)} " +
            "att=${layer.isAttachedToWindow} shown=${layer.isShown} par=${layer.parent?.javaClass?.simpleName ?: "null"} " +
            "lk=${"%.3f".format(sceneLayers.lockAlpha)} ha=${"%.3f".format(sceneLayers.homeAlpha)} " +
            "ex=${"%.3f".format(lockExitLastEased)} " +
            "dw=${"%.3f".format(lastDriftWeight)} " +
            "ck=${"%.4f".format(sceneLayers.aodClockScale)}"
        // 边内按 120ms 采；落位那一帧不受节流，否则端点会被吞掉、逐帧判据判不了终点
        if (params.t < 1f) {
            // 边还在跑 ⇒ 上次落位账本作废，否则同一条边第二次播放的末帧会被吞
            fastDoneEdge = null
            val lockExit = edge == TransitionEdge.LOCK_TO_HOME || edge == TransitionEdge.HOME_TO_LOCK
            // 系统泵接管后整条边只有约 300ms、退场窗仅其前四分之一：必须逐帧采才量得到窗口宽窄
            val pumpFed = AodHandoffHook.bridgeOrNull()?.clock?.pumpSawMovement() == true
            val fastMs = if (lockExit && pumpFed) 0L else FAST_THROTTLE_MS
            logFast("stage-frame-fast", fastLine, fastMs)
        } else if (fastDoneEdge != edge) {
            fastDoneEdge = edge
            Lg.i(TAG, "stage-frame-fast: $fastLine")
        }
        return !edgeDone || clockTailPending(layer)
    }

    /**
     * 锁屏↔桌面的退场侧改按边起点墙钟求值：系统泵会把整条边压到几百毫秒，
     * 按 t 查表会把 200ms 退场缩成几十毫秒并在泵首写处跳变；墙钟与边长无关。
     *
     * 只覆盖离场层（解锁退锁屏、上滑回锁退桌面），进场侧原样；起点未知时退回 t 口径。
     */
    private fun applyLockExitElapsed(edge: TransitionEdge, elapsedMs: Long) {
        if (edge != TransitionEdge.LOCK_TO_HOME && edge != TransitionEdge.HOME_TO_LOCK) return
        if (elapsedMs < 0L) return
        val eased = SystemSceneMotion.lockExitEased(elapsedMs)
        // 同一帧内保持单向：系统时钟回拨或补帧会让 elapsed 倒退，退场不许回涨
        if (eased < lockExitLastEased) return
        lockExitLastEased = eased
        if (edge == TransitionEdge.LOCK_TO_HOME) {
            sceneLayers.lockAlpha = 1f - eased
            sceneLayers.lockScale = SystemSceneMotion.lockExitScale(
                SystemSceneMotion.LOCK_SCALE_PANORAMIC_FROM,
                SystemSceneMotion.LOCK_SCALE_PANORAMIC_TO,
                eased,
            )
        } else {
            sceneLayers.homeAlpha = 1f - eased
            sceneLayers.homeScale = SystemSceneMotion.lockExitScale(1f, SystemSceneMotion.HOME_SCALE_IN, eased)
        }
    }

    /** 记录边起点：同一边不重置，换边才重新计时并清单调账本。 */
    private fun markEdgeStart(edge: TransitionEdge) {        if (edgeStartEdge == edge && edgeStartMs > 0L) return
        edgeStartEdge = edge
        edgeStartMs = SystemClock.uptimeMillis()
        lockExitLastEased = -1f
    }

    /** 边结束/撤回时清起点与单调账本，下次起播重新计时。 */
    private fun clearEdgeStart() {
        edgeStartEdge = null
        edgeStartMs = 0L
        lockExitLastEased = -1f
    }

    /**
     * 维护「进入息屏」链起点：目标为息屏的边只在没有在途链时才起表，
     * 改发 / 夹在中间的非息屏边不清表；离开息屏的边或撤回清表。
     */
    private fun noteAodEntryAnchor(edge: TransitionEdge?) {
        val now = SystemClock.uptimeMillis()
        if (edge == null) {
            aodEntryStartMs = 0L
            return
        }
        if (edge.to == SceneState.AOD) {
            val stale = aodEntryStartMs == 0L ||
                now - aodEntryStartMs > 2 * SystemSceneMotion.AOD_CLOCK_IN_MS.toLong()
            if (stale) aodEntryStartMs = now
        } else if (edge.from == SceneState.AOD) {
            aodEntryStartMs = 0L
        }
    }

    /** 息屏链已走毫秒；没有在途链时返回 -1（调用方退回按边起点计时）。 */
    private fun aodEntryElapsedMs(): Long =
        if (aodEntryStartMs > 0L) SystemClock.uptimeMillis() - aodEntryStartMs else -1L

    /** 静止态：按当前舞台可见性取静态分层，壁纸效果满强度，内容层交回系统。 */
    private fun applyStatic(layer: AodTransitionLayer) {
        val state = staticState(layer)
        if (BouncerVeilPolicy.clearOnStatic(state)) clearBouncerVeil("static=$state")
        // 系统底部只有 start/end 两槽，第 3 个起必须自绘；与有没有样式世界无关
        applyExtraPills(layer, state)
        // 没有样式世界时锁屏不归本层：自绘钟对不上系统按壁纸/通知随时序变化的锁屏钟，
        // 静止期整层交回，锁屏保持原厂时钟的位置与字号。
        if (state == SceneState.LOCK && worldSpec() == null) {
            val slot = effectiveEffects()
            val special = slot.specialId
            if (WallpaperEffectHook.sharesWithHome() &&
                EffectOverlayPolicy.needsBuild(slot.id, special)
            ) {
                // 跟随桌面：引擎画原图保住桌面，锁屏效果由本层叠加引擎已构建的帧。
                layer.surface = state
                layer.bind(null, sceneLayers, playing = false)
                layer.bindWorld(null, SceneState.AOD, null, 0f, 0f, 0f, false, 0f)
                layer.bindSelfClock(null)
                handBackSystemContent(layer)
                releaseContentLayers(layer)
                applyWidgets(layer)
                if (special == EffectCatalog.LOCK_SP_BOKEH ||
                    special == EffectCatalog.LOCK_SP_DEPTH_3D
                ) {
                    // 景深主体仍由本层画，背景效果来自共享帧。
                    applyEffect(layer, EffectOverlayPolicy.visibilityOf(state), sceneLayers.wallpaperScale)
                } else {
                    layer.bindEffect(null, EffectOverlayPolicy.visibilityOf(state))
                }
                layer.bindSharedWallpaper(true)
                WallpaperEffectHook.requestSharedFrame()
                logThrottled(
                    "stage-static-shared",
                    "锁屏跟随桌面：效果帧由舞台叠加 sp=$special",
                )
                return
            }
            if (special == EffectCatalog.LOCK_SP_BOKEH || special == EffectCatalog.LOCK_SP_DEPTH_3D) {
                // 景深主体必须压在系统锁屏钟之上：壁纸链不接景深，交回整层会连主体一起消失
                layer.surface = state
                layer.bind(null, sceneLayers, playing = false)
                layer.bindWorld(null, SceneState.AOD, null, 0f, 0f, 0f, false, 0f)
                layer.bindSelfClock(null)
                handBackSystemContent(layer)
                releaseContentLayers(layer)
                applyWidgets(layer)
                applyEffect(layer, EffectOverlayPolicy.visibilityOf(state), sceneLayers.wallpaperScale)
                logThrottled("stage-static-bokeh", "锁屏无世界层，保留主体叠层 state=$state")
                return
            }
            layer.surface = state
            layer.bind(null, null, playing = false)
            layer.bindEffect(null, 0f)
            layer.bindWorld(null, SceneState.AOD, null, 0f, 0f, 0f, false, 0f)
            handBackSystemContent(layer)
            releaseContentLayers(layer)
            applyWidgets(layer)
            logThrottled("stage-static-handback", "锁屏无样式世界，时钟交回系统")
            return
        }
        layer.surface = state
        SystemSceneMotion.sampleStatic(state, sceneLayers)
        enterZoomEdge = null
        enterZoomFrom = 0f
        layer.bind(null, sceneLayers, playing = false)
        // 幕布在画同一个照片世界时静态层不再重画：共用渲染器的纹理缓存会被两套输入反复打穿。
        if (state == SceneState.AOD && v2PhotoCurtainActive()) {
            logThrottled("stage-static-v2-skip", "V2 幕布在画照片世界，静止层不重画 state=$state")
        } else {
            applyWorld(layer, state, null, 0f, sceneLayers.aodAlpha)
        }
        applyEffect(
            layer,
            EffectOverlayPolicy.visibilityOf(state, aodWallpaper = aodGlassWallpaper()),
            sceneLayers.wallpaperScale,
        )
        releaseContentLayers(layer, keepClocks = true)
        syncLockNotifications(layer, findNotificationTarget(layer), null, 1f)
        if (state == SceneState.AOD && hostSurface(layer) != SceneState.AOD &&
            !AodContentClearance.panoramic(layer) && !bouncerVisible && displayDozing()
        ) {
            hiddenLockPose.set(0f, 1f, 0f, 0f)
            ContentLayerApply.apply(findLockRoot(layer), SceneState.LOCK, hiddenLockPose)
        }
        applyStaticClock(layer, state)
        // 小组件与时钟同属静止期内容：只在边内挂、边末就撤，等于设置里那堆开关白配
        applyWidgets(layer)
        if (state == SceneState.AOD) {
            armDrift(layer)
            if (stillWorldAnimating(layer)) startDriftFrames(layer)
            armDisplayWake(layer)
            prewarmOverlayStage()
        } else {
            disarmDrift(layer)
            disarmDisplayWake(layer)
            dropPrewarmedOverlay()
        }
    }

    /**
     * 息屏静止期先把覆盖窗建好（透明、不上层）。
     *
     * 唤醒边只有几百毫秒，临场建窗要等窗口挂载与首帧布局，实测会先闪一两帧桌面；
     * 窗口在位时改挂只差一层挂载，首帧就跟得上。
     */
    private fun prewarmOverlayStage() {
        val prev = overlayHost
        if (prev != null && prev.isAttachedToWindow) return
        val now = SystemClock.uptimeMillis()
        if (now - prewarmAtMs < PREWARM_RETRY_MS) return
        prewarmAtMs = now
        val ctx = stageContext() ?: return
        val host = ensureOverlayHost(ctx) ?: return
        host.alpha = 0f
        if (host !== prev) {
            Lg.i(TAG, "stage-overlay-prewarm hid=${System.identityHashCode(host)} att=${host.isAttachedToWindow}")
        }
    }

    private var prewarmAtMs = 0L

    /**
     * 预建窗只服务息屏期：离开息屏后必须撤，否则整块全屏窗口会跟着进程常驻。
     *
     * 正在承载边的窗口不在这里撤，交给边末 / 换边路径，避免把在画的边连窗摘掉。
     */
    private fun dropPrewarmedOverlay() {
        val host = overlayHost ?: return
        if (overlayEdge != null || mounted.containsKey(host)) return
        scheduleOverlayRemoval("aod-idle-exit")
    }

    /** 静止态时钟落位：按面取宿主与锚点，息屏叠防烧屏漂移。 */
    private fun applyStaticClock(layer: AodTransitionLayer, state: SceneState) {
        val stage = layer.parent as? ViewGroup ?: run {
            logThrottled("stage-restage-static", "父容器非 ViewGroup，本帧不落位时钟 state=$state")
            return
        }
        val surface = surfaceOf(layer)
        val machine = DesktopClockAnchorBridge.machine
        syncClockAnchors(machine)
        DesktopClockAnchorBridge.publishHandoff(null, 0f, state)
        val anchorState = if (surface == EditSurface.AOD) SceneState.AOD else SceneState.LOCK
        val machineAnchor = machine.anchorOf(anchorState)
        // 静止态与边内同口径消费元素偏移：只在边内叠加会让落位那帧跳回基值。
        val staticOffset = clockElementOffset(surface)
        val anchor = if (staticOffset.isZero) {
            machineAnchor
        } else {
            machineAnchor.copy(
                centerX = machineAnchor.centerX + staticOffset.dx,
                centerY = machineAnchor.centerY + staticOffset.dy,
            )
        }
        val visible = clockVisibility(surface, 1f)
        val posed = withHandPaintFade(
            withDrift(anchor, if (surface == EditSurface.AOD) 1f else 0f), anchorState, null,
        )
            .let { it.copy(alpha = it.alpha * visible) }
        // V2 补尾期：静止落位也要沿用边末进场系数，否则泵的下一帧会把钟弹回 1.0。
        val tailScale = v2ClockTails[layer]?.let { tail ->
            val elapsed = SystemClock.uptimeMillis() - tail.startMs
            AodClockEntry.scaleAt(AodClockEntry.tailProgress(elapsed, tail.elapsedAtEdgeMs))
        } ?: 1f
        val posedTail = if (tailScale == 1f) posed else posed.copy(scale = posed.scale * tailScale)
        val applied = syncSelfClock(layer, surface, anchorState, posedTail)
        val clock = clockViewOf(stage, surface)
        if (clock == null) {
            // 锁屏钟视图可能比落位帧晚一步进树；落位每「边+面」只跑一次，错过就再也不落 ⇒ 单次补偿。
            val retried = staticClockRetry[layer] == true
            logThrottled(
                "stage-static-noclock",
                "静止态未找到时钟 surface=$surface state=$state retried=$retried " +
                    clockMissDiag(stage, surface),
            )
            if (!retried) retryStaticClockOnce(layer)
            return
        }
        staticClockRetry.remove(layer)
        ClockAnchorApply.apply(
            clock, anchorState, applied, "static",
            rest = clockBases[anchorState] ?: anchor,
            originAlpha = hiddenLockClocks[clock],
        )
        noteAodClockApplied(clock, anchorState)
    }

    /** 系统钟视图晚到一帧的补偿账本：每条落位只补一次，防成环。 */
    private val staticClockRetry = WeakHashMap<AodTransitionLayer, Boolean>()

    /**
     * 静止落位错过系统钟时再落一次。
     *
     * 落位去重按「边+面」只跑一次，钟视图晚进树就等于这一次白落；
     * 这里排一次单飞重落（事件驱动、每条只补一次），钟找回来就清账。
     */
    private fun retryStaticClockOnce(layer: AodTransitionLayer) {
        staticClockRetry[layer] = true
        layer.post {
            if (!layer.isAttachedToWindow) return@post
            applyStatic(layer)
            settledLayers[layer] = settledKey(AodHandoffHook.currentEdgeOrNull(), staticState(layer))
        }
    }

    private val driftRuns = WeakHashMap<AodTransitionLayer, Runnable>()

    /**
     * 防烧屏唤醒链：一次只排一个延迟任务，到点算下一次时刻再排。
     *
     * 过渡期用帧回调跟随，停留期完全静止不武装任何回调（无固定间隔轮询）。
     */
    private fun armDrift(layer: AodTransitionLayer) {
        if (driftRuns.containsKey(layer)) return
        if (!layer.isAttachedToWindow) return
        if (!surfaceGate(SceneState.AOD)) return
        if (!displayAllowsAod()) return
        val now = SystemClock.uptimeMillis()
        val run = Runnable {
            driftRuns.remove(layer)
            if (!layer.isAttachedToWindow || !surfaceGate(SceneState.AOD)) return@Runnable
            if (!displayAllowsAod()) return@Runnable
            if (staticState(layer) != SceneState.AOD) return@Runnable
            applyStaticClock(layer, SceneState.AOD)
            refreshStillWorld(layer)
            if (AodDriftSchedule.gliding(SystemClock.uptimeMillis()) || stillWorldAnimating(layer)) {
                startDriftFrames(layer)
            } else {
                armDrift(layer)
            }
        }
        val delay = AodDriftSchedule.delayToNext(now)
        val handler = layer.handler
        val posted = handler != null && runCatching { handler.postDelayed(run, delay) }.getOrDefault(false)
        if (!posted) {
            logThrottled("stage-drift-nopost", "延迟任务未排上 handler=${handler != null}")
            return
        }
        driftRuns[layer] = run
        logThrottled("stage-drift-arm", "防烧屏下次唤醒 delay=${delay}ms")
    }

    /**
     * 静止态手绘重放刚起播：立刻武装静止帧回调，播完由 [stillWorldAnimating] 判否自行撤。
     *
     * 平时静止态只按防烧屏时刻唤醒，重放 2~3 秒等不到唤醒就会停在半幅。
     */
    private fun wakeStillReplayFrames(layer: AodTransitionLayer) {
        if (!layer.isAttachedToWindow) return
        if (driftFrames.containsKey(layer)) return
        if (staticState(layer) != SceneState.AOD) return
        if (!displayAllowsAod()) return
        startDriftFrames(layer)
        logThrottled("stage-replay-frames", "手绘重放起播，静止帧回调已武装")
    }

    private fun disarmDrift(layer: AodTransitionLayer) {
        val run = driftRuns.remove(layer) ?: return
        runCatching { layer.handler?.removeCallbacks(run) }
        stopDriftFrames(layer)
        logThrottled("stage-drift-disarm", "防烧屏唤醒已撤")
    }

    private val driftFrames = WeakHashMap<AodTransitionLayer, Choreographer.FrameCallback>()

    /** 过渡期逐帧跟随；过渡结束即撤回调并排下一次唤醒。 */
    private fun startDriftFrames(layer: AodTransitionLayer) {
        if (driftFrames.containsKey(layer)) return
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!frameDue(layer, frameTimeNanos)) {
                    if (layer.isAttachedToWindow) {
                        runCatching { Choreographer.getInstance().postFrameCallback(this) }
                    } else {
                        driftFrames.remove(layer)
                    }
                    return
                }
                if (!layer.isAttachedToWindow || !surfaceGate(SceneState.AOD) || staticState(layer) != SceneState.AOD) {
                    driftFrames.remove(layer)
                    return
                }
                if (!displayAllowsAod()) {
                    driftFrames.remove(layer)
                    releaseForDisplay(layer)
                    return
                }
                applyStaticClock(layer, SceneState.AOD)
                refreshStillWorld(layer)
                if (AodDriftSchedule.gliding(SystemClock.uptimeMillis()) || stillWorldAnimating(layer)) {
                    Choreographer.getInstance().postFrameCallback(this)
                } else {
                    driftFrames.remove(layer)
                    armDrift(layer)
                }
            }
        }
        driftFrames[layer] = callback
        Choreographer.getInstance().postFrameCallback(callback)
        logThrottled("stage-drift-glide", "防烧屏过渡期帧回调已武装")
    }

    private fun stopDriftFrames(layer: AodTransitionLayer) {
        val callback = driftFrames.remove(layer) ?: return
        runCatching { Choreographer.getInstance().removeFrameCallback(callback) }
    }

    /**
     * 息屏静止态是否需要逐帧：世界层在位且该样式的动参数非零才武装。
     *
     * 手绘完整重放不受动态总闸限制（它是内容本身而非装饰动效），播完即停。
     */
    private fun stillWorldAnimating(layer: AodTransitionLayer): Boolean {
        val spec = worldSpec() ?: return false
        if (AodWorldLayer.handPaintPlaying()) return true
        val e = displayEntry()
        if (!e.allowDynamic) return false
        val s = settingsCached() ?: return false
        val window = spinWindowSpeed(SystemClock.uptimeMillis())
        val animating = AodSpinGate.stillAnimating(
            e.allowDynamic, spec.lens,
            s.param(EffectParams.AOD_ROTATE_SPEED),
            s.param(EffectParams.AOD_COLOR_MIX),
            s.param(EffectParams.AOD_PHOTO_TILT),
            spec.photo != null && PhotoStyleMotion.tiltEnabled(spec.photo.id),
            spinWindowRunning = window > 0f,
        )
        logSpinGate("still", spec.lens, SceneState.AOD, null, animating, win = window)
        return animating
    }

    /** 自转门诊断：按结论判重，门关时也要能分辨是哪一项挡的。 */
    private fun logSpinGate(
        phase: String,
        isLens: Boolean,
        state: SceneState,
        edge: TransitionEdge?,
        on: Boolean,
        ramp: Float = 1f,
        win: Float = 1f,
    ) {
        val key = "$phase|$isLens|$state|$on"
        val now = SystemClock.uptimeMillis()
        // 同帧内静止重推与播放路径交替给出不同结论，按结论各自计时才不会每帧刷
        val last = spinGateAt[key]
        if (last != null && now - last < SPIN_GATE_LOG_MS) return
        spinGateAt[key] = now
        if (spinGateAt.size > 32) spinGateAt.clear()
        Lg.i(
            TAG,
            "stage-spin-gate phase=$phase lens=$isLens state=$state edge=$edge on=$on " +
                "ramp=${"%.2f".format(ramp)} win=${"%.2f".format(win)}",
        )
    }

    /** 每条结论（phase+样式+态+判定）各自限频，交替结论互不顶掉对方的时间闸。 */
    private val spinGateAt = HashMap<String, Long>()

    /** 逐帧重推静止态世界层输入：自转与混色随时间走，不重算系统分层。 */
    private fun refreshStillWorld(layer: AodTransitionLayer) {
        if (worldSpec() == null) return
        if (v2PhotoCurtainActive()) {
            logThrottled("stage-still-v2-skip", "V2 幕布在画照片世界，静止帧循环不重画")
            return
        }
        applyWorld(layer, SceneState.AOD, null, 0f, sceneLayers.aodAlpha)
        // 手绘重放期参数逐帧不变（进度在绘制里按时间轴取），只靠 bindWorld 的「参数变了」不会重绘：
        // 静止段必须每帧显式要一帧，否则一次醒来只补 900 点，整幅要拖到几十秒。
        if (AodWorldLayer.handPaintPlaying()) {
            layer.postInvalidate()
            logThrottled(
                "stage-replay-invalidate",
                "重放期续帧 att=${layer.isAttachedToWindow} shown=${layer.isShown} " +
                    "size=${layer.width}x${layer.height} alpha=${layer.alpha}",
            )
        }
    }

    /**
     * 内容层变换：src=边起点态、dst=边终点态，第三态不碰。
     *
     * AOD 容器 = 舞台自身（AOD 根布局）；LOCK 容器 = `keyguard_root_view`；
     * HOME 在 Launcher 进程，本进程无容器 ⇒ 只记账不写（跨进程另走桥）。
     */
    private fun applyContentLayers(
        layer: AodTransitionLayer,
        params: TransitionParams,
        layers: SystemSceneMotion.Layers? = null,
        edge: TransitionEdge? = null,
    ) {
        val hasWorld = worldSpec() != null
        val useLayers = layers != null && hasWorld
        when (ContentMotionSource.choose(layers != null, hasWorld)) {
            ContentMotionSource.Source.LAYERS ->
                ContentMotionSource.fill(layers!!, edge, contentGateNow(edge, params.t), contentPoses)
            ContentMotionSource.Source.PARAMS -> ContentLayerMapper.map(params, contentPoses)
        }
        logContentSource(useLayers, edge, params.t)
        val stage = layer.parent as? View
        val aodContainer = if (surfaceOf(layer) == EditSurface.AOD) stage else null
        val lockContainer = findLockRoot(layer)
        val lockNotifs = findNotificationTarget(layer)
        if (aodContainer != null && AodNotificationGate.containsStack(aodContainer, lockNotifs)) {
            ContentLayerApply.restore(aodContainer, SceneState.AOD)
        } else {
            ContentLayerApply.apply(aodContainer, SceneState.AOD, contentPoses.aod)
        }
        ContentLayerApply.apply(lockContainer, SceneState.LOCK, contentPoses.lock)
        syncLockNotifications(layer, lockNotifs, edge, contentPoses.lock.alpha)
        if (contentPoses.home.identity.not() && !homeLogged) {
            homeLogged = true
            Lg.i(TAG, "stage-content-home: 桌面容器在 Launcher 进程，本进程不写")
        }
    }

    /** 转场收尾：把两个容器、两侧时钟与大丸都还原成系统原样。 */
    private fun releaseContentLayers(layer: AodTransitionLayer, keepClocks: Boolean = false) {
        val stage = layer.parent as? View
        ContentLayerApply.restore(stage, SceneState.AOD)
        ContentLayerApply.restore(findLockRoot(layer), SceneState.LOCK)
        if (!keepClocks) {
            AodNotificationGate.release(layer)
            restoreClocks(layer)
            DesktopClockAnchorBridge.releaseHandoff("teardown")
        }
        PillPlacementApply.restoreAll(layer.rootView)
        if (!keepClocks) {
            widgetLayer?.release()
            layer.releaseAodLayout()
        }
    }

    /** 两面时钟各自还原：只撤本件写过的那一面，另一面不受影响。 */
    private fun restoreClocks(layer: AodTransitionLayer) {
        val stage = layer.parent as? ViewGroup ?: return
        ClockAnchorApply.restore(aodClockTarget(stage), SceneState.AOD)
        aodClockBound = null
        ClockAnchorApply.restore(findLockClock(stage), SceneState.LOCK)
    }

    // 优先在列表外层调节可见性，保留系统对列表及通知行的动画控制。
    private fun findNotificationTarget(layer: AodTransitionLayer): View? {
        val shared = id("shared_notification_container")
        if (shared != 0) layer.rootView.findViewById<View>(shared)?.let { return it }
        return findLockNotifications(layer)
    }

    private fun syncLockNotifications(
        layer: AodTransitionLayer, target: View?, edge: TransitionEdge?, lockAlpha: Float,
    ) {
        if (target == null || (edge == null && layer.surface != SceneState.AOD) ||
            (edge != null && !AodStaticSurfacePolicy.edgeHitsAod(edge))
        ) {
            AodNotificationGate.release(layer)
            return
        }
        val style = styleId()
        val partial = styleCache?.partial == true
        val panoramic = !partial && AodContentClearance.panoramic(layer)
        val factor = AodNotificationVisibility.factor(
            layer.surface, edge, partial, panoramic, bouncerVisible, lockAlpha,
        )
        if (AodNotificationGate.apply(layer, target, factor)) {
            logThrottled(
                "stage-notif-gate",
                "style=$style edge=$edge state=${layer.surface} partial=$partial panoramic=$panoramic " +
                    "target=${target.javaClass.simpleName} factor=$factor",
            )
        }
    }

    // 通知安全线使用真实列表的内边距。
    private fun findLockNotifications(layer: AodTransitionLayer): View? {
        val root = layer.rootView as? ViewGroup ?: return null
        val scrollerId = id("notification_stack_scroller")
        if (scrollerId != 0) {
            root.findViewById<View>(scrollerId)?.let { return it }
        }
        return findByClassSuffix(root, ".NotificationStackScrollLayout", depth = 0)
    }

    /** 锁屏根容器：反编译实证 `ShadeViewProviderModule` 用 `R.id.keyguard_root_view` 取。 */
    private fun findLockRoot(layer: AodTransitionLayer): View? {
        val id = id(ID_LOCK_ROOT)
        if (id == 0) {
            logThrottled("stage-lockroot-noid", "解析不到 keyguard_root_view 的 id，LOCK 内容层不施加")
            return null
        }
        val root = layer.rootView ?: return null
        val found = root.findViewById<View>(id)
        if (found == null) {
            logThrottled("stage-lockroot-miss", "树里没有 keyguard_root_view，LOCK 内容层不施加")
            return null
        }
        val kids = (found as? ViewGroup)?.childCount ?: -1
        logThrottled(
            "stage-lockroot",
            "lockRoot=${found.javaClass.simpleName} children=$kids size=${found.width}x${found.height}",
        )
        return found
    }

    /** 舞台是 AOD 根布局时静止态即息屏；退到窗口根时按锁屏处理。 */
    /** 宿主舞台的态：门控与收尾都按它判，与「当前画哪一面」分开。 */
    private fun hostSurface(layer: AodTransitionLayer): SceneState {
        val stage = layerStage[layer] ?: (layer.parent as? View) ?: return SceneState.LOCK
        return stateOfStage(stage)
    }

    /** 当前绘制面：换宿主等待期由 [AodTransitionLayer.heldSurface] 钉住；息屏共用锁屏根时落位保持息屏面。 */
    private fun staticState(layer: AodTransitionLayer): SceneState {
        // V2 收幕后的落位面以 V2 边终点为准：旧链接管账本不再随边推进，持握面会留在上一态
        if (com.coloros16.liquidglass.hook.aod.v2.TransitionSignalBus.gateOpen()) {
            v2SettledState?.let { return it }
        }
        val edgeNow = AodHandoffHook.currentEdgeOrNull()
        val base = AodStaticSurfacePolicy.resolve(
            hostSurface(layer),
            layer.heldSurface,
            AodStaticSurfacePolicy.edgeHitsAod(edgeNow),
            awakeOnAodHostStable(),
            displayDozing(),
        )
        val resolved = if (base != SceneState.AOD && isDozingOnLockHost(layer)) SceneState.AOD else base
        // 落位面变化要能取证：已亮而宿主仍是息屏根时翻成锁屏，这条就是「锁屏被息屏钟盖住」的反证。
        if (resolved != lastStaticFace) {
            lastStaticFace = resolved
            Lg.i(
                TAG,
                "stage-static-face $resolved host=${hostSurface(layer)} held=${layer.heldSurface} " +
                    "edge=$edgeNow awake=${screenAwake()} dozing=${displayDozing()}",
            )
        }
        return resolved
    }

    private var lastStaticFace: SceneState? = null

    /**
     * 设备已亮但宿主仍判息屏面的持续判定。
     *
     * 入息屏边落位后到真正进 DOZE 有百毫秒级间隙，此时也会「已亮 + 无息屏边」，
     * 必须连续满稳定窗才翻面，否则息屏瞬间会闪一帧锁屏。帧路径里只比两个时间戳，不是轮询。
     */
    private fun awakeOnAodHostStable(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (!screenAwake()) {
            awakeOnAodHostAt = 0L
            return false
        }
        if (awakeOnAodHostAt == 0L) {
            awakeOnAodHostAt = now
            return false
        }
        return now - awakeOnAodHostAt >= AOD_TO_LOCK_STABLE_MS
    }

    /** 设备是否可交互：TTL 懒读，读失败沿上一份。 */
    private fun screenAwake(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (awakeProbeAt != 0L && now - awakeProbeAt < AWAKE_PROBE_TTL_MS) return awakeProbeValue
        awakeProbeAt = now
        awakeProbeValue = try {
            val pm = Lg.processContext()?.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isInteractive ?: awakeProbeValue
        } catch (t: Throwable) {
            logThrottled("stage-awake-probe", "交互态读取失败 ${t.javaClass.simpleName} 沿用 $awakeProbeValue")
            awakeProbeValue
        }
        return awakeProbeValue
    }

    private var awakeOnAodHostAt = 0L
    private var awakeProbeAt = 0L
    private var awakeProbeValue = false

    private var displayDozingAt = 0L
    private var displayDozingValue = false

    /**
     * 面板真实显示态是否在 doze：宿主类名判面之外的独立证据。
     *
     * 只认 `STATE_DOZE/DOZE_SUSPEND`（息屏面真的在屏）；`STATE_OFF` 是整块灭屏，不算。
     * 读失败沿上一份，按 500ms TTL 供帧路径复用——不是定时轮询，只在已有帧里读一次。
     */
    private fun displayDozing(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (displayDozingAt != 0L && now - displayDozingAt < DISPLAY_DOZE_TTL_MS) return displayDozingValue
        displayDozingAt = now
        displayDozingValue = try {
            val ctx = Lg.processContext()
            val dm = ctx?.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val state = dm?.getDisplay(Display.DEFAULT_DISPLAY)?.state ?: Display.STATE_UNKNOWN
            state == Display.STATE_DOZE || state == Display.STATE_DOZE_SUSPEND
        } catch (t: Throwable) {
            logThrottled("stage-dozing-probe", "显示态读取失败 ${t.javaClass.simpleName} 沿用 $displayDozingValue")
            displayDozingValue
        }
        return displayDozingValue
    }

    /** 息屏与锁屏共用 NotificationShade 宿主：进入息屏边落位后仍按息屏态维持世界层与时钟。 */
    private fun isDozingOnLockHost(layer: AodTransitionLayer): Boolean {
        if (hostSurface(layer) == SceneState.AOD) return false
        if (!screenShow || !displayAllowsAod()) return false
        val bridge = AodHandoffHook.bridgeOrNull() ?: return false
        val edge = AodHandoffHook.currentEdgeOrNull() ?: return false
        return edge.to == SceneState.AOD && bridge.clock.state().t >= 1f
    }

    /** 按舞台类名判面：息屏根布局 = AOD，其余 = LOCK。 */
    private fun stateOfStage(stage: View): SceneState =
        AodStageAnchors.surfaceOfStage(stage.javaClass.name)

    /**
     * 壁纸效果叠加：构建门只看有没有选效果，显示门按跨三态可见度给强度。
     *
     * 构建与当前态无关（息屏态选中也预处理），构建按需单飞，就绪后只重绘本层。
     * 输入取世界层同一张底图（四路策略），纹理压在用户看到的那张图上。
     */
    private fun applyEffect(layer: AodTransitionLayer, visibility: Float, zoom: Float) {
        // 边内与其它面一律走本层效果：共享帧只在静止锁屏叠加，避免边内双份效果。
        layer.bindSharedWallpaper(false)
        val slot = effectiveEffects()
        val id = slot.id
        val special = slot.specialId
        if (!EffectOverlayPolicy.needsBuild(id, special) || worldSpec()?.superScene != null) {
            layer.bindEffect(null, 0f)
            AodSubjectOverlay.clear()
            return
        }
        val src = backdropSource()
        val onBackdropReady = { layer.postInvalidate() }
        AodWorldLayer.ensureWallpaper(onBackdropReady)
        AodWorldLayer.ensureStylePhoto(src.stylePhotoUri, onBackdropReady)
        AodWorldLayer.ensureSceneSky(onBackdropReady)
        // 光栅 A/B 是特殊效果自己的素材：有 A 就用它当底，B 交给渲染器做倾斜混合。
        val rasterMedia = if (special == EffectCatalog.LOCK_SP_LENTICULAR) {
            RasterMediaStore.read(api)
        } else {
            null
        }
        val mediaA = rasterMedia?.let { RasterMediaStore.bitmap(it.img1, layer.width, layer.height) }
        val mediaB = rasterMedia?.let { RasterMediaStore.bitmap(it.img2, layer.width, layer.height) }
        // 全景息屏底图由本层自绘锁屏壁纸，效果纹理必须取同一张，不能走样式照片/场景天空的优先链。
        val fullAod = aodGlassWallpaper() && staticState(layer) == SceneState.AOD
        val surface = staticState(layer)
        val wall = mediaA ?: if (fullAod) {
            AodWorldLayer.wallpaperOrNull()
        } else if (surface == SceneState.AOD && styleId() == AodStyleCatalog.ID_WALLPAPER) {
            // 跟随壁纸样式：效果纹理与 AOD 底图取同一张（见 AodWorldLayer.aodBaseOrNull）。
            AodWorldLayer.aodBaseOrNull(src.useSystemWallpaper)
        } else {
            AodWorldLayer.backdropOrNull(src.useSystemWallpaper)
        }
        // 有自定义 A 图时它直接当特殊效果底，普通壁纸效果不参与（与稳定态/预览同一口径）。
        val drawId = if (mediaA != null) null else id
        logEffectInput(id, special, src.useSystemWallpaper, wall)
        // 两个槽位各用各的强度：壁纸效果用 wp 强度，特殊效果用 sp 强度。
        // 液态效果按面（息屏/锁屏）各自可能被「液态效果减弱」开关打折。
        val settings = settingsCached()
        val refractionGear = settings?.liquidRefraction
            ?: com.coloros16.liquidglass.engine.effect.LiquidEffectMath.DEFAULT_REFRACTION_GEAR
        val spIntensity = com.coloros16.liquidglass.engine.effect.GlassWeakPolicy.intensity(
            staticState(layer),
            special,
            slot.spIntensity,
            settings?.aodGlassWeak == true,
            settings?.lockGlassWeak == true,
        )
        layer.bindEffect(
            drawId, visibility, special, spIntensity, wall, zoom,
            rasterB = mediaB, wallIntensity = slot.intensity, wallBlur = slot.wallBlur,
            specialArea = settings?.specialArea ?: com.coloros16.liquidglass.engine.effect.EffectSettings.AREA_AUTO,
            aod = fullAod,
            refractionGear = refractionGear,
        )
        if (layer.width <= 0 || layer.height <= 0) return
        // 看不见的层不占构建槽：另一面按不同缩放反复重建会把在画的那档挤出缓存。
        if (EffectOverlayPolicy.drawable(visibility)) {
            AodEffectOverlay.request(
                drawId, special, slot.intensity, wall, layer.width, layer.height, mediaB,
                specialIntensity = spIntensity, wallBlur = slot.wallBlur,
                specialArea = settings?.specialArea ?: com.coloros16.liquidglass.engine.effect.EffectSettings.AREA_AUTO,
                aod = fullAod,
                patternZoom = EffectOverlayPolicy.patternZoom(zoom),
                refractionGear = refractionGear,
            ) {
                layer.postInvalidate()
            }
        }
        if (special == EffectCatalog.LOCK_SP_BOKEH || special == EffectCatalog.LOCK_SP_LIQUID ||
            special == EffectCatalog.LOCK_SP_DEPTH_3D
        ) {
            AiunitMattingSource.ensureInstalled(stageContext() ?: Lg.processContext())
        }
        if (special == EffectCatalog.LOCK_SP_BOKEH || special == EffectCatalog.LOCK_SP_DEPTH_3D) {
            AodSubjectOverlay.request(wall, layer.width, layer.height) {
                layer.postInvalidate()
            }
        } else {
            AodSubjectOverlay.clear()
        }
    }

    /**
     * 效果层输入裁决：按结论判重，换底图或底图缺失各打一条。
     *
     * 无底图时构建侧直接拒（三类需底图的效果回 null），没有这条则「效果没生效」定不了位。
     */
    private fun logEffectInput(
        id: String?,
        special: String?,
        useSystemWallpaper: Boolean,
        wall: android.graphics.Bitmap?,
    ) {
        val key = "$id|$special|$useSystemWallpaper|${System.identityHashCode(wall)}"
        if (key == lastEffectInputKey) return
        lastEffectInputKey = key
        if (wall == null) {
            Lg.i(
                TAG,
                "stage-effect-input id=$id sp=$special none " +
                    AodWorldLayer.backdropMissReason(useSystemWallpaper),
            )
            return
        }
        Lg.i(
            TAG,
            "stage-effect-input id=$id sp=$special src=${wall.width}x${wall.height} " +
                "sys=$useSystemWallpaper from=${AodWorldLayer.sourceTagOf(wall)}",
        )
    }

    private data class BackdropEntry(
        val useSystemWallpaper: Boolean,
        val stylePhotoUri: String,
        val framePhotoUri: String,
        val framePair: Boolean,
        val cropX: Float,
        val cropY: Float,
        val cropSize: Float,
        val cropAngle: Float,
        val readAtMs: Long,
    )

    @Volatile private var backdropCache: BackdropEntry? = null

    private val DEFAULT_BACKDROP = BackdropEntry(
        Prefs.DEFAULT_ALIVE_AOD_WALLPAPER, "", "", true, 0.5f, 0.5f, 1f, 0f, 0L,
    )

    /**
     * 底图源与取景配置 TTL 惰性读取：接管开关 / 用户照片 URI / 相框照片与取景四滑杆。
     *
     * 读失败保持上一份；解码由 URI 变化事件驱动，本函数只读键不排任务。
     */
    private fun backdropSource(): BackdropEntry {
        val now = SystemClock.uptimeMillis()
        val cached = backdropCache
        if (cached != null && KeyedTtlCache.fresh(cached.readAtMs, now, EFFECT_TTL_MS)) return cached
        val a = api ?: return cached ?: DEFAULT_BACKDROP
        val next = try {
            val prefs = Prefs.read(a)
            val s = EffectConfigStore.read(a)
            BackdropEntry(
                prefs.getBoolean(Prefs.KEY_ALIVE_AOD_WALLPAPER, Prefs.DEFAULT_ALIVE_AOD_WALLPAPER),
                s.aodPhoto, s.aodFramePhoto, s.aodFramePair,
                s.param(EffectParams.AOD_FRAME_X) / 100f,
                s.param(EffectParams.AOD_FRAME_Y) / 100f,
                s.param(EffectParams.AOD_FRAME_SIZE) / 100f,
                s.param(EffectParams.AOD_FRAME_ANGLE),
                now,
            )
        } catch (t: Throwable) {
            logThrottled("stage-backdrop-read", "底图源配置读失败 ${t.javaClass.simpleName}")
            cached?.copy(readAtMs = now) ?: DEFAULT_BACKDROP.copy(readAtMs = now)
        }
        if (cached == null ||
            cached.useSystemWallpaper != next.useSystemWallpaper ||
            cached.stylePhotoUri != next.stylePhotoUri ||
            cached.framePhotoUri != next.framePhotoUri ||
            cached.framePair != next.framePair
        ) {
            Lg.i(
                TAG,
                "stage-backdrop sys=${next.useSystemWallpaper} photo=${next.stylePhotoUri.isNotEmpty()} " +
                    "frame=${next.framePhotoUri.isNotEmpty()} pair=${next.framePair}",
            )
        }
        backdropCache = next
        return next
    }

    private class WorldEntry(val spec: AodSceneSpec?, val styleId: String, val readAtMs: Long)

    @Volatile private var worldCache: WorldEntry? = null

    /** 样式世界契约 TTL 惰性取；非 SCENE 样式返回 null（本层只画遮罩与压暗）。 */
    private fun worldSpec(): AodSceneSpec? {
        val now = SystemClock.uptimeMillis()
        val id = styleId()
        val cached = worldCache
        if (cached != null && cached.styleId == id &&
            KeyedTtlCache.fresh(cached.readAtMs, now, EFFECT_TTL_MS)
        ) return cached.spec
        val spec = runCatching { AodSceneCatalog.forStyle(id) }.getOrNull()
        worldCache = WorldEntry(spec, id, now)
        if (spec?.superScene != null) return spec
        if (spec != null) {
            AodWorldLayer.ensureWallpaper { anyLayer()?.postInvalidate() }
            val src = backdropSource()
            AodWorldLayer.ensureStylePhoto(src.stylePhotoUri) { anyLayer()?.postInvalidate() }
            if (spec.photo != null) {
                AodWorldLayer.ensureFramePhoto(src.framePhotoUri) { anyLayer()?.postInvalidate() }
            }
            AodWorldLayer.ensureSceneSky { anyLayer()?.postInvalidate() }
        } else if (id == AodStyleCatalog.ID_FULLSCREEN) {
            // 全景息屏无场景契约，但要锁屏壁纸作整屏底：按同一 TTL 惰性取源。
            AodWorldLayer.ensureWallpaper { anyLayer()?.postInvalidate() }
        }
        return spec
    }

    /**
     * 世界层输入：按样式取契约，自转角与混色只在息屏静止态且允许动态时给。
     *
     * 无契约时显式 bindWorld(null) 清掉上一次的世界，避免换样式后残留。
     */
    private fun applyWorld(
        layer: AodTransitionLayer,
        state: SceneState,
        edge: TransitionEdge?,
        t: Float,
        aodAlpha: Float,
    ) {
        val spec = worldSpec()
        if (spec == null && styleId() == AodStyleCatalog.ID_FULLSCREEN) {
            // 全景息屏：无场景契约，用锁屏壁纸 × 压暗作整屏底，玻璃由效果层叠在压暗之后。
            val boundEdge = if (state == SceneState.AOD && edge != null &&
                edge.to == SceneState.AOD && t >= 1f
            ) {
                null
            } else {
                edge
            }
            val src = backdropSource()
            layer.bindWorld(
                null, state, boundEdge, t, aodAlpha, 0f, false, 0f,
                wallpaperScale = sceneLayers.wallpaperScale,
                accent = AodStyleCatalog.find(styleId()).accent,
                useSystemWallpaper = src.useSystemWallpaper,
                fullWallpaper = true,
            )
            return
        }
        if (spec == null) {
            // 边内缺世界层契约会整帧空画：必须能分辨「没配世界层」还是「换面后取不到」
            logThrottled("stage-world-nospec", "edge=$edge state=$state surface=${layer.surface}")
            val id = styleId()
            layer.bindWorld(
                null, state, edge, t, 0f, 0f, false, 0f,
                accent = AodStyleCatalog.find(id).accent,
                api = api,
                greeting = id == AodStyleCatalog.ID_TEXT,
            )
            return
        }
        val dynamic = displayEntry().allowDynamic
        noteAodWindow(state, edge)
        val moonLandingDue = if (spec.moon) {
            moonLandingGate.due(edge, t)
        } else {
            moonLandingGate.reset()
            false
        }
        if (moonLandingDue) {
            moonLandingLock = readMoonLanding(Prefs.KEY_MOON_LOCK_LANDING, 0, MoonSceneCamera.LOCK_PHRASES.size)
            moonLandingHome = readMoonLanding(Prefs.KEY_MOON_HOME_LANDING, 0, MoonSceneCamera.HOME_PHRASES.size)
            Lg.i(TAG, "stage-moon-landing edge=$edge lock=$moonLandingLock home=$moonLandingHome")
        }
        layer.bindMoonLanding(moonLandingLock, moonLandingHome)
        val boundEdge = if (state == SceneState.AOD && edge != null && edge.to == SceneState.AOD && t >= 1f) {
            null
        } else {
            edge
        }
        val motion = motionNow(dynamic)
        val still = boundEdge == null && state == SceneState.AOD
        val spinOn = AodSpinGate.active(dynamic, spec.lens, state, boundEdge)
        val window = spinWindowSpeed(SystemClock.uptimeMillis())
        logSpinGate("play", spec.lens, state, boundEdge, spinOn, AodSpinGate.speedFactor(boundEdge, t), window)
        val spin = lensSpin(motion, dynamic, spec.lens, state, boundEdge, t, window)
        val mix = motion.colorMix
        val tilt = if (still && spec.photo != null && PhotoStyleMotion.tiltEnabled(spec.photo.id)) {
            motion.photoTiltDeg
        } else {
            0f
        }
        val alpha = when {
            spec.lens -> lensAlpha(boundEdge, t, aodAlpha)
            spec.moon -> aodAlpha
            else -> 1f
        }
        val src = backdropSource()
        layer.bindWorld(
            spec, state, boundEdge, t, alpha, spin, dynamic, mix,
            tiltDeg = tilt,
            wallpaperScale = sceneLayers.wallpaperScale,
            accent = AodStyleCatalog.find(styleId()).accent,
            api = api,
            useSystemWallpaper = src.useSystemWallpaper,
            framePair = src.framePair && styleId() == AodStyleCatalog.ID_LEAVE_LIGHT,
            cropX = src.cropX,
            cropY = src.cropY,
            cropSize = src.cropSize,
            cropAngle = src.cropAngle,
        )
    }

    /**
     * 月球交接落地点：壁纸服务写入框架侧，这里读一次给边内求值。
     *
     * 读失败或缺失回落表首；下标夹紧到表内，避免脏值把渲染器打崩。
     */
    private fun readMoonLanding(key: String, fallback: Int, count: Int): Int {
        val a = api ?: return fallback
        val value = runCatching { Prefs.read(a).getInt(key, fallback) }.getOrDefault(fallback)
        return value.coerceIn(0, count - 1)
    }

    /**
     * 镜片自转角：与预览侧同一符号约定（负方向），按门控推进的累计角。
     *
     * 门控走共用判定；不该转的态只冻结不清零，否则每次落位都会跳角。
     * 不攒帧：增量按两次调用的真实间隔算，与调用节奏无关，也不需帧回调兜底。
     */
    private fun lensSpin(
        motion: AodMotionState,
        allowDynamic: Boolean,
        isLens: Boolean,
        state: SceneState,
        edge: TransitionEdge?,
        t: Float,
        window: Float,
    ): Float {
        val now = SystemClock.uptimeMillis()
        val last = lensSpinAtMs
        lensSpinAtMs = now
        if (!motion.active) return lensSpinDeg
        if (!AodSpinGate.active(allowDynamic, isLens, state, edge)) return lensSpinDeg
        if (last == 0L) return lensSpinDeg
        val advanced = SailLensMotion.spin(
            lensSpinDeg,
            (now - last) / 1000f,
            aodSpinSpeed() * AodSpinGate.speedFactor(edge, t) * window,
        )
        lensSpinDeg = if (advanced <= -360f) -((-advanced) % 360f) else advanced
        return lensSpinDeg
    }

    private var lensSpinDeg = 0f
    private var lensSpinAtMs = 0L

    /** 进入息屏的时刻：起播窗口从这里开始计时，离开息屏清零。 */
    private var aodEnterAtMs = 0L

    /** 按边/态维护起播窗口起点；进入息屏首帧定起点，离开息屏清零。 */
    private fun noteAodWindow(state: SceneState, edge: TransitionEdge?) {
        val now = SystemClock.uptimeMillis()
        if (edge != null) {
            when {
                edge.to == SceneState.AOD ->
                    if (aodEnterAtMs == 0L || !AodMotionWindow.running(now - aodEnterAtMs)) aodEnterAtMs = now
                edge.from == SceneState.AOD -> aodEnterAtMs = 0L
            }
            return
        }
        if (state == SceneState.AOD && aodEnterAtMs == 0L) aodEnterAtMs = now
    }

    /** 起播窗口速度倍率：一直播放恒满速，其余按进入息屏后的时间线性递减。 */
    private fun spinWindowSpeed(nowMs: Long): Float {
        if (settingsCached()?.aodAlwaysPlay == true) return 1f
        val start = aodEnterAtMs
        if (start == 0L) return 1f
        return AodMotionWindow.speed(nowMs - start)
    }

    /** 自转速度倍率：滑杆值除以引擎基准角速度，与预览侧 speed 语义一致。 */
    private fun aodSpinSpeed(): Float {
        val s = settingsCached() ?: return 1f
        val degPerSec = s.param(EffectParams.AOD_ROTATE_SPEED)
        return (degPerSec / SailLensMotion.SPIN_DEG_PER_SEC).coerceIn(0f, 2f)
    }

    /** 镜片息屏层透明度：播放期走镜片自身交叠曲线，静止态用系统分层值。 */
    private fun lensAlpha(edge: TransitionEdge?, t: Float, staticAlpha: Float): Float {
        if (edge == null) return staticAlpha
        SailLensMotion.fade(edge, t, worldFade)
        return worldFade.aodAlpha
    }

    private val worldFade = SailLensMotion.Fade()

    /** 内容闸：只有镜片款在交叠期压内容，其余款式恒 1（与预览侧同一份真值）。 */
    private fun contentGateNow(edge: TransitionEdge?, t: Float): Float {
        val spec = worldSpec() ?: return 1f
        if (!spec.lens) return 1f
        SailLensMotion.fade(edge, t, worldFade)
        return worldFade.contentGate
    }

    /** 内容动效来源诊断：分层真值 vs 求值器兜底，附三层实际写入值与边内进度。 */
    private fun logContentSource(hasLayers: Boolean, edge: TransitionEdge?, t: Float) {
        val line = "src=${if (hasLayers) "layers" else "params"} edge=$edge t=${"%.3f".format(t)} " +
            "aod=${"%.3f".format(contentPoses.aod.alpha)} " +
            "lock=${"%.3f".format(contentPoses.lock.alpha)}/${"%.3f".format(contentPoses.lock.scale)} " +
            "dy=${"%.1f".format(contentPoses.lock.dy)} " +
            "home=${"%.3f".format(contentPoses.home.alpha)}/${"%.3f".format(contentPoses.home.scale)}"
        // 节流窗会把采样压在边首 t≈0，推移量恒 0 看不出是否起步；每条边补一条后半段样本
        if (t < 0.5f) contentSrcLateEdge = null
        if (t >= 0.5f && contentSrcLateEdge != edge) {
            contentSrcLateEdge = edge
            Lg.i(TAG, "stage-content-src-late: $line")
            return
        }
        logThrottled("stage-content-src", line)
    }

    /** 息屏自转角与混色一次求值：只走引擎 AodMotion，与预览侧同一份真值。 */
    private fun motionNow(allowDynamic: Boolean): AodMotionState {
        worldMotion.reset()
        val s = settingsCached() ?: return worldMotion
        AodMotion.evaluate(
            SystemClock.uptimeMillis(), allowDynamic && s.allowAodDynamic,
            s.param(EffectParams.AOD_COLOR_MIX),
            s.param(EffectParams.AOD_ROTATE_SPEED),
            s.param(EffectParams.AOD_PHOTO_TILT),
            worldMotion,
        )
        return worldMotion
    }

    private val worldMotion = AodMotionState()

    /** 生效的壁纸效果 / 特殊效果 / 强度；强度归一化到 0..1 供渲染侧直接用。 */
    private class EffectSlot(
        val id: String?,
        val specialId: String?,
        val intensity: Float,
        val spIntensity: Float = intensity,
        /** 贴图档糊底强度：0 = 普通档，>0 切原版 `.Blur` 参数组。 */
        val wallBlur: Float = 0f,
    )

    /**
     * 动态参数 TTL 惰性读取：自转、混色、倾斜与帧链判据共用一份。
     *
     * 逐帧路径原先各读各的（每帧要解析一次配置串），共用后每 TTL 至多一次；读失败保持上一份。
     */
    private fun settingsCached(): com.coloros16.liquidglass.engine.effect.EffectSettings? {
        val now = SystemClock.uptimeMillis()
        val cached = settingsCache
        if (cached != null && KeyedTtlCache.fresh(settingsReadAt, now, EFFECT_TTL_MS)) return cached
        val a = api ?: return cached
        val next = runCatching { EffectConfigStore.read(a) }.getOrNull() ?: return cached
        settingsCache = next
        settingsReadAt = now
        return next
    }

    @Volatile private var settingsCache: com.coloros16.liquidglass.engine.effect.EffectSettings? = null
    @Volatile private var settingsReadAt = 0L

    /** 效果配置 TTL 惰性读取；解析失败或被门槛拦住一律回 null，读失败保持上一份。 */
    private fun effectiveEffects(): EffectSlot {
        val now = SystemClock.uptimeMillis()
        if (effectReadAt != 0L && now - effectReadAt < EFFECT_TTL_MS) return effectSlot
        effectReadAt = now
        val a = api ?: return effectSlot
        effectSlot = try {
            val settings = EffectConfigStore.read(a)
            val caps = EffectCapabilities(
                hasGyro = gyroAvailable(),
                panoramaAodActive = panoramaAodActiveOf(styleId()),
                photoSceneAvailable = false,
                scene3dActive = scene3dActive(),
            )
            val resolved = EffectResolver.resolve(settings, caps)
            val wp = resolved.lockWallpaper
            val sp = resolved.lockSpecial
            logEffectGate(caps, wp.reason, sp.reason, settings)
            EffectSlot(
                if (wp.applied && !wp.noop) wp.effectiveId else null,
                if (sp.applied && !sp.noop) sp.effectiveId else null,
                (settings.param(EffectParams.LOCK_WP_INTENSITY) / 100f).coerceIn(0f, 1f),
                (settings.param(EffectParams.LOCK_SP_INTENSITY) / 100f).coerceIn(0f, 1f),
                (settings.param(EffectParams.LOCK_WP_BLUR) / 100f).coerceIn(0f, 1f),
            )
        } catch (t: Throwable) {
            logThrottled("stage-effect-read", "效果配置读失败 ${t.javaClass.simpleName}")
            effectSlot
        }
        return effectSlot
    }

    /**
     * 门槛裁决日志：能力真值 + 两槽被拦原因，只在结论变化时打一条。
     *
     * 门槛回退是静默的（回 null 后渲染侧根本不请求），无日志则「补了渲染仍不生效」定不了位。
     */
    private fun logEffectGate(
        caps: EffectCapabilities,
        wpReason: com.coloros16.liquidglass.engine.effect.EffectBlockReason,
        spReason: com.coloros16.liquidglass.engine.effect.EffectBlockReason,
        settings: com.coloros16.liquidglass.engine.effect.EffectSettings,
    ) {
        val key = "$wpReason|$spReason|${caps.hasGyro}|${caps.panoramaAodActive}|${caps.scene3dActive}"
        if (key == lastEffectGateKey) return
        lastEffectGateKey = key
        Lg.i(
            TAG,
            "stage-effect-gate gyro=${caps.hasGyro} panorama=${caps.panoramaAodActive} " +
                "scene3d=${caps.scene3dActive} " +
                "style=${styleId()} wp=${settings.lockWallpaperEffect}/$wpReason " +
                "sp=${settings.lockSpecialEffect}/$spReason",
        )
    }

    /**
     * 陀螺仪能力：进程内探一次即缓存（硬件能力不会在运行期变化）。
     *
     * 取不到 Context 时不写缓存，下次调用再试；无定时器无轮询。
     */
    private fun gyroAvailable(): Boolean {
        gyroCached?.let { return it }
        val ctx = Lg.processContext() ?: run {
            logThrottled("stage-gyro-noctx", "进程 Context 为空，陀螺仪能力待定")
            return false
        }
        val has = try {
            val sensors = ctx.getSystemService(android.hardware.SensorManager::class.java)
            val present = sensors?.getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE) != null
            Lg.i(TAG, "stage-gyro present=$present")
            present
        } catch (t: Throwable) {
            logThrottled("stage-gyro-err", "陀螺仪探测失败 ${t.javaClass.simpleName}: ${t.message}")
            return false
        }
        gyroCached = has
        return has
    }

    // 只为本模块服务承载的静态图片解除动态场景限制。
    internal fun moduleStaticWallpaper(ctx: Context, home: Boolean): Boolean {
        val a = api ?: return false
        return runCatching {
            val route = Prefs.read(a).getString(WallpaperRoute.KEY, "")
            if (route != WallpaperRoute.STATIC) return false
            val wm = android.app.WallpaperManager.getInstance(ctx)
            val target = android.content.ComponentName(BuildConfig.APPLICATION_ID, Lg3DWallpaperService::class.java.name)
            if (home) return wm.wallpaperInfo?.component == target
            val lock = if (Build.VERSION.SDK_INT >= 34) {
                wm.getWallpaperInfo(android.app.WallpaperManager.FLAG_LOCK)?.component
            } else null
            val lockId = wm.getWallpaperId(android.app.WallpaperManager.FLAG_LOCK)
            val homeOwned = lock == null && lockId <= 0 && wm.wallpaperInfo?.component == target
            AodStaticSource.moduleStaticLock(route, lockId, lock?.let { it == target }, homeOwned)
        }.onFailure {
            logThrottled("stage-static-lock-err", "静态壁纸组件判定失败 ${it.javaClass.simpleName}")
        }.getOrDefault(false)
    }

    /**
     * 3D/动态壁纸在场判定：贴图类壁纸效果叠不进连续场景。
     *
     * 动态壁纸切换不频繁，按 [SCENE3D_TTL_MS] 惰性复查；无定时器无轮询。
     */
    private fun scene3dActive(): Boolean {
        val now = SystemClock.uptimeMillis()
        scene3dCached?.let { if (now - scene3dReadAt < SCENE3D_TTL_MS) return it }
        val ctx = Lg.processContext() ?: return scene3dCached ?: false
        val active = try {
            android.app.WallpaperManager.getInstance(ctx).liveOnLock() && !moduleStaticWallpaper(ctx, home = false)
        } catch (t: Throwable) {
            logThrottled("stage-scene3d-err", "动态壁纸判定失败 ${t.javaClass.simpleName}: ${t.message}")
            scene3dCached ?: false
        }
        scene3dCached = active
        scene3dReadAt = now
        return active
    }

    /**
     * 息屏显示配置 TTL 惰性读取：显示模式 / 定时区间 / 节能时长 / 动态总闸。
     *
     * 读失败保持上一份（首次失败回默认 = 全天可见），只降级本判定不连坐其它链。
     */
    private fun displayEntry(): DisplayEntry {
        val now = SystemClock.uptimeMillis()
        val cached = displayCache
        if (cached != null && KeyedTtlCache.fresh(cached.readAtMs, now, EFFECT_TTL_MS)) return cached
        val a = api ?: return cached ?: DEFAULT_DISPLAY
        val next = try {
            val s = EffectConfigStore.read(a)
            DisplayEntry(
                s.displayMode, s.scheduleStartMinute, s.scheduleEndMinute,
                (s.param(EffectParams.AOD_POWER_SAVE_TIMEOUT) * 1000f).toLong(),
                s.allowAodDynamic, now,
            )
        } catch (t: Throwable) {
            logThrottled("stage-display-read", "息屏显示配置读失败 ${t.javaClass.simpleName}")
            cached?.copy(readAtMs = now) ?: DisplayEntry(
                DEFAULT_DISPLAY.mode, DEFAULT_DISPLAY.startMinute, DEFAULT_DISPLAY.endMinute,
                DEFAULT_DISPLAY.timeoutMs, DEFAULT_DISPLAY.allowDynamic, now,
            )
        }
        displayCache = next
        return next
    }

    /**
     * 息屏显示门控：全天 / 定时 / 节能三档决定息屏面是否上岗。
     *
     * 只管息屏面，锁屏面与转场边不受影响（锁屏有自己的开关）。
     * 节能档的空闲时长按「上次交互到现在」算，交互由屏幕广播与解锁事件推。
     */
    private fun displayAllowsAod(): Boolean {
        if (AodNotificationPulseHook.isPulsing()) {
            noteDisplay(true, "pulse")
            return true
        }
        val e = displayEntry()
        if (e.mode == AodDisplayMode.ALWAYS) {
            noteDisplay(true, "always")
            return true
        }
        val now = SystemClock.uptimeMillis()
        val idle = if (lastInteractAt == 0L) 0L else now - lastInteractAt
        val decision = AodDisplayGate.decide(
            e.mode, e.startMinute, e.endMinute, minuteOfDay(), idle, e.timeoutMs, e.allowDynamic,
        )
        noteDisplay(decision.visible, decision.reason)
        return decision.visible
    }

    /** 息屏门控当前判定：false = 定时窗外 / 节能超时，息屏面不该显示。 */
    fun displayVisibleNow(): Boolean = displayVisible

    // 面板进入低功耗前将绘制层移到息屏根所在的层级。
    fun adoptDozeStage() {
        if (postToMainIfNeeded { adoptDozeStage() }) return
        if (!refreshGate() || !screenShow || bouncerVisible || screenAwake() || !displayAllowsAod()) return
        val root = shadeRootOrNull() as? ViewGroup ?: return
        val stage = resolveStage(root) as? ViewGroup ?: return
        if (stateOfStage(stage) != SceneState.AOD || !stage.isAttachedToWindow || !stage.isShown) return
        val layer = findLayer(stage)
        if (layer != null && layer.surface == SceneState.AOD && mountSatisfied(layer, mountPointOf(stage))) return
        Lg.i(TAG, "stage-doze-mount from=${layer?.surface} root=${stage.javaClass.simpleName}")
        onAttach(root)
    }

    private fun noteDisplay(visible: Boolean, reason: String) {
        if (visible == displayVisible && reason == displayReason) return
        displayVisible = visible
        displayReason = reason
        Lg.i(TAG, "stage-display visible=$visible reason=$reason")
    }

    /** 当前本地时刻的当日分钟数；取不到时钟回 0。 */
    private fun minuteOfDay(): Int {
        val cal = runCatching { java.util.Calendar.getInstance() }.getOrNull() ?: return 0
        return cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
    }

    /** 交互事件：节能档据此重算空闲时长（屏幕亮起 / 解锁都算交互）。 */
    fun noteInteraction() {
        lastInteractAt = SystemClock.uptimeMillis()
        val layer = anyLayer() ?: return
        if (staticState(layer) != SceneState.AOD) return
        if (!displayAllowsAod()) return
        armDisplayWake(layer)
        layer.postInvalidate()
    }

    /** 点亮窗口结束：门控重判一次，判否立刻撤效果，判是则重排下次翻转。 */
    fun notePulseEnded() {
        val layer = anyLayer() ?: return
        if (staticState(layer) != SceneState.AOD) return
        if (!displayAllowsAod()) {
            releaseForDisplay(layer)
        } else {
            armDisplayWake(layer)
            layer.postInvalidate()
        }
    }

    private val displayWakes = WeakHashMap<AodTransitionLayer, Runnable>()

    /**
     * 显示门控的一次性唤醒：算出下次翻转时刻排一个延迟任务，到点再算下一个。
     *
     * 全天档不排任何任务；已超时且无自然翻转点也不排（靠交互事件），无固定间隔轮询。
     */
    private fun armDisplayWake(layer: AodTransitionLayer) {
        if (displayWakes.containsKey(layer)) return
        if (!layer.isAttachedToWindow) return
        val e = displayEntry()
        val now = SystemClock.uptimeMillis()
        val idle = if (lastInteractAt == 0L) 0L else now - lastInteractAt
        val delay = AodDisplayGate.nextFlipDelayMs(
            e.mode, e.startMinute, e.endMinute, minuteOfDay(), idle, e.timeoutMs,
        )
        if (delay <= 0L) {
            logThrottled("stage-display-nowake", "无自然翻转点 mode=${e.mode} reason=$displayReason")
            return
        }
        val run = Runnable {
            displayWakes.remove(layer)
            if (!layer.isAttachedToWindow) return@Runnable
            if (staticState(layer) != SceneState.AOD) return@Runnable
            if (!displayAllowsAod()) {
                releaseForDisplay(layer)
            } else {
                layer.postInvalidate()
                armDisplayWake(layer)
            }
        }
        val handler = layer.handler
        val posted = handler != null && runCatching { handler.postDelayed(run, delay) }.getOrDefault(false)
        if (!posted) {
            logThrottled("stage-display-nopost", "显示唤醒未排上 handler=${handler != null}")
            return
        }
        displayWakes[layer] = run
        logThrottled("stage-display-wake", "显示门控下次翻转 delay=${delay}ms mode=${e.mode}")
    }

    private fun disarmDisplayWake(layer: AodTransitionLayer) {
        val run = displayWakes.remove(layer) ?: return
        runCatching { layer.handler?.removeCallbacks(run) }
        logThrottled("stage-display-disarm", "显示门控唤醒已撤")
    }

    /** 显示门控判否：撤本层全部效果并交回系统原样。 */
    private fun releaseForDisplay(layer: AodTransitionLayer) {
        logThrottled("stage-display-off", "息屏显示门控判否，撤效果 reason=$displayReason")
        layer.bind(null, null, playing = false)
        layer.bindEffect(null, 0f)
        layer.bindWorld(null, SceneState.AOD, null, 0f, 0f, 0f, false, 0f)
        releaseContentLayers(layer)
        clockTails.remove(layer)
        cancelV2ClockTail(layer)
        disarmDrift(layer)
        disarmDisplayWake(layer)
        stopChoreographer(layer)
        dropPrewarmedOverlay()
    }

    /** 息屏面是否真的在屏：层挂在息屏根内部时随根一起不可见，无需额外判定。 */
    private fun aodRootVisible(layer: AodTransitionLayer): Boolean {
        val stage = layerStage[layer] ?: return true
        if (layer.parent === stage) return true
        return stage.isShown
    }

    /** 任取一个在位的自绘层（边沿事件触发时舞台可能尚未与宿主关联）。 */
    fun anyLayer(): AodTransitionLayer? =
        mounted.values.firstOrNull { it.isAttachedToWindow }

    /** 在位且真会被画出来的层：宿主 GONE 时 isShown=false，层画了也看不见。 */
    fun liveLayer(): AodTransitionLayer? =
        mounted.values.firstOrNull { it.isAttachedToWindow && it.isShown }

    /**
     * 按边挑层：含息屏的边优先息屏面，锁屏↔桌面优先非息屏面。
     *
     * 两面都在时由边的两端决定，避免层账本顺序随机把边播在看不见的那一层。
     */
    fun layerForEdge(edge: TransitionEdge?): AodTransitionLayer? {
        if (edge == TransitionEdge.LOCK_TO_HOME) unlockHandoff?.let { return it.target }
        val live = mounted.values.filter { it.isAttachedToWindow && it.isShown }
        if (live.isEmpty()) return anyLayer()
        val wantAod = edge != null && (edge.from == SceneState.AOD || edge.to == SceneState.AOD)
        return if (wantAod) {
            live.firstOrNull { it.surface == SceneState.AOD } ?: live.first()
        } else {
            live.firstOrNull { it.surface != SceneState.AOD } ?: live.first()
        }
    }

    /**
     * 系统只给状态不给进度的边（锁屏↔桌面）：起内部时间轴。
     *
     * 时长取引擎真值；已在播放或系统泵在喂时不重复起播。
     */
    fun playEdge(layer: AodTransitionLayer, edge: TransitionEdge) {
        if (!refreshGate()) {
            logThrottled("stage-play-gate", "门控关闭，不起播 edge=$edge")
            return
        }
        if (!AodSurfaceGate.edge(gateEnabled, edge, screenShow, lockShow)) {
            logThrottled("stage-play-surface", "该边两端均未开，不起播 edge=$edge")
            return
        }
        if ((edge.from == SceneState.AOD || edge.to == SceneState.AOD) && !displayAllowsAod()) {
            logThrottled("stage-play-display", "息屏显示门控判否，不起播 edge=$edge reason=$displayReason")
            return
        }
        val bridge = AodHandoffHook.bridgeOrNull() ?: run {
            logThrottled("stage-play-nobridge", "求值桥未就绪 edge=$edge")
            return
        }
        val duration = edgeDurationMs(edge)
        playEdge = edge
        playEdgeMs = duration
        if (bridge.ensurePlaying(edge, duration)) {
            Lg.i(
                TAG,
                "stage-play edge=$edge duration=$duration delay=${bridge.lastStartDelayMs} " +
                    "style=${styleId()} att=${layer.isAttachedToWindow} " +
                    "par=${layer.parent?.javaClass?.simpleName ?: "null"} " +
                    "saw=${bridge.clock.pumpSawMovement()} src=${bridge.clock.state().source} " +
                    "from=${bridge.clock.state().t} base-delay=${TransitionStartDelay.forEdge(edge)}",
            )
            startChoreographer(layer)
        } else {
            logThrottled(
                "stage-play-skip",
                "未起播 edge=$edge saw=${bridge.clock.pumpSawMovement()} " +
                    "src=${bridge.clock.state().source} t=${bridge.clock.state().t}",
            )
        }
    }

    /**
     * 系统只发状态不给帧的边：由内部时间轴补播，时长取样式/系统真值。
     *
     * 走与边沿 hook 同一条起播入口，门控与去重都由它统一判。
     */
    fun playSystemEdge(edge: TransitionEdge) {
        if (postToMainIfNeeded { playSystemEdge(edge) }) return
        prepareLockStage(edge)
        markEdgeStart(edge)
        noteAodEntryAnchor(edge)
        val layer = layerForEdge(edge) ?: run {
            logThrottled("stage-selftime-nolayer", "自绘层未挂，内部时间轴不接管 edge=$edge")
            return
        }
        playEdge(layer, edge)
    }

    /**
     * 系统转场建边事件：按边武装/撤帧回调，让系统逐帧进度能被消费。
     *
     * 只在边变化时调一次（事件驱动，非轮询）；边两端门控由帧泵自己判。
     */
    fun noteSystemEdge(edge: TransitionEdge?) {
        if (postToMainIfNeeded { noteSystemEdge(edge) }) return
        releaseOverlayForEdge(edge)
        if (edge == null) {
            lazyMountEdge = null
            clearEdgeStart()
            noteAodEntryAnchor(null)
        } else {
            prepareLockStage(edge)
            markEdgeStart(edge)
            noteAodEntryAnchor(edge)
            if (LazyMountPolicy.needsLockStage(edge)) {
                logThrottled("stage-roots-${edge.name}", "边 $edge 窗口根 ${wmRootClasses()}")
            }
        }
        val layer = layerForEdge(edge) ?: run {
            logThrottled(
                "stage-sysedge-nolayer",
                "自绘层未挂，系统边不武装 edge=$edge wm=${wmRootClasses()}",
            )
            return
        }
        if (edge == null) {
            stopChoreographer(layer)
            return
        }
        if (!refreshGate()) {
            logThrottled("stage-sysedge-gate", "门控关闭，系统边不武装 edge=$edge")
            return
        }
        startChoreographer(layer)
        logThrottled("stage-sysedge", "系统边武装帧回调 edge=$edge")
    }

    /**
     * 息屏时钟可见度系数：只有息屏面吃它，锁屏/桌面面恒 1。
     *
     * 真机息屏与锁屏各有一颗钟，两端取端值（息屏面隐藏即整条边都不出现），
     * 不做权重淡出 —— 否则离开息屏时这颗钟会随进度反向淡回来，与另一面的钟叠影。
     */
    private fun clockVisibility(surface: EditSurface, aodWeight: Float): Float =
        if (surface != EditSurface.AOD) 1f else AodClockVisibility.factor(aodClockHidden(), aodWeight)

    /** 是否隐藏息屏时钟：TTL 惰性读，读失败沿上一份。 */
    private fun aodClockHidden(): Boolean {
        val now = SystemClock.uptimeMillis()
        val cached = clockHiddenCache
        if (cached != null && KeyedTtlCache.fresh(cached.readAtMs, now, EFFECT_TTL_MS)) return cached.value
        val a = api ?: return cached?.value ?: Prefs.DEFAULT_AOD_CLOCK_HIDDEN
        val next = try {
            Prefs.read(a).getBoolean(Prefs.KEY_AOD_CLOCK_HIDDEN, Prefs.DEFAULT_AOD_CLOCK_HIDDEN)
        } catch (t: Throwable) {
            logThrottled("stage-clockhidden-read", "隐藏时钟键读失败 ${t.javaClass.simpleName}")
            cached?.value ?: Prefs.DEFAULT_AOD_CLOCK_HIDDEN
        }
        clockHiddenCache = BoolEntry(next, now)
        if (clockHiddenLogged != next) {
            clockHiddenLogged = next
            Lg.i(TAG, "stage-clock-hidden: hidden=$next")
        }
        return next
    }

    /**
     * 当前息屏样式 id：TTL 惰性读，读失败保持上一份。
     *
     * 样式开关关闭时回默认样式（与预览侧同一口径：未启用样式即按默认样式的时长走）。
     */
    fun refreshStyle() {
        AodWorldLayer.noteSourcesChanged()
        scene3dCached = null
        scene3dReadAt = 0L
        styleCache = null
        layoutCache.clear()
        clockOffsetCacheAod = null
        clockOffsetCacheLock = null
        clockHiddenCache = null
        settingsCache = null
        glassReadAt = 0L
        gateReadAt = 0L
        displayCache = null
        backdropCache = null
        anchorKeys.clear()
        styleId()
        requestContentUpdate("style")
    }

    internal fun wallpaperChanged() {
        backdropCache = null
        scene3dCached = null
        scene3dReadAt = 0L
        requestContentUpdate("wallpaper")
    }

    // 使静止态在下一次预绘制重算，播放中的边继续使用原进度。
    private fun requestContentUpdate(reason: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { requestContentUpdate(reason) }
            return
        }
        worldCache = null
        effectReadAt = 0L
        settledLayers.clear()
        val layers = mounted.values.toList()
        for (layer in layers) if (layer.isAttachedToWindow) {
            lastPumpNanos.remove(layer)
            layer.invalidate()
        }
        logThrottled("stage-content-$reason", "stage-content reason=$reason layers=${layers.size}")
    }

    @Volatile internal var greetingText = com.coloros16.liquidglass.engine.AodGreeting.DEFAULT
        private set

    private fun styleId(): String {
        val now = SystemClock.uptimeMillis()
        val cached = styleCache
        if (cached != null && KeyedTtlCache.fresh(cached.readAtMs, now, EFFECT_TTL_MS)) return cached.styleId
        val a = api ?: return cached?.styleId ?: Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
        var partial = cached?.partial ?: false
        val next = try {
            val prefs = Prefs.read(a)
            val on = prefs.getBoolean(Prefs.KEY_ALIVE_AOD_STYLE, false)
            greetingText = prefs.getString(Prefs.KEY_ALIVE_AOD_GREETING, "").orEmpty()
                .ifBlank { com.coloros16.liquidglass.engine.AodGreeting.DEFAULT }
            val sketch = prefs.getString(Prefs.KEY_ALIVE_AOD_SKETCH, "").orEmpty()
            if (com.coloros16.liquidglass.engine.AodSketch.applied != sketch) {
                com.coloros16.liquidglass.engine.AodSketch.applied = sketch
            }
            val id = prefs.getString(Prefs.KEY_ALIVE_AOD_STYLE_ID, Prefs.DEFAULT_ALIVE_AOD_STYLE_ID)
            partial = on && !id.isNullOrEmpty() && AodStyleCatalog.find(id).form == AodForm.PARTIAL
            if (on && !id.isNullOrEmpty()) id else Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
        } catch (t: Throwable) {
            logThrottled("stage-style-read", "样式键读失败 ${t.javaClass.simpleName}")
            cached?.styleId ?: Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
        }
        styleCache = StyleEntry(next, now, partial)
        return next
    }

    /**
     * 元素偏移 TTL：静态配置，重绘时惰性读，不参与任何定时器。
     *
     * 两面各一格：边内插值每帧同时要 AOD 与 LOCK 两端，单格会被交替读击穿成每帧跨进程读。
     */
    private var clockOffsetCacheAod: Triple<String, Long, ElementOffset>? = null
    private var clockOffsetCacheLock: Triple<String, Long, ElementOffset>? = null

    /**
     * 边内偏移：两端偏移按钟曲线过渡，端点与静止帧逐值相等（与预览同源）。
     *
     * 只按当前面读会在宿主面切换那一帧从 AOD 偏移跳到 LOCK 偏移，
     * 两面偏移不同时表现为时钟横跳。
     */
    private fun clockElementOffsetAt(edge: TransitionEdge, t: Float, surface: EditSurface): ElementOffset =
        ElementOffsetTimeline.along(edge, t, clockStateOf(surface, edge)) { state ->
            when (state) {
                SceneState.AOD -> clockElementOffset(EditSurface.AOD)
                SceneState.LOCK -> clockElementOffset(EditSurface.LOCK)
                SceneState.HOME -> ElementOffset.ZERO
            }
        }

    /**
     * 当前面时钟的元素偏移（局部编辑器写入）。
     *
     * 息屏面按当前样式键、锁屏面按锁屏样式键，两态互不串；
     * 偏移叠加在场景基值上，不替换锚点求值。
     */
    private fun clockElementOffset(surface: EditSurface): ElementOffset {
        val a = api ?: return ElementOffset.ZERO
        val now = SystemClock.uptimeMillis()
        // 三态共享同一存活样式：锁屏面与息屏面用同一 styleId，仅 surface 前缀区分键。
        val styleId = styleId()
        val key = (if (surface == EditSurface.AOD) "aod" else "lock") + "|" + styleId
        val cached = if (surface == EditSurface.AOD) clockOffsetCacheAod else clockOffsetCacheLock
        if (cached != null && cached.first == key && now - cached.second < CLOCK_OFFSET_TTL_MS) {
            return cached.third
        }
        val off = try {
            ElementOffsetStore.read(Prefs.read(a), surface, styleId, ElementLayout.CLOCK)
        } catch (t: Throwable) {
            logThrottled("stage-clock-offset-read", "时钟偏移读失败 ${t.javaClass.simpleName}")
            ElementOffset.ZERO
        }
        val slot = Triple(key, now, off)
        if (surface == EditSurface.AOD) clockOffsetCacheAod = slot else clockOffsetCacheLock = slot
        return off
    }

    /** 当前样式是否以系统壁纸作整屏底（全景/跟随壁纸；人像的底是照片，不算）。 */
    private fun fullWallpaperStyle(): Boolean =
        AodStyleCatalog.find(styleId()).wallpaperBackdrop

    /**
     * 息屏面是否按 AOD 档露出壁纸效果：只认魅族玻璃族。
     *
     * 原版只在玻璃通道给出 AOD 档真值；液态/光栅/闪卡在息屏是否画、画多亮都没有依据，
     * 先按 0 收口，避免未证实的帧盖掉调暗底图。
     */
    private fun aodGlassWallpaper(): Boolean {
        if (!fullWallpaperStyle()) return false
        val id = effectiveEffects().id
        return EffectCatalog.find(id)?.family == EffectFamily.MEIZU
    }

    /**
     * 该边总时长：按当前样式取真值（启航最长轨 / 照片类各轨最大值 / 其余系统内容层时长）。
     *
     * 与预览侧走同一个 [AodSceneCatalog.durationOf]，避免两侧各算一套导致真机比预览快。
     */
    /**
     * 本次边的归一化时长：自播按样式时长，系统边按系统表。
     *
     * 锁屏↔桌面的离场侧已改按墙钟 elapsed 求值（[applyLockExitElapsed]），不吃这份分母；
     * 这里只服务其余 t 口径通道。
     */
    private fun stageEdgeMs(edge: TransitionEdge): Long {
        if (edge == playEdge && playEdgeMs > 0L) return playEdgeMs
        return SystemSceneMotion.durationOf(edge)
    }

    private fun edgeDurationMs(edge: TransitionEdge): Long {
        val home = AodHandoffHook.homeTransitionMs(edge)
        if (home > 0L) {
            logThrottled("stage-duration-home", "桌面过渡选项接管时长 edge=$edge ms=$home")
            return home
        }
        val id = styleId()
        val ms = runCatching { AodSceneCatalog.durationOf(id, edge) }.getOrDefault(0L)
        if (edge == TransitionEdge.LOCK_TO_HOME && id == AodStyleCatalog.ID_SAIL) {
            return SystemSceneMotion.SYSTEM_UNLOCK_MS
        }
        if (ms > 0L) return ms
        logThrottled("stage-duration-fallback", "样式时长取不到，回系统时长 style=$id edge=$edge")
        return SystemSceneMotion.durationOf(edge)
    }

    /**
     * V2 幕布时钟入口：姿态写进快照，再由快照绑定自绘钟。
     *
     * 幕布在独立窗口里，树中没有系统时钟；面按边是否涉息屏选，保证镜片淡入与防烧屏漂移口径一致。
     */
    fun applyV2Clock(
        layer: AodTransitionLayer,
        edge: TransitionEdge,
        t: Float,
        systemScale: Float,
        snapshot: StageRenderSnapshot,
    ) {
        val surface =
            if (edge.from == SceneState.AOD || edge.to == SceneState.AOD) EditSurface.AOD else EditSurface.LOCK
        val pose = evaluateClockAnchor(layer, edge, t, systemScale, surfaceOverride = surface, driveSystemClock = false)
        if (pose == null) {
            snapshot.clock.reset()
            return
        }
        StageSnapshotEvaluator.fillClock(snapshot, pose)
        syncSelfClockFromSnapshot(layer, surface, clockStateOf(surface, edge), snapshot.clock, edge, t)
    }

    /**
     * V2 幕布世界层入口：与旧链同一份求值（样式契约、动态开关、自转角、混色、底图来源）。
     *
     * 求值结果写进 [snapshot]，渲染从快照读，幕布侧不得再写死这些参数。
     */
    fun applyV2World(layer: AodTransitionLayer, edge: TransitionEdge, t: Float, snapshot: StageRenderSnapshot) {
        val spec = worldSpec()
        val fullWallpaper = spec == null && snapshot.styleId == AodStyleCatalog.ID_FULLSCREEN
        val dynamic = displayEntry().allowDynamic
        val boundEdge = if (edge.to == SceneState.AOD && t >= 1f) null else edge
        val lens = spec?.lens == true
        val motion = motionNow(dynamic)
        val spinOn = AodSpinGate.active(dynamic, lens, edge.to, boundEdge)
        val window = spinWindowSpeed(SystemClock.uptimeMillis())
        logSpinGate("v2", lens, edge.to, boundEdge, spinOn, AodSpinGate.speedFactor(boundEdge, t), window)
        val spin = lensSpin(motion, dynamic, lens, edge.to, boundEdge, t, window)
        StageSnapshotEvaluator.fillWorldState(snapshot, dynamic, spin, motion.colorMix)
        // 照片倾斜与旧链同口径：只在落位后的息屏静止面吃陀螺仪姿态
        val still = boundEdge == null && snapshot.state == SceneState.AOD
        val tilt = if (still && spec?.photo != null && PhotoStyleMotion.tiltEnabled(spec.photo.id)) {
            motion.photoTiltDeg
        } else {
            0f
        }
        if (spec?.moon == true) {
            if (v2MoonLandingGate.due(edge, t)) {
                moonLandingLock = readMoonLanding(Prefs.KEY_MOON_LOCK_LANDING, 0, MoonSceneCamera.LOCK_PHRASES.size)
                moonLandingHome = readMoonLanding(Prefs.KEY_MOON_HOME_LANDING, 0, MoonSceneCamera.HOME_PHRASES.size)
                Lg.i(TAG, "stage-moon-landing v2 edge=$edge lock=$moonLandingLock home=$moonLandingHome")
            }
        } else {
            v2MoonLandingGate.reset()
        }
        val src = backdropSource()
        StageSnapshotEvaluator.fillWorldPhoto(
            snapshot,
            tiltDeg = tilt,
            framePair = src.framePair && snapshot.styleId == AodStyleCatalog.ID_LEAVE_LIGHT,
            cropX = src.cropX,
            cropY = src.cropY,
            cropSize = src.cropSize,
            cropAngle = src.cropAngle,
            moonLandingLock = moonLandingLock,
            moonLandingHome = moonLandingHome,
        )
        logThrottled(
            "stage-v2-photo-${edge.name}",
            "tilt=${"%.2f".format(snapshot.tiltDeg)} pair=${snapshot.framePair} " +
                "crop=${"%.2f".format(snapshot.cropX)},${"%.2f".format(snapshot.cropY)}," +
                "${"%.2f".format(snapshot.cropSize)}@${"%.1f".format(snapshot.cropAngle)} " +
                "moon=${snapshot.moonLandingLock}/${snapshot.moonLandingHome} style=${snapshot.styleId}",
        )
        val alpha = when {
            lens -> lensAlpha(boundEdge, t, snapshot.aodAlpha)
            spec?.moon == true -> snapshot.aodAlpha
            else -> 1f
        }
        layer.bindMoonLanding(snapshot.moonLandingLock, snapshot.moonLandingHome)
        layer.bindWorld(
            spec,
            snapshot.state,
            boundEdge,
            snapshot.t,
            alpha,
            snapshot.spinDeg,
            snapshot.allowDynamic,
            snapshot.colorMix,
            tiltDeg = snapshot.tiltDeg,
            wallpaperScale = snapshot.wallpaperScale,
            accent = AodStyleCatalog.find(snapshot.styleId).accent,
            api = api,
            useSystemWallpaper = src.useSystemWallpaper,
            framePair = snapshot.framePair,
            cropX = snapshot.cropX,
            cropY = snapshot.cropY,
            cropSize = snapshot.cropSize,
            cropAngle = snapshot.cropAngle,
            greeting = snapshot.styleId == AodStyleCatalog.ID_TEXT,
            fullWallpaper = fullWallpaper,
        )
    }

    /**
     * V2 幕布效果入口：与旧链同口径按边插值可见度，幕布期壁纸效果随边淡入淡出。
     *
     * 幕布是独立窗口，静态层被盖住；不在这里绑效果，效果只能在收幕帧整块跳变。
     */
    fun applyV2Effect(layer: AodTransitionLayer, edge: TransitionEdge, t: Float, zoom: Float) {
        val vis = EffectOverlayPolicy.visibilityAt(
            edge.to, edge, t,
            aodWallpaper = aodGlassWallpaper(),
        )
        val slot = effectiveEffects()
        logThrottled(
            "stage-v2-effect-${edge.name}-${(vis * 2f).toInt()}",
            "V2 幕布效果 edge=$edge t=${"%.3f".format(t)} vis=${"%.2f".format(vis)} " +
                "id=${slot.id} sp=${slot.specialId} build=${EffectOverlayPolicy.needsBuild(slot.id, slot.specialId)}",
        )
        applyEffect(layer, vis, zoom)
    }

    /**
     * 时钟姿态求值：转场期用状态机两端锚点插值，再乘系统进场缩放。
     *
     * [systemScale] 只对息屏面生效；锁屏面没有息屏进场动画，乘上去会凭空缩小。
     * [surfaceOverride] 供幕布指定绘制面；[driveSystemClock] 为 false 时只算姿态，不碰任何时钟视图。
     */
    private fun evaluateClockAnchor(
        layer: AodTransitionLayer,
        edge: TransitionEdge,
        t: Float,
        systemScale: Float,
        surfaceOverride: EditSurface? = null,
        driveSystemClock: Boolean = true,
    ): ClockAnchor? {
        val driftWeight = AodClockEntry.weightOf(edge, t, SceneState.AOD)
        lastDriftWeight = driftWeight
        val stage = layer.parent as? ViewGroup
        if (stage == null && driveSystemClock) {
            logThrottled("stage-restage", "父容器非 ViewGroup，本帧不驱动时钟 edge=$edge")
            return null
        }
        val machine = DesktopClockAnchorBridge.machine
        syncClockAnchors(machine)
        DesktopClockAnchorBridge.publishHandoff(edge, t, staticState(layer))
        machine.onTransition(edge, t, SystemSceneMotion.clockCurve(edge))
        // 桌面端两路承接钟（大时钟小部件 / 状态栏时钟）都没有时才原地淡出；
        // 只要有一路取到就按锚点飞过去（优先级见 ClockAnchorMapper.pickHomeAnchor）。
        val fadeInPlace = ClockHandoffPolicy.fadeInPlace(
            nativeTranslates = DesktopClockAnchorBridge.moduleTranslates(),
            homeAnchorPresent = DesktopClockAnchorBridge.homeAnchorPresent(),
            edge = edge,
        )
        val pose = if (fadeInPlace) {
            // 原地淡出复用同一个实例：逐帧不分配
            inPlacePose.set(machine.anchorOf(ClockHandoffPolicy.inPlaceAnchor(edge)))
            inPlacePose
        } else {
            machine.pose
        }
        val fromAnchor = machine.anchorOf(edge.from)
        val toAnchor = machine.anchorOf(edge.to)
        val anchorLine = "edge=$edge t=${"%.3f".format(t)} inPlace=$fadeInPlace " +
            "from=${edge.from}(${"%.3f".format(fromAnchor.centerX)},${"%.3f".format(fromAnchor.centerY)},a${"%.2f".format(fromAnchor.alpha)}) " +
            "to=${edge.to}(${"%.3f".format(toAnchor.centerX)},${"%.3f".format(toAnchor.centerY)},a${"%.2f".format(toAnchor.alpha)}) " +
            "pose=(${"%.3f".format(pose.centerX)},${"%.3f".format(pose.centerY)},a${"%.2f".format(pose.alpha)}) " +
            "curve=${clockCurveName(edge)}"
        // 边内按 120ms 采；落位那一帧不受节流，端点才不会被吞
        if (t < 1f) {
            // 边还在跑 ⇒ 上次落位账本作废，否则同一条边第二次播放的末帧会被吞
            clockDoneEdge = null
            logFast("stage-clock-anchors", anchorLine)
        } else if (clockDoneEdge != edge) {
            clockDoneEdge = edge
            Lg.i(TAG, "stage-clock-anchors: $anchorLine")
        }
        val hostSurface = surfaceOverride ?: surfaceOf(layer)
        val host = clockHostOf(hostSurface)
        val entry = AodClockEntry.entryFor(
            SELF_DRAW_CLOCK || hostSurface == EditSurface.AOD, systemScale, driftWeight,
        )
        val handoffAlpha = handoffAlphaOf(edge, t)
        val surface = if (!driveSystemClock && driftWeight > 0f) EditSurface.AOD else hostSurface
        val clockOffset = clockElementOffsetAt(edge, t, surface)
        val base = ClockAnchor(
            pose.centerX + clockOffset.dx, pose.centerY + clockOffset.dy,
            pose.scale * entry, pose.alpha * handoffAlpha, pose.rotationDeg,
            pose.stretchX, pose.stretchY, pose.tiltX, pose.tiltY, pose.perspective,
        )
        val state = clockStateOf(hostSurface, edge)
        if (state != host) {
            logThrottled(
                "stage-clock-target",
                "时钟目标态随边走 host=$host state=$state edge=$edge",
            )
        }
        // 幕布单钟按息屏占比过渡，双面宿主各自控制整颗钟
        val aodWeight = if (driveSystemClock) 1f else driftWeight
        val faded = withLensClockFade(
            withHandPaintFade(withDrift(base, driftWeight), state, edge), surface, edge, t,
            aodWeight,
        )
        val visible = clockVisibility(surface, aodWeight)
        return faded.copy(alpha = faded.alpha * visible)
    }

    /**
     * 旧链时钟入口：先求姿态，再绑自绘钟与系统时钟视图。
     */
    private fun applyClockAnchor(
        layer: AodTransitionLayer,
        edge: TransitionEdge,
        t: Float,
        systemScale: Float,
        surfaceOverride: EditSurface? = null,
        driveSystemClock: Boolean = true,
    ): ClockAnchor? {
        val applied = evaluateClockAnchor(layer, edge, t, systemScale, surfaceOverride, driveSystemClock && !SELF_DRAW_CLOCK)
            ?: return null
        val surface = surfaceOverride ?: surfaceOf(layer)
        val state = clockStateOf(surface, edge)
        val driftWeight = lastDriftWeight
        val host = clockHostOf(surface)
        // 自绘钟先绑：独立窗口舞台上没有系统时钟视图，晚绑会把这一整条边的钟丢掉
        val systemAnchor = syncSelfClock(
            layer, surface, state, applied, edge, t, driveSystemViews = driveSystemClock,
        )
        if (!driveSystemClock) return applied
        val stageView = layer.parent as? ViewGroup ?: return applied
        val clock = clockViewOf(stageView, surface) ?: run {
            logThrottled(
                "stage-noclock",
                "未找到时钟视图 surface=$surface edge=$edge ${clockMissDiag(stageView, surface)}",
            )
            return applied
        }
        ClockAnchorApply.apply(
            clock, state, systemAnchor, "stage", driftWeight,
            rest = clockBases[host] ?: DesktopClockAnchorBridge.machine.anchorOf(host),
            originAlpha = hiddenLockClocks[clock],
        )
        noteAodClockApplied(clock, state)
        // 边内按 120ms 采：偏移过渡要靠逐帧 cx/cy 判定，2s 节流会吞掉整条边
        logFast(
            "stage-clock-curve",
            "edge=$edge t=${"%.3f".format(t)} curve=${clockCurveName(edge)} " +
                "cx=${"%.3f".format(applied.centerX)} cy=${"%.3f".format(applied.centerY)} " +
                "scale=${"%.3f".format(applied.scale)} a=${"%.3f".format(applied.alpha)}",
        )
        return applied
    }

    /**
     * 时钟交给本层自绘：绑定这一帧的姿态与字型，并让系统时钟让位。
     *
     * 息屏面与锁屏面都接管：预览里三态只有一颗钟，真机也只留一颗——
     * 自绘钟在场时系统锁屏钟压零，交回时按记账还原。
     */
    private fun syncSelfClock(
        layer: AodTransitionLayer,
        surface: EditSurface,
        state: SceneState,
        pose: ClockAnchor,
        edge: TransitionEdge? = null,
        t: Float = 0f,
        driveSystemViews: Boolean = true,
    ): ClockAnchor {
        if (!SELF_DRAW_CLOCK) {
            layer.bindSelfClock(null)
            if (driveSystemViews) {
                syncSystemAodContent(layer, active = false)
                syncLockClockHidden(layer, active = false)
            }
            return pose
        }
        val clock = selfClockOf(pose, state, edge, t)
        settingsCached()?.let {
            layer.bindInfoSwitches(it.aodInfoBattery, it.aodInfoNotificationIcon, it.aodSceneInfo)
        }
        layer.bindSelfClock(clock)
        bindEdgeAnchors(layer, surface, edge)
        // 锁屏静止帧：布局 hook 已让通知区跟随自绘钟时不再推钟；未跟随才用安全线兜底。
        val safeTop = if (
            state == SceneState.LOCK && edge == null && driveSystemViews &&
            !ClockLayoutBridge.isLayoutFollowing()
        ) {
            lockNotifSafeTop(layer)
        } else {
            0f
        }
        layer.bindNotifSafeTop(safeTop)
        if (driveSystemViews) {
            // 进入息屏的边也算「息屏现场」：系统会新建一颗带不透明黑底的息屏根（`aod_off_layout`），
            // 它后加入窗口根就压在我方层之上；只在落位后才让位，边内就是一段纯黑（实测约 0.55s）。
            val enteringAod = edge != null && edge.to == SceneState.AOD
            syncSystemAodContent(
                layer,
                active = clock != null && (surface == EditSurface.AOD || enteringAod),
            )
            val allowHide = !TransitionSignalBus.gateOpen() || surface == EditSurface.AOD
            syncLockClockHidden(layer, active = clock != null, allowHide = allowHide)
        }
        layer.observeAodLayout(driveSystemViews && edge == null && state == SceneState.AOD && surface == EditSurface.AOD)
        // 像素由本层画：系统时钟 alpha 归零防重影
        return if (clock != null) pose.copy(alpha = 0f) else pose
    }

    /**
     * 幕布自绘钟：姿态只从快照读，不再接受外部锚点对象。
     *
     * 幕布树里没有系统时钟视图，安全线也不参与系统排布，这里只绑自绘钟与信息开关。
     */
    private fun syncSelfClockFromSnapshot(
        layer: AodTransitionLayer,
        surface: EditSurface,
        state: SceneState,
        pose: StageRenderSnapshot.ClockPose,
        edge: TransitionEdge? = null,
        t: Float = 0f,
    ) {
        if (!SELF_DRAW_CLOCK) {
            layer.bindSelfClock(null)
            return
        }
        val clock = selfClockOf(pose, state, edge, t)
        settingsCached()?.let {
            layer.bindInfoSwitches(it.aodInfoBattery, it.aodInfoNotificationIcon, it.aodSceneInfo)
        }
        layer.bindSelfClock(clock)
        bindEdgeAnchors(layer, surface, edge)
        layer.bindNotifSafeTop(0f)
    }

    /**
     * 边内几何锚点：锁屏面固定按锁屏终态发布，人像款边起点按息屏终态绘制。
     *
     * 唤醒首个布局回调发生在边内首帧之后，若按当时的息屏姿态发布会把通知区推到底部。
     */
    private fun bindEdgeAnchors(
        layer: AodTransitionLayer,
        surface: EditSurface,
        edge: TransitionEdge? = null,
    ) {
        val machine = DesktopClockAnchorBridge.machine
        if ((surface == EditSurface.LOCK || edge?.to == SceneState.LOCK) && machine.hasAnchor(SceneState.LOCK)) {
            val lock = machine.anchorOf(SceneState.LOCK)
            layer.bindLockLayoutAnchor(lock, clockElementOffset(EditSurface.LOCK).dy, edge != null)
        } else {
            layer.bindLockLayoutAnchor(null, 0f, false)
        }
        // 边内才绑起点：静止帧人像款走官方位，不参与这条通道
        if (edge != null && worldSpec()?.portrait == true && machine.hasAnchor(SceneState.AOD)) {
            val aod = machine.anchorOf(SceneState.AOD)
            val drift = AodDrift.offsetY(SystemClock.uptimeMillis())
            layer.bindAodStartAnchor(aod.centerX, (aod.centerY + drift).coerceIn(0f, 1f), aod.scale)
        } else {
            layer.bindAodStartAnchor(Float.NaN, Float.NaN, Float.NaN)
        }
    }

    /**
     * 锁屏通知区顶部（本层画布坐标）。
     *
     * 系统通知堆叠顶部由 `getStyleClockBottomPositionForNotification()`（时钟底边 + 边距）
     * 决定；这里直接读通知容器在屏幕上的位置，换算到本层坐标作为时钟安全线。
     */
    private fun lockNotifSafeTop(layer: AodTransitionLayer): Float {
        val notif = findLockNotifications(layer) ?: return 0f
        if (notif.height <= 0) return 0f
        val notifLoc = IntArray(2)
        val layerLoc = IntArray(2)
        notif.getLocationOnScreen(notifLoc)
        layer.getLocationOnScreen(layerLoc)
        val stackPadding = runCatching {
            notif.javaClass.getMethod("getTopPadding").invoke(notif) as? Int
        }.getOrNull()?.takeIf { it > 0 } ?: notif.paddingTop
        val top = (notifLoc[1] + stackPadding - layerLoc[1]).toFloat()
        val safe = if (top > 0f) top else 0f
        logThrottled(
            "stage-notif-safe",
            "lock-notif-safe top=${"%.0f".format(safe)} notifY=${notifLoc[1]} " +
                "layerY=${layerLoc[1]} stackPad=$stackPadding pad=${notif.paddingTop}",
        )
        return safe
    }

    /** 自绘时钟一帧输入：姿态取锚点，文字/字型取编辑配置，颜色按所在态取。 */
    private fun selfClockOf(
        pose: ClockAnchor,
        state: SceneState,
        edge: TransitionEdge? = null,
        t: Float = 0f,
    ): SelfDrawnClock? = selfClockOf(
        pose.centerX, pose.centerY, pose.scale, pose.alpha, pose.rotationDeg,
        pose.stretchX, pose.stretchY, pose.tiltX, pose.tiltY, pose.perspective, state, edge, t,
    )

    /** 自绘时钟一帧输入：姿态取快照，幕布渲染只认快照字段。 */
    private fun selfClockOf(
        pose: StageRenderSnapshot.ClockPose,
        state: SceneState,
        edge: TransitionEdge? = null,
        t: Float = 0f,
    ): SelfDrawnClock? = selfClockOf(
        pose.centerX, pose.centerY, pose.scale, pose.alpha, pose.rotationDeg,
        pose.stretchX, pose.stretchY, pose.tiltX, pose.tiltY, pose.perspective, state, edge, t,
    )

    /** 姿态核心：两条入口只差数据来源，构造逻辑唯一。 */
    private fun selfClockOf(
        centerX: Float,
        centerY: Float,
        scale: Float,
        alpha: Float,
        rotationDeg: Float,
        stretchX: Float,
        stretchY: Float,
        tiltX: Float,
        tiltY: Float,
        perspective: Float,
        state: SceneState,
        edge: TransitionEdge?,
        t: Float,
    ): SelfDrawnClock? {
        val clockState = when {
            edge == null -> state
            edge.from == SceneState.HOME -> edge.to
            edge.to == SceneState.HOME -> edge.from
            t < .5f -> edge.from
            else -> edge.to
        }
        val style = layoutFor(if (clockState == SceneState.LOCK) EditSurface.LOCK else EditSurface.AOD).clock
        val blend = AodClockEntry.faceBlend(edge, t)
        val otherStyle = if (blend > 0f) layoutFor(
            if (clockState == SceneState.LOCK) EditSurface.AOD else EditSurface.LOCK,
        ).clock else null
        val ctx = clockDrawContext()
        // 手绘款按官方版式：息屏（含进出边）时钟取 ClockPGX 的 330 字重（TimeView textWidget）
        val handPaintFace = (worldSpec()?.handPaintStyle ?: 0) > 0 &&
            (state == SceneState.AOD || edge?.from == SceneState.AOD || edge?.to == SceneState.AOD)
        // 玻璃字按开关开：三态自绘时钟共用同一份底图取样，不再只限息屏面
        val glassOn = aodGlassEnabled()
        val glassBackdrop = if (glassOn) {
            AodWorldLayer.backdropOrNull(backdropSource().useSystemWallpaper)
        } else {
            null
        }
        // 字型只随配置变、不随时间变：上下文瞬时不可用（进程/资源重建期）时沿用上一帧那份，
        // 否则整颗钟会消失一帧（熄屏/锁屏都会闪一下）。真的从没取到过才交回系统钟。
        val timeTypeface = if (ctx != null) {
            (if (handPaintFace) ClockTypefaces.handPaint(ctx) else ClockTypefaces.timeOf(ctx, style)).also {
                lastTimeTypeface = it
                lastTimeTypefaceHandPaint = handPaintFace
            }
        } else {
            lastTimeTypeface?.takeIf { lastTimeTypefaceHandPaint == handPaintFace }
        }
        if (timeTypeface == null) {
            logThrottled("stage-selfclock-nocontext", "自绘时钟取不到上下文且无可用字型，本帧交回系统时钟")
            return null
        }
        return SelfDrawnClock(
            centerX = centerX,
            centerY = centerY,
            scale = scale,
            alpha = alpha,
            rotationDeg = rotationDeg,
            stretchX = stretchX,
            stretchY = stretchY,
            tiltX = tiltX,
            tiltY = tiltY,
            perspective = perspective,
            color = selfClockColor(style, state, edge, t),
            letterSpacing = style.letterSpacing + ((otherStyle?.letterSpacing ?: style.letterSpacing) - style.letterSpacing) * blend,
            info = style.info,
            timeTypeface = timeTypeface,
            dateTypeface = ClockTypefaces.date(),
            otherFace = if (!handPaintFace && ctx != null && otherStyle != null &&
                (otherStyle.weight != style.weight || otherStyle.fontFamily != style.fontFamily)
            ) ClockTypefaces.timeOf(ctx, otherStyle) else null,
            otherWeight = blend,
            glassBackdrop = glassBackdrop,
            glassTint = glassOn && style.glassTint,
            handPaint = if (handPaintFace) {
                ClockGlyphPainter.HandPaintRows(
                    dateSizeRatio = HandPaintLayout.DATE_FONT_RATIO,
                    dateCenterOffset = HandPaintLayout.DATE_CENTER_DELTA,
                    infoCenterOffset = HandPaintLayout.INFO_CENTER_DELTA,
                    colorStart = HandPaintLayout.GRADIENT_START,
                    colorEnd = HandPaintLayout.GRADIENT_END,
                )
            } else {
                null
            },
        )
    }

    /** 上一帧解析成功的时钟字型与它是否手绘档：上下文瞬时不可用时原样沿用。 */
    private var lastTimeTypeface: Typeface? = null
    private var lastTimeTypefaceHandPaint = false

    /** 息屏玻璃开关 TTL 惰性读取；读失败保持上一份，不排定时器。 */
    private fun aodGlassEnabled(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (glassReadAt != 0L && now - glassReadAt < EFFECT_TTL_MS) return glassEnabled
        glassReadAt = now
        val a = api ?: return glassEnabled
        glassEnabled = runCatching {
            Prefs.read(a).getBoolean(Prefs.KEY_ALIVE_AOD_GLASS, Prefs.DEFAULT_ALIVE_AOD_GLASS)
        }.getOrDefault(glassEnabled)
        return glassEnabled
    }

    @Volatile private var glassEnabled = false
    @Volatile private var glassReadAt = 0L

    /**
     * 自绘时钟文字色：配置里换过色就用配置色，否则按所在态取默认色。
     *
     * 边内按时钟位移曲线在两态之间插值，跨态交接不会一次跳色。
     */
    private fun selfClockColor(
        style: ClockStyle,
        state: SceneState,
        edge: TransitionEdge?,
        t: Float,
    ): Int {
        if (style.colorArgb != ClockStyle.WHITE) return style.colorArgb
        val from = clockColorOf(if (edge != null) edge.from else state)
        if (edge == null) return from
        val to = clockColorOf(edge.to)
        if (from == to) return from
        return SceneSkyMath.lerpColor(from, to, SystemSceneMotion.clockCurve(edge).map(t.coerceIn(0f, 1f)))
    }

    private fun clockColorOf(state: SceneState): Int = when (state) {
        SceneState.AOD -> ClockLayout.AOD_CLOCK_COLOR
        SceneState.LOCK -> ClockLayout.LOCK_CLOCK_COLOR
        SceneState.HOME -> ClockLayout.HOME_CLOCK_COLOR
    }

    /** 包一层 assets 源：字型文件在模块包里，不在宿主 APK。 */
    private fun clockDrawContext(): Context? {
        val ctx = Lg.processContext() ?: return null
        val a = api ?: return ctx
        return runCatching { HookAssetSource.wrap(ctx, a) }.getOrDefault(ctx)
    }

    /**
     * 交接期系统那颗钟的可见度：一边飞向 HOME 锚点一边淡出，桌面小部件同相淡入。
     *
     * 只有 HOME 锚点两路全空时才原地淡出（见 [evaluateClockAnchor]），
     * 有状态栏时钟也照飞——那是用户点名的第二优先终点。
     */
    private fun handoffAlphaOf(edge: TransitionEdge, t: Float): Float {
        if (!SELF_DRAW_CLOCK && !DesktopClockAnchorBridge.moduleTranslates()) return 1f
        if (!ClockHandoffPolicy.handsOff(edge)) return 1f
        return ClockHandoffPolicy.alphaOf(
            ClockHandoffPolicy.Side.SYSTEM_CLOCK, ClockHandoffPolicy.progress(edge, t),
        )
    }

    /** 时钟宿主面：决定写哪个视图与哪本记账。 */
    private fun clockHostOf(surface: EditSurface): SceneState =
        if (surface == EditSurface.AOD) SceneState.AOD else SceneState.LOCK

    /** 时钟目标态：宿主面参与本次转场则按宿主，否则按边的终点（第三态由另一面的视图承载）。 */
    private fun clockStateOf(surface: EditSurface, edge: TransitionEdge): SceneState {
        val host = clockHostOf(surface)
        return if (edge.from == host || edge.to == host) host else edge.to
    }

    /** 时钟位移曲线名：解锁两条边跟随壁纸缩放，其余跟随蒙版。 */
    private fun clockCurveName(edge: TransitionEdge): String =
        if (SystemSceneMotion.clockCurve(edge) === SystemSceneMotion.WALLPAPER) "wallpaper" else "mask"

    private data class AnchorKey(
        val x: Float,
        val y: Float,
        val scale: Float,
        val stretchX: Float,
        val stretchY: Float,
        val baseX: Float,
        val baseY: Float,
        val baseScale: Float,
    )

    private val anchorKeys = HashMap<SceneState, AnchorKey>()

    /** 各态样式基线锚点：编辑增量与缩放都以它为静止参照。 */
    private val clockBases = HashMap<SceneState, ClockAnchor>()

    /** 无样式锚点的标记值（不参与数值比较，只判两侧是否都有锚点）。 */
    private const val NO_BASE = -1f

    /** 锚点键比对：样式基线任一侧缺失时只看有无，避免 NaN 让相等判断恒假。 */
    private fun sameKey(a: AnchorKey?, b: AnchorKey): Boolean {
        if (a == null) return false
        if (a.x != b.x || a.y != b.y || a.scale != b.scale) return false
        if (a.stretchX != b.stretchX || a.stretchY != b.stretchY) return false
        val aHas = a.baseX != NO_BASE
        val bHas = b.baseX != NO_BASE
        if (aHas != bHas) return false
        if (!aHas) return true
        return a.baseX == b.baseX && a.baseY == b.baseY && a.baseScale == b.baseScale
    }

    /**
     * 把编辑配置灌成状态机两端锚点，让转场期位置与大小真插值。
     *
     * 锚点存静止终值（含用户缩放），故转场链不再叠编辑覆盖，避免位置被覆盖、缩放被乘两次。
     * 值未变则不写，避免每帧触发状态机跟随补间。
     */
    private fun syncClockAnchors(machine: ClockStateMachine) {
        val spec = worldSpec()
        for (state in CLOCK_ANCHOR_STATES) {
            val surface = if (state == SceneState.AOD) EditSurface.AOD else EditSurface.LOCK
            val layout = layoutFor(surface)
            val base = spec?.clockAnchors?.get(state)
            clockBases[state] = base ?: ClockAnchorCompose.baseOf(surface)
            val key = AnchorKey(
                layout.clockX, layout.clockY, layout.clockScale,
                layout.clockStretchX, layout.clockStretchY,
                base?.centerX ?: NO_BASE, base?.centerY ?: NO_BASE,
                base?.scale ?: NO_BASE,
            )
            if (sameKey(anchorKeys[state], key)) continue
            anchorKeys[state] = key
            val anchor = ClockAnchorCompose.compose(base, layout)
            machine.setAnchor(state, anchor, SystemClock.uptimeMillis(), follow = false)
            val baseText = if (base != null) {
                "(${"%.3f".format(base.centerX)},${"%.3f".format(base.centerY)})"
            } else {
                "-"
            }
            logThrottled(
                "stage-anchor-sync",
                "state=$state x=${"%.3f".format(anchor.centerX)} y=${"%.3f".format(anchor.centerY)} " +
                    "scale=${"%.3f".format(anchor.scale)} " +
                    "sx=${"%.3f".format(anchor.stretchX)} sy=${"%.3f".format(anchor.stretchY)} " +
                    "style=${if (base != null) styleId() else "-"} " +
                    "base=$baseText",
            )
        }
        syncHomeAnchor(machine)
    }

    /**
     * 桌面端锚点：真机矩形优先（桌面大时钟 > 状态栏时钟），两路皆无才用预览兜底终点。
     *
     * 桌面锚点由桌面桥按事件写入，故这里逐帧只读一次、值未变不写；
     * 桌面态没有编辑面，不叠编辑配置也不叠样式基线。
     */
    private fun syncHomeAnchor(machine: ClockStateMachine) {
        val real = DesktopClockAnchorBridge.anchorOrNull()
        val anchor = real ?: ClockAnchorMapper.HOME_FALLBACK
        val key = HomeKey(anchor.centerX, anchor.centerY, anchor.scale, anchor.alpha)
        val prev = homeAnchorKey
        if (prev != null &&
            prev.x == key.x && prev.y == key.y && prev.scale == key.scale && prev.alpha == key.alpha
        ) return
        homeAnchorKey = key
        machine.setAnchor(SceneState.HOME, anchor, SystemClock.uptimeMillis(), follow = false)
        logThrottled(
            "stage-anchor-home",
            "x=${"%.3f".format(anchor.centerX)} y=${"%.3f".format(anchor.centerY)} " +
                "scale=${"%.3f".format(anchor.scale)} a=${"%.3f".format(anchor.alpha)} " +
                "src=${if (real != null) "device" else "fallback"}",
        )
    }

    /** [elapsedAtEdgeMs]：边结束时时钟已走的毫秒（系统泵按实测墙钟，V2 按时间轴时长）。 */
    private class ClockTail(val edge: TransitionEdge, val startMs: Long, val elapsedAtEdgeMs: Long)

    private val clockTails = WeakHashMap<AodTransitionLayer, ClockTail>()

    /** 每层同一条边只补一次尾；不记账时落位后每帧重起补尾，OnPreDraw 会被拖成自激满帧。 */
    private val clockTailDone = WeakHashMap<AodTransitionLayer, TransitionEdge>()

    /** V2 收幕后接续的时钟补尾：幕布撤掉后静态钟继续从边末系数长到 1。 */
    private val v2ClockTails = WeakHashMap<AodTransitionLayer, ClockTail>()

    private var v2TailChoreographer: Choreographer? = null

    private var v2TailPosted = false

    private val v2TailFrameCallback = Choreographer.FrameCallback { stepV2ClockTails() }

    /** V2 收幕后的静态落位面：旧链持握面会把绘制面钉在上一态，收幕必须按边终点交回。 */
    private var v2SettledState: SceneState? = null

    /**
     * 边结束时登记补尾起点；只有终点为息屏且时钟还没走满 1000ms 才需要补。
     *
     * [elapsedAtEdgeMs] 是边起点到边末的实测墙钟（<0 = 未知，退回样式/系统标称时长）：
     * 系统泵实测边长与标称能差近一倍，只有实测值能让时钟总时长仍为 ROM 的 1000ms。
     */
    private fun noteClockTail(layer: AodTransitionLayer, edge: TransitionEdge, elapsedAtEdgeMs: Long) {
        if (!AodClockEntry.entering(edge)) {
            clockTails.remove(layer)
            return
        }
        val elapsed = if (elapsedAtEdgeMs > 0L) elapsedAtEdgeMs else stageEdgeMs(edge)
        if (AodClockEntry.tailMs(elapsed) <= 0L) {
            clockTails.remove(layer)
            return
        }
        if (clockTailDone[layer] == edge) return
        if (clockTails.containsKey(layer)) return
        clockTails[layer] = ClockTail(edge, SystemClock.uptimeMillis(), elapsed)
        logThrottled(
            "stage-clock-tail",
            "时钟补尾起 edge=$edge atEdge=${elapsed}ms tail=${AodClockEntry.tailMs(elapsed)}ms",
        )
    }

    /** 补尾是否仍需续帧；已走完则清账并落一次终态。 */
    private fun clockTailPending(layer: AodTransitionLayer): Boolean {
        val tail = clockTails[layer] ?: return false
        val atEdge = tail.elapsedAtEdgeMs
        val elapsed = SystemClock.uptimeMillis() - tail.startMs
        if (AodClockEntry.tailDone(elapsed, atEdge)) {
            clockTails.remove(layer)
            clockTailDone[layer] = tail.edge
            applyStatic(layer)
            logThrottled("stage-clock-tail-done", "时钟补尾走完 atEdge=${atEdge}ms elapsed=${elapsed}ms")
            return false
        }
        val scale = AodClockEntry.scaleAt(AodClockEntry.tailProgress(elapsed, atEdge))
        applyClockTailScale(layer, scale)
        return true
    }

    /** 补尾期只改缩放：锚点已含用户缩放，此处只乘系统进场因子；补尾只属息屏面。 */
    private fun applyClockTailScale(layer: AodTransitionLayer, scale: Float) {
        val stage = layer.parent as? ViewGroup ?: run {
            logThrottled("stage-restage-tail", "父容器非 ViewGroup，本帧不补尾缩放")
            return
        }
        val surface = surfaceOf(layer)
        if (surface != EditSurface.AOD) return
        val machine = DesktopClockAnchorBridge.machine
        syncClockAnchors(machine)
        val anchor = machine.anchorOf(SceneState.AOD)
        val visible = clockVisibility(surface, 1f)
        val offset = clockElementOffset(surface)
        val scaled = anchor.copy(
            centerX = anchor.centerX + offset.dx, centerY = anchor.centerY + offset.dy,
            scale = anchor.scale * scale, alpha = anchor.alpha * visible,
        )
        val posed = withHandPaintFade(withDrift(scaled), SceneState.AOD, null)
        val applied = syncSelfClock(layer, surface, SceneState.AOD, posed)
        val clock = findAodClock(stage) ?: run {
            logThrottled("stage-tail-noclock", "补尾缩放未找到息屏时钟")
            return
        }
        ClockAnchorApply.apply(
            clock, SceneState.AOD, applied, "clock-tail",
            rest = clockBases[SceneState.AOD] ?: anchor,
        )
        noteAodClockApplied(clock, SceneState.AOD)
    }

    /** V2 收幕后的补尾起点：接幕布边末系数，避免静态钟从 1.0 突然出现。 */
    private fun startV2ClockTail(layer: AodTransitionLayer, edge: TransitionEdge, edgeMs: Long) {
        if (staticState(layer) != SceneState.AOD) return
        val tailMs = AodClockEntry.tailMs(edgeMs)
        if (tailMs <= 0L) return
        v2ClockTails[layer] = ClockTail(edge, SystemClock.uptimeMillis(), edgeMs)
        applyClockTailScale(layer, AodClockEntry.scaleAt(AodClockEntry.tailProgress(0L, edgeMs)))
        armV2ClockTailFrames()
        logThrottled("stage-v2-clock-tail", "时钟补尾起 edge=$edge tail=${tailMs}ms")
    }

    /** 补尾只在动画期挂帧回调，走完即撤；不参与停留期。 */
    private fun armV2ClockTailFrames() {
        if (v2TailPosted) return
        val choreo = v2TailChoreographer ?: runCatching { Choreographer.getInstance() }.getOrNull() ?: run {
            logThrottled("stage-v2-clock-tail-nochoreo", "无 Choreographer，补尾停在起手帧")
            return
        }
        v2TailChoreographer = choreo
        v2TailPosted = true
        choreo.postFrameCallback(v2TailFrameCallback)
    }

    private fun stepV2ClockTails() {
        v2TailPosted = false
        if (v2ClockTails.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        var pending = false
        for (layer in v2ClockTails.keys.toList()) {
            val tail = v2ClockTails[layer] ?: continue
            if (!layer.isAttachedToWindow || staticState(layer) != SceneState.AOD) {
                v2ClockTails.remove(layer)
                continue
            }
            val elapsed = now - tail.startMs
            if (AodClockEntry.tailDone(elapsed, tail.elapsedAtEdgeMs)) {
                v2ClockTails.remove(layer)
                applyStatic(layer)
                logThrottled(
                    "stage-v2-clock-tail-done",
                    "时钟补尾走完 edge=${tail.edge} elapsed=${elapsed}ms",
                )
                continue
            }
            applyClockTailScale(
                layer,
                AodClockEntry.scaleAt(AodClockEntry.tailProgress(elapsed, tail.elapsedAtEdgeMs)),
            )
            pending = true
        }
        if (pending) armV2ClockTailFrames()
    }

    private fun cancelV2ClockTail(layer: AodTransitionLayer) {
        v2ClockTails.remove(layer)
    }

    private fun cancelAllV2ClockTails() {
        v2ClockTails.clear()
    }

    /** 息屏防烧屏：纵向叠漂移；转场期不叠（避免与转场位移打架）。 */
    /**
     * 手绘款时钟延迟淡入：笔画重放到官方延迟后才出时钟，其余款式恒原值。
     *
     * 只改 alpha 不动位置与缩放，故不影响落位对账。
     */
    private fun withHandPaintFade(
        anchor: ClockAnchor,
        state: SceneState,
        edge: TransitionEdge?,
    ): ClockAnchor {
        val spec = worldSpec() ?: return anchor
        if (spec.handPaintStyle <= 0) return anchor
        val fade = AodWorldLayer.handPaintClockFade(state, edge)
        if (fade >= 1f) return anchor
        return anchor.copy(alpha = anchor.alpha * fade)
    }

    /**
     * 镜片款息屏时钟淡入淡出：与息屏层同一条交叠曲线，只改 alpha。
     *
     * 只作用息屏面的时钟；锁屏面时钟由内容层通道负责，不叠这一层。
     */
    private fun withLensClockFade(
        anchor: ClockAnchor,
        surface: EditSurface,
        edge: TransitionEdge?,
        t: Float,
        aodWeight: Float,
    ): ClockAnchor {
        if (surface != EditSurface.AOD || edge == null) return anchor
        val spec = worldSpec() ?: return anchor
        if (!spec.lens) return anchor
        SailLensMotion.fade(edge, t, worldFade)
        val a = AodClockVisibility.lensFactor(worldFade.aodClockAlpha, aodWeight)
        if (a >= 1f) return anchor
        return anchor.copy(alpha = anchor.alpha * a)
    }

    /** 息屏防烧屏：纵向叠漂移，按息屏端占比在转场期连续介入/退出。 */
    private fun withDrift(anchor: ClockAnchor, weight: Float = 1f): ClockAnchor {
        val w = weight.coerceIn(0f, 1f)
        if (w <= 0f) return anchor
        val dy = AodDrift.offsetY(SystemClock.uptimeMillis()) * w
        if (kotlin.math.abs(dy) < 0.00001f) return anchor
        if (w < 1f) {
            logThrottled("stage-drift", "w=${"%.3f".format(w)} dy=${"%.5f".format(dy)}")
        } else {
            logThrottled(
                "stage-drift-dy",
                "静止态漂移 dy=${"%.5f".format(dy)} cy=${"%.4f".format(anchor.centerY)}",
            )
        }
        return anchor.copy(centerY = (anchor.centerY + dy).coerceIn(0f, 1f))
    }

    /** 大丸落位：只在锁屏面生效，息屏面没有底部按钮。 */
    private fun applyPills(layer: AodTransitionLayer) {
        val mount = LockOnlyLayerPolicy.shouldMount(
            LockOnlyLayerPolicy.Kind.PILLS,
            surfaceOf(layer),
            lockGate = surfaceGate(SceneState.LOCK),
            aodGate = surfaceGate(SceneState.AOD),
        )
        if (!mount) {
            logThrottled("stage-pill-gate", "锁屏面开关关闭，大丸不落位")
            if (LockOnlyLayerPolicy.shouldRelease(
                    LockOnlyLayerPolicy.Kind.PILLS,
                    mounted = PillPlacementApply.tracked(),
                    lockGate = surfaceGate(SceneState.LOCK),
                    aodGate = surfaceGate(SceneState.AOD),
                    current = surfaceOf(layer),
                )
            ) PillPlacementApply.restoreAll(layer.rootView)
            return
        }
        PillPlacementApply.apply(layer.rootView, layoutFor(EditSurface.LOCK))
    }

    /**
     * 小组件自绘层：挂进锁屏根容器，按当前面的编辑配置画。
     *
     * 小组件是本模块能力，系统锁屏无对应容器，故自绘不去找系统容器。
     */
    private val pendingWidgetMounts = WeakHashMap<AodTransitionLayer, Boolean>()

    private fun applyWidgets(layer: AodTransitionLayer) {
        val surface = surfaceOf(layer)
        if (surface == EditSurface.AOD) {
            layer.bindLockWidgets(null)
            releaseWidgets()
            val aod = if (surfaceGate(SceneState.AOD)) layoutFor(surface) else null
            val configured = aod?.takeIf { it.widgets().any { item -> item.enabled } }
            layer.bindAodWidgets(configured) { typeId -> widgetName(layer, typeId) }
            return
        }
        layer.releaseAodLayout()
        val mount = LockOnlyLayerPolicy.shouldMount(
            LockOnlyLayerPolicy.Kind.WIDGETS,
            surface,
            lockGate = surfaceGate(SceneState.LOCK),
            aodGate = surfaceGate(SceneState.AOD),
        )
        if (!mount) {
            layer.bindLockWidgets(null)
            logThrottled("stage-widget-gate", "锁屏面开关关闭，小组件层不挂")
            if (LockOnlyLayerPolicy.shouldRelease(
                    LockOnlyLayerPolicy.Kind.WIDGETS,
                    mounted = widgetLayer != null,
                    lockGate = surfaceGate(SceneState.LOCK),
                    aodGate = surfaceGate(SceneState.AOD),
                    current = surface,
                )
            ) releaseWidgets()
            return
        }
        val layout = layoutFor(surface)
        if (layout.widgets().none { it.enabled }) {
            layer.bindLockWidgets(null)
            releaseWidgets()
            return
        }
        val host = findLockRoot(layer) as? ViewGroup
        if (host == null) {
            logThrottled("stage-widget-nohost", "锁屏根未就绪，小组件层不挂")
            return
        }
        if (host.isInLayout) {
            if (pendingWidgetMounts.put(layer, true) == null) {
                mainHandler.post {
                    pendingWidgetMounts.remove(layer)
                    if (layer.isAttachedToWindow && mounted.containsValue(layer) && !layer.isInLayout) {
                        applyWidgets(layer)
                    }
                }
            }
            return
        }
        if (widgetLayer != null && widgetLayer?.parent !== host) releaseWidgets()
        val existing = findWidgetLayer(host)
        val target = existing ?: run {
            val orphan = sweepTagged(host.rootView ?: host, WIDGET_LAYER_TAG)
            if (orphan > 0) Lg.i(TAG, "stage-orphan-swept kind=widgets n=$orphan")
            val created = LockWidgetLayer(host.context)
            created.tag = WIDGET_LAYER_TAG
            created.id = View.generateViewId()
            created.alpha = if (bouncerVisible) 0f else 1f
            // 插在密码盘容器之前：解锁界面的键盘永远画在小组件之上
            host.addView(
                created,
                widgetInsertIndex(host),
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            Lg.i(TAG, "stage-widget-mounted host=${host.javaClass.simpleName}")
            created
        }
        widgetLayer = target
        widgetOnAod = false
        syncPanelExtras()
        target.alpha = if (bouncerVisible) 0f else 1f
        val changed = target.bind(layout, true) { typeId -> widgetName(host, typeId) }
        val custom = layer.selfClockBound
        layer.bindLockWidgets(if (custom) target else null, changed)
        if (!custom) {
            val clock = findLockClock(host)
            val pos = IntArray(2)
            host.getLocationOnScreen(pos)
            val hostY = pos[1]
            clock?.getLocationOnScreen(pos)
            val clockBottom = if (clock == null) 0f else (pos[1] - hostY + clock.height).toFloat()
            val safe = lockNotifSafeTop(layer)
            layer.getLocationOnScreen(pos)
            val localTop = if (safe > 0f) safe + pos[1] - hostY else 0f
            target.arrange(host.width.toFloat(), host.height.toFloat(), clockBottom, localTop)
        }
        logThrottled(
            "stage-widget-bind",
            "surface=$surface n=${layout.widgets().count { it.enabled }} " +
                "size=${target.width}x${target.height} vis=${target.visibility} a=${target.alpha} " +
                "parent=${target.parent?.javaClass?.simpleName ?: "null"}",
        )
    }

    private fun findWidgetLayer(host: ViewGroup): LockWidgetLayer? {
        for (i in 0 until host.childCount) {
            val child = host.getChildAt(i)
            if (child is LockWidgetLayer && child.tag == WIDGET_LAYER_TAG) return child
        }
        return null
    }

    /** 小组件层插入位：密码盘容器之前；找不到就追加到末尾（旧行为）。 */
    private fun widgetInsertIndex(host: ViewGroup): Int {
        val id = id(ID_KEYGUARD_BOUNCER)
        if (id != 0) {
            val bouncer = host.findViewById<View>(id)
            if (bouncer != null && bouncer.parent === host) return host.indexOfChild(bouncer)
        }
        return host.childCount
    }

    /**
     * 解锁界面（密码盘）显隐：自绘钟与锁屏小组件让位，层内铺压暗。
     *
     * 事件来自 bouncer 信号（[com.coloros16.liquidglass.hook.aod.v2.TransitionSignalBus]），
     * 不轮询；信号缺失时保持原样（fail-open，不因取不到状态而长期黑屏）。
     */
    fun onBouncerChanged(visible: Boolean) {
        if (bouncerVisible == visible) return
        bouncerVisible = visible
        val task = {
            var layers = 0
            for (layer in mounted.values.toList()) {
                layer.bindBouncerVeil(visible)
                syncPanelStage(layer)
                layers++
            }
            widgetLayer?.alpha = if (visible) 0f else 1f
            extraPillLayer?.alpha = if (visible) 0f else 1f
            syncPanelExtras()
            Lg.i(
                TAG,
                "stage-bouncer visible=$visible layers=$layers " +
                    "widget=${widgetLayer != null} wa=${widgetLayer?.alpha} " +
                    "pill=${extraPillLayer != null} pa=${extraPillLayer?.alpha}",
            )
        }
        if (!postToMainIfNeeded(task)) task()
    }

    /** 兜底撤压暗：解锁界面已离开（边起播/面切换）而隐藏信号没到。 */
    private fun clearBouncerVeil(reason: String) {
        if (!bouncerVisible) return
        Lg.i(TAG, "stage-bouncer-clear reason=$reason")
        onBouncerChanged(false)
    }

    /** 小组件名称：模块资源取文案，取不到回退目录兜底名（结果缓存）。 */
    private fun widgetName(host: View, typeId: String): String {
        widgetNames[typeId]?.let { return it }
        val def = WidgetCatalog.find(typeId) ?: return typeId
        val res = runCatching {
            host.context.createPackageContext(PKG_MODULE, 0).resources
        }.getOrNull()
        val id = res?.let {
            runCatching { it.getIdentifier(def.nameKey, "string", PKG_MODULE) }.getOrDefault(0)
        } ?: 0
        val name = if (id != 0 && res != null) {
            runCatching { res.getString(id) }.getOrDefault(def.fallbackName)
        } else {
            logThrottled("stage-widget-name-$typeId", "文案键 ${def.nameKey} 取不到，回退兜底名")
            def.fallbackName
        }
        widgetNames[typeId] = name
        return name
    }

    /** 撤小组件层：清空内容并从宿主摘除。 */
    private fun releaseWidgets() {
        val target = widgetLayer ?: return
        widgetLayer = null
        target.release()
        val host = target.parent as? ViewGroup ?: return
        if (host.isInLayout) {
            target.tag = null
            mainHandler.post { if (target.parent === host && widgetLayer !== target) host.removeView(target) }
        } else {
            host.removeView(target)
        }
    }

    /**
     * 大丸自绘层：只属锁屏面，系统 start/end 之外的槽由本层画并接管点击。
     *
     * 与有没有样式世界无关（无世界时锁屏仍要能用到新增的大丸）；
     * 配置只有 2 个时整层不挂，保持现状零开销。
     */
    private fun applyExtraPills(layer: AodTransitionLayer, state: SceneState) {
        val lockGate = surfaceGate(SceneState.LOCK)
        val mount = state == SceneState.LOCK && lockGate
        if (!mount) {
            if (extraPillLayer != null &&
                LockOnlyLayerPolicy.shouldRelease(
                    LockOnlyLayerPolicy.Kind.PILLS,
                    mounted = true,
                    lockGate = lockGate,
                    aodGate = surfaceGate(SceneState.AOD),
                    current = surfaceOf(layer),
                )
            ) releaseExtraPills()
            return
        }
        val settings = layoutFor(EditSurface.LOCK)
        if (ExtraPillMath.extras(settings.pills()).isEmpty()) {
            releaseExtraPills()
            return
        }
        val host = findLockRoot(layer) as? ViewGroup
        if (host == null) {
            logThrottled("stage-pill-nohost", "锁屏根未就绪，自绘大丸层不挂")
            return
        }
        val target = findExtraPillLayer(host) ?: run {
            val orphan = sweepTagged(host.rootView ?: host, EXTRA_PILL_LAYER_TAG)
            if (orphan > 0) Lg.i(TAG, "stage-orphan-swept kind=pills n=$orphan")
            val created = ExtraPillLayer(host.context)
            created.tag = EXTRA_PILL_LAYER_TAG
            created.id = View.generateViewId()
            created.alpha = if (bouncerVisible) 0f else 1f
            host.addView(
                created,
                widgetInsertIndex(host),
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            Lg.i(TAG, "stage-pills-mounted host=${host.javaClass.simpleName}")
            created
        }
        extraPillLayer = target
        syncPanelExtras()
        target.alpha = if (bouncerVisible) 0f else 1f
        target.bind(settings) { typeId -> settings.pillContent(typeId) }
        target.onTap = { pill -> ExtraPillActions.perform(host.context, settings.pillContent(pill.typeId)) }
        logThrottled(
            "stage-pill-bind",
            "n=${ExtraPillMath.extras(settings.pills()).size} " +
                "size=${target.width}x${target.height} a=${target.alpha}",
        )
    }

    private fun findExtraPillLayer(host: ViewGroup): ExtraPillLayer? {
        for (i in 0 until host.childCount) {
            val child = host.getChildAt(i)
            if (child is ExtraPillLayer && child.tag == EXTRA_PILL_LAYER_TAG) return child
        }
        return null
    }

    /** 撤自绘大丸层：清空内容并从宿主摘除。 */
    private fun releaseExtraPills() {
        val target = extraPillLayer ?: return
        target.release()
        (target.parent as? ViewGroup)?.removeView(target)
        extraPillLayer = null
    }

    /** 舞台归属面：AOD 根布局 = 息屏，其余按锁屏。 */
    private fun surfaceOf(layer: AodTransitionLayer): EditSurface =
        if (staticState(layer) == SceneState.AOD) EditSurface.AOD else EditSurface.LOCK

    /** 编辑配置 TTL 惰性读取，按面各自计时；读失败回该面默认（等于不改锚点）。 */
    private fun layoutFor(surface: EditSurface): LockLayoutSettings {
        val now = SystemClock.uptimeMillis()
        val cached = layoutCache[surface]
        if (cached != null && KeyedTtlCache.fresh(cached.readAtMs, now, EFFECT_TTL_MS)) return cached.settings
        val a = api ?: return cached?.settings ?: LockLayoutSettings.defaults(surface)
        val settings = try {
            if (surface == EditSurface.AOD) LayoutConfigStore.readAod(a) else LayoutConfigStore.readLock(a)
        } catch (t: Throwable) {
            logThrottled("stage-layout-read", "编辑配置读失败 ${t.javaClass.simpleName} surface=$surface")
            cached?.settings ?: LockLayoutSettings.defaults(surface)
        }
        layoutCache[surface] = LayoutEntry(settings, now)
        return settings
    }

    /**
     * AOD 时钟：优先按 id 认容器，取不到退类名后缀。
     *
     * 时钟内容可能由插件提供（类名不在本进程类空间），故 id 优先；
     * 每一步命中来源都记账，miss 时按记账打可裁决诊断。
     */
    private fun findAodClock(stage: ViewGroup): View? {
        val root = (stage.rootView as? ViewGroup) ?: stage
        var zeroSized: View? = null
        var zeroName: String? = null
        for (name in AodStageAnchors.AOD_CLOCK_IDS) {
            val rid = id(name)
            if (rid == 0) continue
            val byId = runCatching { root.findViewById<View>(rid) }.getOrNull() ?: continue
            if (byId.width > 0 && byId.height > 0) {
                noteClockSource("id:$name", byId)
                return byId
            }
            if (zeroSized == null) {
                zeroSized = byId
                zeroName = name
            }
        }
        // 息屏与锁屏共用同一个 OplusKeyguardStyleClock 宿主，系统按态重排其内部容器。
        // 优先取它：id 表命中的可能是还没布局的息屏专用容器，落在零尺寸视图上什么也写不进去。
        // 息屏态该宿主是整屏容器：时钟位置由系统自己摆（系统改子树 translationY），
        // 我们只落透明度 —— 写平移会覆盖系统定位，把时钟拉回布局原点。
        val sharedId = id(ID_LOCK_CLOCK)
        if (sharedId != 0) {
            val shared = runCatching { root.findViewById<View>(sharedId) }.getOrNull()
            if (shared != null && shared.isShown && shared.width > 0 && shared.height > 0) {
                noteClockSource("shared:$ID_LOCK_CLOCK", shared)
                return shared
            }
        }
        // 尺寸为 0 只可能是刚 inflate 未布局或宿主不可见；仍按同一优先级返回，
        // 免得 apply 与 restore 在不同时刻拿到不同层级的视图而撤不掉变换
        if (zeroSized != null) {
            noteClockSource("id:$zeroName(size0)", zeroSized)
            return zeroSized
        }
        val byClass = findByClassSuffix(root, CLASS_AOD_CLOCK_SUFFIX, depth = 0)
        if (byClass != null) {
            noteClockSource("class:$CLASS_AOD_CLOCK_SUFFIX", byClass)
            return byClass
        }
        val inner = findByClassSuffix(root, AodStageAnchors.SUFFIX_AOD_CLOCK_INNER, depth = 0)
        if (inner != null) {
            noteClockSource("class:${AodStageAnchors.SUFFIX_AOD_CLOCK_INNER}", inner)
            return inner
        }
        return null
    }

    /** 惰性挂载记录：同一条边只试一次，失败不重试刷屏。 */
    private var lazyMountEdge: TransitionEdge? = null
    /** 强制舞台：惰性挂载锁屏面时跳过「优先找息屏根」，直接挂窗口根。 */
    private var forceStage: View? = null

    /** 强制挂载时本层画哪一面：入息屏边预挂在窗口根上仍按息屏面放行与记账。 */
    private var forceSurface: SceneState? = null

    /** 锁屏→桌面独立舞台窗口：宿主是自有 FrameLayout，面板窗口销毁不影响它。 */
    private var overlayHost: FrameLayout? = null
    private var overlayEdge: TransitionEdge? = null
    private var overlayRemovePosted = false
    private var overlayReleaseToken = 0

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 视图与窗口操作只许在主线程：边通知来自 SystemUIBg 工作线程，
     * 在那里 addView 会因线程没有 Looper 直接抛 RuntimeException。
     */
    private fun postToMainIfNeeded(task: () -> Unit): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) return false
        mainHandler.post(task)
        return true
    }

    /**
     * 锁屏↔桌面两条边在息屏根摘掉后没有舞台，这里按需挂一次。
     *
     * 事件驱动单飞：只在边开始且没有「看得见的非息屏层」时试一次；失败只记一条。
     * 两条边通知入口（系统边 / 锁屏边沿）都会调它，先到先挂、后到直接复用。
     * 入息屏边同样要预挂：息屏根建出来之前主线程被占住，等根再挂会丢掉边的前段。
     */
    fun prepareLockStage(edge: TransitionEdge) {
        if (postToMainIfNeeded { prepareLockStage(edge) }) return
        // 旧链接管这条边：静态落位面回到宿主推导，不再沿用 V2 收幕时的目标态
        v2SettledState = null
        // 换边即清接管账本：同一条边的下一次唤醒还要能再接管一次
        if (aodExitMountEdge != null && aodExitMountEdge != edge) aodExitMountEdge = null
        if (aodExitOverlayEdge != null && aodExitOverlayEdge != edge) aodExitOverlayEdge = null
        val lockEdge = LazyMountPolicy.needsLockStage(edge)
        val aodEntry = !lockEdge && LazyMountPolicy.needsAodPreMount(edge) &&
            refreshGate() && screenShow && displayAllowsAod()
        // 息屏→桌面：系统摘息屏窗在几十毫秒内完成，等帧泵发现宿主不可见再搬窗
        // 会先露一段桌面、再被黑底盖一遍（实测 112→16→112）。这里在边一建立就备好覆盖窗。
        if (edge == TransitionEdge.AOD_TO_HOME && overlayEdge != edge &&
            mountOverlayStageForAodExit(edge)
        ) {
            return
        }
        if (!lockEdge && !aodEntry) return
        // 锁屏→桌面：锁屏面板这条边会被系统整窗销毁，已挂在面板上的层要先搬走
        if (edge == TransitionEdge.LOCK_TO_HOME && overlayEdge != edge && migrateToOverlayStage(edge)) return
        val liveLock = mounted.values.firstOrNull {
            it.isAttachedToWindow && it.isShown && it.surface != SceneState.AOD
        }
        if (liveLock != null) return
        if (aodEntry && mounted.values.any { it.isAttachedToWindow && it.surface == SceneState.AOD }) return
        if (lazyMountEdge == edge) return
        lazyMountEdge = edge
        val root = shadeRootOrNull()
        if (root == null) {
            logThrottled("stage-lazy-noroot", "锁屏根不可达 edge=$edge")
            return
        }
        if (!root.isAttachedToWindow) {
            logThrottled("stage-lazy-detached", "锁屏根已摘 edge=$edge")
            return
        }
        if (!refreshGate()) return
        // 入息屏边画的是息屏面：预挂放行读「熄屏」开关，不跟「锁屏显示」连坐
        if (!lockShow && !aodEntry) {
            logThrottled("stage-lazy-gate", "锁屏面开关关闭，不挂层 edge=$edge")
            return
        }
        val stageRoot = root as? ViewGroup
        if (stageRoot == null) {
            logThrottled("stage-lazy-notgroup", "锁屏根不是 ViewGroup ${root.javaClass.simpleName}")
            return
        }
        if (edge == TransitionEdge.LOCK_TO_HOME && mountOverlayStage(edge, root.context)) return
        val before = stageRoot.childCount
        val existingLayer = findLayer(stageRoot)
        try {
            forceStage = root
            forceSurface = if (aodEntry) SceneState.AOD else null
            onAttach(root)
        } catch (t: Throwable) {
            // 挂载只是旁路：抛出去会连带把这条边的播放一起丢掉
            logThrottled("stage-lazy-err", "锁屏面挂载异常 ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            forceStage = null
            forceSurface = null
        }
        val layer = mounted[root]
        if (layer == null) {
            // onAttach 可能被门控/尺寸/异常挡下：没挂成层就不许打挂载成功日志，否则判分器会误判舞台
            logThrottled("stage-lazy-nomount", "锁屏根上没挂成层 edge=$edge host=${root.javaClass.simpleName} before=$before")
            return
        }
        // add/reuse 由该舞台此前是否已有层判定：窗口根重建后重挂是 add，同根复用是 reuse
        val action = if (existingLayer == null) "add" else "reuse"
        val stageClass = layerStage[layer]?.javaClass?.simpleName
        Lg.i(
            TAG,
            "stage-lazy-mount edge=$edge action=$action host=${root.javaClass.simpleName} " +
                "hid=${System.identityHashCode(root)} size=${root.width}x${root.height} " +
                "stage=$stageClass idx=${bouncerIndex(stageRoot)} forced=true " +
                "mount=${mountPointOf(stageRoot).index} " +
                "childCount=$before→${stageRoot.childCount}",
        )
    }

    private var aodExitMountEdge: TransitionEdge? = null
    private var aodExitOverlayEdge: TransitionEdge? = null

    /**
     * 息屏根撤层那一刻改挂独立窗口：目标是桌面时本进程没有落点舞台。
     *
     * 息屏根已隐藏、桌面在别的进程，只有自建覆盖窗口能承载整条边；
     * 每条边只试一次，失败记一条。
     */
    private fun mountOverlayStageForAodExit(edge: TransitionEdge): Boolean {
        if (aodExitOverlayEdge == edge) return false
        aodExitOverlayEdge = edge
        if (!refreshGate()) {
            logThrottled("stage-aod-exit-ov-gate", "门控关闭，不接管 edge=$edge")
            return false
        }
        val ctx = stageContext()
        if (ctx == null) {
            logThrottled("stage-aod-exit-ov-noctx", "取不到 SystemUI context edge=$edge")
            return false
        }
        val source = mounted.values.firstOrNull {
            it.surface == SceneState.AOD && it.isAttachedToWindow && it.isShown && it.alpha > 0.002f
        }
        if (!mountOverlayStage(edge, ctx, SceneState.AOD)) {
            logThrottled("stage-aod-exit-ov-nomount", "独立窗口上没挂成层 edge=$edge")
            return false
        }
        val host = overlayHost
        val layer = host?.let { mounted[it] }
        val stage = layer?.let { layerStage[it] }
        if (edge == TransitionEdge.AOD_TO_HOME && layer != null) {
            layer.unlockPaint = DirectUnlockPolicy.paint(true, source != null, source?.visibleClock == true)
            Lg.i(TAG, "stage-direct-home paint=${layer.unlockPaint}")
        }
        if (host != null && layer != null && stage != null) {
            // 唤醒边只有几百毫秒：post 排队会整条边错过，pre-draw 里直接挂
            runCatching { mountLayerNow(layer, host, stage) }
            startChoreographer(layer)
        }
        Lg.i(
            TAG,
            "stage-aod-exit-ov-mount edge=$edge hid=${System.identityHashCode(overlayHost)} " +
                "lid=${System.identityHashCode(mounted[overlayHost])}",
        )
        return true
    }

    /**
     * 把已挂在锁屏面板上的层搬到独立窗口：面板这条边会被系统整窗销毁。
     *
     * 息屏面的层不动（它挂在息屏根上，息屏根有自己的生命周期）。
     */
    private fun migrateToOverlayStage(edge: TransitionEdge): Boolean {
        val ctx = stageContext() ?: return false
        val sources = mounted.entries.filter { (host, layer) ->
            host !== overlayHost && layer.surface != SceneState.AOD
        }.map { it.key to it.value }
        if (!mountOverlayStage(edge, ctx)) return false
        val overlay = overlayHost ?: return false
        val target = mounted[overlay] ?: return false
        val spec = worldSpec()
        val direct = AodHandoffHook.directUnlockActive()
        val carried = !direct && spec?.moon == true && sources.any { (_, source) ->
            source.isAttachedToWindow && target.takeMoonFrame(source, spec)
        }
        val visible = sources.filter { (_, source) ->
            source.isAttachedToWindow && source.isShown && source.alpha > 0.002f
        }
        target.unlockPaint = DirectUnlockPolicy.paint(
            direct || carried, visible.isNotEmpty(), visible.any { it.second.visibleClock },
        )
        if (sources.any { it.second.selfClockBound && it.second.isAttachedToWindow }) {
            // 冻结旧舞台最后一帧及其压钟守卫，等覆盖窗口能画钟再撤。
            val handoff = UnlockClockHandoff(overlay, target, sources)
            unlockHandoff = handoff
            for ((_, layer) in sources) disarmFrameLoop(layer)
            if (!mainHandler.postDelayed(handoff, OVERLAY_CLEAR_GRACE_MS)) handoff.finish("post-failed")
        } else {
            for ((host, layer) in sources) if (mounted[host] === layer) onDetach(host)
        }
        Lg.i(
            TAG,
            "stage-overlay-migrate edge=$edge hosts=${sources.size} hold=${unlockHandoff != null} " +
                "camera=$carried direct=$direct visible=${visible.size} paint=${target.unlockPaint}",
        )
        return true
    }

    private var unlockHandoff: UnlockClockHandoff? = null

    // 单次交接使用实例身份隔离超时、取消和新一轮解锁。
    private class UnlockClockHandoff(
        val overlay: View,
        val target: AodTransitionLayer,
        val sources: List<Pair<View, AodTransitionLayer>>,
    ) : Runnable {
        private var ready = false

        override fun run() = finish("timeout")

        fun onClockBound() {
            if (ready || unlockHandoff !== this) return
            ready = true
            for ((host, layer) in sources) if (mounted[host] === layer) layer.alpha = 0f
            // 同帧停画，树结构修改延至本轮绘制之后。
            if (!mainHandler.post { finish("clock-bound") }) finish("post-failed")
        }

        fun finish(reason: String) {
            if (unlockHandoff !== this) return
            unlockHandoff = null
            mainHandler.removeCallbacks(this)
            val transfer = reason == "clock-bound" && mounted[overlay] === target &&
                target.isAttachedToWindow && target.selfClockBound && lockClockGuards.containsKey(target)
            for ((host, layer) in sources) {
                if (mounted[host] === layer) onDetach(host, transferClock = transfer)
            }
            Lg.i(TAG, "stage-unlock-handoff reason=$reason transfer=$transfer")
        }
    }

    /** 取一个 SystemUI 侧 context：优先在位的层，其次锁屏根/任一窗口根。 */
    private fun stageContext(): Context? =
        mounted.values.firstOrNull { it.isAttachedToWindow }?.context
            ?: shadeRootOrNull()?.context
            ?: windowRoots().firstOrNull { it.isAttachedToWindow }?.context

    /**
     * 息屏→桌面：宿主面板在桌面相位不可见，摘掉本层改挂自建覆盖窗续播整条边。
     *
     * 取 context 必须在摘层之前（摘层后只剩窗口根可取，部分相位取不到 SystemUI context）。
     */
    private fun mountOverlayAfterDetach(edge: TransitionEdge, host: View): Boolean {
        val ctx = stageContext()
        onDetach(host)
        if (ctx == null) {
            logThrottled("stage-aod-home-ov-noctx", "取不到 SystemUI context edge=$edge")
            return false
        }
        return mountOverlayStage(edge, ctx, SceneState.AOD)
    }

    /**
     * 锁屏→桌面改挂独立窗口：锁屏面板在解锁瞬间整窗销毁（`mHasSurface=false`），
     * 挂在上面的层跟着不可见；自建状态栏子面板窗口（base 181000）高于面板，全程可见。
     */
    private fun mountOverlayStage(edge: TransitionEdge, ctx: Context, paintSurface: SceneState? = null): Boolean {
        if (overlayEdge != null && overlayEdge != edge) removeOverlayStage("edge-switch")
        val host = ensureOverlayHost(ctx)
        if (host == null) {
            logThrottled("stage-overlay-unavailable", "独立舞台窗口不可用，回落锁屏根 edge=$edge")
            return false
        }
        // 同一条边重复进：窗口与层都已经在，直接复用，别再新建一层
        if (overlayEdge == edge && mounted[host] != null) return true
        overlayEdge = edge
        overlayRemovePosted = false
        overlayReleaseToken++
        host.alpha = 1f
        forceStage = host
        // 息屏系边按息屏面放行：宿主是自建 FrameLayout，按类名只能判成锁屏面
        forceSurface = paintSurface
        try {
            onAttach(host)
        } catch (t: Throwable) {
            logThrottled("stage-overlay-err", "独立舞台挂载异常 ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            forceStage = null
            forceSurface = null
        }
        if (mounted[host] == null) {
            logThrottled("stage-overlay-nomount", "独立窗口上没挂成层 edge=$edge")
            overlayEdge = null
            return false
        }
        Lg.i(TAG, "stage-overlay-mount edge=$edge size=${host.width}x${host.height} alpha=${host.alpha} hid=${System.identityHashCode(host)} lid=${System.identityHashCode(mounted[host])}")
        return true
    }

    /** 覆盖窗口只建一次，复用同一个宿主；被系统移除后再重建。 */
    private fun ensureOverlayHost(ctx: Context): FrameLayout? {
        overlayHost?.let { return it }
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return null
        val host = FrameLayout(ctx)
        host.tag = OVERLAY_TAG
        // 系统摘窗后宿主已无 surface：必须就地清账本，否则下次会往死窗口里挂层
        host.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                logThrottled("stage-overlay-attach", "独立窗口已上屏 hid=${System.identityHashCode(v)}")
            }

            override fun onViewDetachedFromWindow(v: View) {
                if (overlayHost !== v) return
                overlayHost = null
                overlayEdge = null
                overlayRemovePosted = false
                if (mounted.containsKey(v)) onDetach(v)
                Lg.i(TAG, "stage-overlay-detached hid=${System.identityHashCode(v)}")
            }
        })
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            OVERLAY_WINDOW_TYPE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "LiquidGlassAodStage"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setFitInsetsTypes(0)
                setFitInsetsSides(0)
            }
        }
        return try {
            wm.addView(host, lp)
            // 窗口首帧前先定尺寸：挂层早于系统布局时层宽高是 0，首帧整片空白（解锁闪一帧桌面）。
            val dm = ctx.resources.displayMetrics
            if (host.width == 0 || host.height == 0) {
                host.measure(
                    View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY),
                )
                host.layout(0, 0, dm.widthPixels, dm.heightPixels)
            }
            overlayHost = host
            host
        } catch (t: Throwable) {
            logThrottled("stage-overlay-add", "独立舞台窗口加不上 ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }

    /** 帧循环里不能直接摘层：推到下一轮消息，当前帧先把末帧画完。 */
    private fun scheduleOverlayRemoval(reason: String) {
        if (overlayRemovePosted) return
        val host = overlayHost ?: return
        overlayRemovePosted = true
        // 预建窗的撤窗任务排队期间可能已被新边接管：接管会抬 token，旧任务随即作废
        val token = overlayReleaseToken
        val remove = Runnable {
            if (token != overlayReleaseToken) return@Runnable
            removeOverlayStage(reason)
        }
        if (!host.post(remove)) removeOverlayStage(reason)
    }

    private fun removeOverlayStage(reason: String) {
        if (postToMainIfNeeded { removeOverlayStage(reason) }) return
        val host = overlayHost ?: return
        overlayHost = null
        overlayEdge = null
        overlayRemovePosted = false
        if (mounted.containsKey(host)) onDetach(host)
        val removed = runCatching {
            (host.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.removeView(host)
        }
        if (removed.isFailure) {
            logThrottled("stage-overlay-remove-fail", "撤窗失败 ${removed.exceptionOrNull()?.javaClass?.simpleName}: ${removed.exceptionOrNull()?.message}")
        }
        lazyMountEdge = null
        Lg.i(TAG, "stage-overlay-remove reason=$reason hid=${System.identityHashCode(host)}")
    }

    /**
     * 覆盖窗口只服务挂载时那条边：边清空或换边都要撤。
     *
     * 不撤的话解锁被取消/中途熄屏时整窗留在屏幕上盖住锁屏，帧回调也再没人叫停。
     */
    private fun releaseOverlayForEdge(current: TransitionEdge?) {
        val mountedEdge = overlayEdge ?: return
        when (StageOverlayReleasePolicy.onEdge(current, mountedEdge)) {
            StageOverlayReleasePolicy.Action.NONE -> return
            StageOverlayReleasePolicy.Action.NOW -> {
                unlockHandoff?.finish("edge-change")
                removeOverlayStage("edge-switch")
            }
            StageOverlayReleasePolicy.Action.AFTER_GRACE -> releaseOverlayAfterClear()
        }
    }

    /** 边清空走一次延时复核：同态子步骤会把边瞬时清成 null，立即撤会切断仍在跑的边。 */
    private fun releaseOverlayAfterClear() {
        val host = overlayHost ?: return
        // 旧边结束和新边开始之间允许短暂空信号。
        if (unlockHandoff != null) Lg.i(TAG, "stage-unlock-handoff pending=edge-clear")
        val token = ++overlayReleaseToken
        val check = Runnable {
            if (token != overlayReleaseToken) return@Runnable
            val mountedEdge = overlayEdge ?: return@Runnable
            when (StageOverlayReleasePolicy.onEdge(AodHandoffHook.currentEdgeOrNull(), mountedEdge)) {
                StageOverlayReleasePolicy.Action.NONE -> Unit
                StageOverlayReleasePolicy.Action.NOW -> removeOverlayStage("edge-switch")
                StageOverlayReleasePolicy.Action.AFTER_GRACE -> removeOverlayStage("edge-clear")
            }
        }
        if (!host.postDelayed(check, OVERLAY_CLEAR_GRACE_MS)) removeOverlayStage("edge-clear")
    }

    /**
     * 息屏根撤层那一刻改挂锁屏面：系统在唤醒后仍会跑完整的息屏→锁屏进度。
     *
     * 与 [prepareLockStage] 的区别：不在边首帧挂（那时息屏层还在，挂了会双画），
     * 只在息屏根不可见、旧层即将让位时接管；每条边只试一次，失败记一条。
     */
    private fun mountLockStageForAodExit(edge: TransitionEdge): Boolean {
        if (aodExitMountEdge == edge) return false
        aodExitMountEdge = edge
        val root = shadeRootOrNull()
        if (root == null || !root.isAttachedToWindow) {
            logThrottled("stage-aod-exit-noroot", "锁屏根不可达 edge=$edge")
            return false
        }
        if (!refreshGate() || !lockShow) {
            logThrottled("stage-aod-exit-gate", "门控关闭，不接管 edge=$edge")
            return false
        }
        val stageRoot = root as? ViewGroup
        if (stageRoot == null) {
            logThrottled("stage-aod-exit-notgroup", "锁屏根不是 ViewGroup ${root.javaClass.simpleName}")
            return false
        }
        val existingLayer = findLayer(stageRoot)
        try {
            forceStage = root
            onAttach(root)
        } catch (t: Throwable) {
            logThrottled("stage-aod-exit-err", "锁屏面接管异常 ${t.javaClass.simpleName}: ${t.message}")
            return false
        } finally {
            forceStage = null
        }
        val layer = mounted[root]
        if (layer == null) {
            logThrottled("stage-aod-exit-nomount", "锁屏根上没挂成层 edge=$edge")
            return false
        }
        val action = if (existingLayer == null) "add" else "reuse"
        Lg.i(
            TAG,
            "stage-aod-exit-mount edge=$edge action=$action host=${root.javaClass.simpleName} " +
                "hid=${System.identityHashCode(root)} size=${root.width}x${root.height} " +
                "stage=${layerStage[layer]?.javaClass?.simpleName} idx=${bouncerIndex(stageRoot)}",
        )
        return true
    }

    /** 换宿主等待期已跑过的帧数：只用于给等待封顶，不是周期任务。 */
    private val holdFrames = WeakHashMap<AodTransitionLayer, Int>()

    /** 持握边是否已起播：起播后不再冻结，改按息屏面逐帧画到边末。 */
    private val holdDrawing = WeakHashMap<AodTransitionLayer, Boolean>()

    /**
     * 改挂到锁屏根之后钉住息屏面：新边由系统进度泵推上来之前，屏幕必须一直是息屏画面。
     *
     * 系统唤醒时先摘息屏根、再跑 AOD→锁屏进度，两者间隔实测 70~250ms；
     * 这期间若撤层或改按锁屏面收尾，屏幕会黑一段或先闪一帧锁屏静止态。
     */
    private fun holdAodSurface(layer: AodTransitionLayer, edge: TransitionEdge) {
        layer.heldSurface = SceneState.AOD
        layer.heldEdge = edge
        layer.surface = SceneState.AOD
        holdFrames[layer] = 0
        logThrottled(
            "stage-aod-hold",
            "改挂后钉住息屏面等新边 edge=$edge host=${layerStage[layer]?.javaClass?.simpleName}",
        )
    }

    /** 新边起播：绘制面交回宿主舞台，收尾才落得到锁屏静止态。 */
    private fun clearHeldSurface(layer: AodTransitionLayer) {
        layer.heldSurface = null
        layer.heldEdge = null
        layer.surface = hostSurface(layer)
        holdFrames.remove(layer)
        holdDrawing.remove(layer)
        logThrottled("stage-aod-hold-end", "新边起播，绘制面交回 ${layer.surface}")
    }

    /**
     * 等待期的一帧：只有目标边真的起播才交回正常路径，其余情况原样维持最后一帧息屏画面。
     *
     * 这里刻意不重推静止态：锁屏内容透明度正由系统从 0 拉起，
     * 走 applyStatic 会把内容层还原成 1，等于在转场开始前先闪一帧锁屏。
     *
     * 返回 true 表示本帧到此为止（帧回调继续跑），false 表示交回调用方继续。
     */
    private fun holdUntilNewEdge(layer: AodTransitionLayer): Boolean {
        if (!surfaceGate(SceneState.AOD)) {
            clearHeldSurface(layer)
            return false
        }
        val target = layer.heldEdge
        val bridge = AodHandoffHook.bridgeOrNull()
        if (target != null && bridge != null) {
            bridge.advance()
            val p = bridge.evaluateNow()
            val sameEdge = p.edge == target
            if (p.active && sameEdge) {
                // 桌面边在本进程没有落点舞台：整条边按息屏面画，边末由撤窗收场
                if (!LazyMountPolicy.keepsSourceSurface(target)) {
                    clearHeldSurface(layer)
                    return false
                }
                holdDrawing[layer] = true
                return false
            }
            if (holdDrawing[layer] == true) {
                // 起播后必须逐帧画到底：系统泵的 active 会中途翻假，冻帧会让覆盖窗不再重绘
                if (!sameEdge || p.t >= 1f) clearHeldSurface(layer)
                return false
            }
        }
        return holdWaiting(layer)
    }

    /**
     * 等待期是否继续跑帧回调：有上限，超时就放手让宿主舞台收尾。
     *
     * 正常情况几帧内新边就到；封顶只防「边一直不来」把息屏画面永久留在锁屏上。
     */
    private fun holdWaiting(layer: AodTransitionLayer): Boolean {
        if (layer.heldSurface == null) return false
        val n = (holdFrames[layer] ?: 0) + 1
        if (n > HOLD_MAX_FRAMES) {
            val overlayHeld = LazyMountPolicy.keepsSourceSurface(layer.heldEdge)
            logThrottled("stage-aod-hold-timeout", "等待新边超时 n=$n overlay=$overlayHeld")
            clearHeldSurface(layer)
            // 桌面边等不到起播：撤窗收场，别把锁屏静止态落到桌面上
            if (overlayHeld) scheduleOverlayRemoval("aod-hold-timeout")
            return false
        }
        holdFrames[layer] = n
        return true
    }

    /** 窗口根实例：只读反射，取不到返回 null。 */
    private fun shadeRootOrNull(): View? = try {
        val cls = Class.forName("android.view.WindowManagerGlobal")
        val inst = cls.getMethod("getInstance").invoke(null)
        val f = cls.getDeclaredField("mViews").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val views = f.get(inst) as? List<Any?>
        views?.firstOrNull {
            (it as? View)?.javaClass?.name?.endsWith(CLASS_SHADE_ROOT) == true
        } as? View
    } catch (t: Throwable) {
        logThrottled("stage-lazy-refl", "取窗口根失败 ${t.javaClass.simpleName}")
        null
    }

    /** 密码盘容器的 index：锁屏层插在它下面，保证键盘始终最上层。 */
    private fun bouncerIndex(stage: ViewGroup): Int {
        val id = id(ID_KEYGUARD_BOUNCER)
        if (id != 0) {
            val v = stage.findViewById<View>(id)
            if (v != null && v.parent === stage) return stage.indexOfChild(v)
        }
        return stage.childCount
    }

    /**
     * 选挂载点：息屏面必须压在窗口根末尾。
     *
     * C15 窗口根里息屏根（`aod_off_layout`，自带不透明黑底）、`scrim_in_front`、
     * `powerblock_mask`（#ff000000）、`workshop_aod_black_container` 都排在面板之后，
     * 层留在面板前一位会被这些整屏兄弟整片盖死（真机 0 像素）。系统息屏内容已由
     * [syncSystemAodContent] 整体让位，故直接落到最末尾；其余面沿用各自挂载点。
     */
    private fun mountPointOf(stage: ViewGroup): MountPoint {
        if (stateOfStage(stage) != SceneState.AOD) return lockMountPoint(stage)
        val parent = stage.parent as? ViewGroup ?: run {
            logThrottled("stage-mount-noparent", "息屏根无父容器，回退息屏根首子位")
            return MountPoint(stage, 0)
        }
        return MountPoint(parent, Int.MAX_VALUE)
    }

    /**
     * 锁屏舞台挂载点：压在锁屏内容根（面板 pager）之下。
     *
     * 内容（时钟 / 通知）在 pager 里，层挂到 bouncer 前一位会盖住它们；密码盘容器仍在层之上，
     * 安全输入不受影响。pager 不可达时退回首子位（同样在内容之下）。
     */
    private fun lockMountPoint(stage: ViewGroup): MountPoint {
        val pagerId = id(ID_PANEL_PAGER)
        if (pagerId != 0) {
            val pager = stage.findViewById<View>(pagerId)
            if (pager != null && pager.parent === stage) {
                val idx = stage.indexOfChild(pager)
                if (idx > 0) return MountPoint(stage, idx)
            }
        }
        logThrottled("stage-mount-nopager-lock", "锁屏内容根不可达，回退首子位（压在内容之下）")
        return MountPoint(stage, 0)
    }

    /**
     * 探针：当前进程窗口根类名（只读，用于判断某个面有没有可挂的宿主）。
     *
     * 挂载只靠 onAttachedToWindow，注入晚于宿主 attach 时永远等不到事件；
     * 这条日志用来确认窗口根此刻是否可达，决定要不要补惰性挂载。
     */
    private fun wmRootClasses(): String = try {
        val cls = Class.forName("android.view.WindowManagerGlobal")
        val inst = cls.getMethod("getInstance").invoke(null)
        val f = cls.getDeclaredField("mViews").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val views = f.get(inst) as? List<Any?>
        // 只报类名不够：存在≠可见，0 尺寸/已隐藏的根挂上去也画不出来
        views?.joinToString(",") { v ->
            val view = v as? View ?: return@joinToString (v?.javaClass?.simpleName ?: "?")
            "${view.javaClass.simpleName}(vis=${view.visibility},${view.width}x${view.height},shown=${view.isShown})"
        } ?: "none"
    } catch (t: Throwable) {
        "err:${t.javaClass.simpleName}"
    }

    /** 命中来源只在真变时打一条，避免逐帧刷屏。 */
    private fun noteClockSource(source: String, view: View) {
        if (source == clockSource && view.javaClass.name == clockSourceClass) return
        clockSource = source
        clockSourceClass = view.javaClass.name
        Lg.i(TAG, "stage-clock-source via=$source class=$clockSourceClass size=${view.width}x${view.height}")
    }

    @Volatile private var clockSource = ""
    @Volatile private var clockSourceClass = ""

    /**
     * 上次施加 AOD 锚点的时钟视图。
     *
     * 息屏时钟候选按当下可见性挑选，收尾时系统可能已把共用宿主藏起来；
     * 还原与清账必须落回施加时那一个，否则变换会留在宿主上。
     */
    @Volatile private var aodClockBound: WeakReference<View>? = null

    private fun noteAodClockApplied(view: View, state: SceneState) {
        if (state == SceneState.AOD) aodClockBound = WeakReference(view)
    }

    /** 还原/清账目标：优先用施加时记下的视图，没有记账才按当下树重新挑。 */
    private fun aodClockTarget(stage: ViewGroup): View? {
        val bound = aodClockBound?.get()
        if (bound != null) {
            if (!bound.isShown) {
                logThrottled("stage-clock-bound", "还原目标已不可见，仍按施加时视图还原")
            }
            return bound
        }
        return findAodClock(stage)
    }

    /** 锁屏时钟：优先稳定 id，取不到退类名（宿主是 FrameLayout 子类，插件加载前后类名不变）。 */
    private fun findLockClock(stage: ViewGroup): View? {
        val root = (stage.rootView as? ViewGroup) ?: stage
        val byId = runCatching { root.findViewById<View>(id(ID_LOCK_CLOCK)) }.getOrNull()
        if (byId != null) return byId
        return findByClassSuffix(root, CLASS_LOCK_CLOCK_SUFFIX, depth = 0)
    }

    /** 按面取时钟视图：息屏面与锁屏面是两个不同宿主。 */
    private fun clockViewOf(stage: ViewGroup, surface: EditSurface): View? =
        if (surface == EditSurface.AOD) findAodClock(stage) else findLockClock(stage)

    private fun findByClassSuffix(group: ViewGroup, suffix: String, depth: Int): View? {
        if (depth > MAX_CLOCK_DEPTH) return null
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i) ?: continue
            if (child.javaClass.name.endsWith(suffix)) return child
            if (child is ViewGroup) {
                findByClassSuffix(child, suffix, depth + 1)?.let { return it }
            }
        }
        return null
    }

    /**
     * 系统息屏内容让位：完全自绘时把息屏根的子视图整片隐掉，只留根自身背景。
     *
     * 本层是息屏根的同级兄弟（挂窗口根），不在被隐子树里；若某版本把本层挂进根内则按 tag 跳过。
     * 只在系统根不可见或撤层时还原，避免退场动画期系统内容突然回显。
     */
    private fun syncSystemAodContent(
        layer: AodTransitionLayer,
        active: Boolean,
        forceRestore: Boolean = false,
    ) {
        if (!HIDE_SYSTEM_AOD_CONTENT) return
        if (!active) {
            removeAodRootGuard(layer)
            val prev = systemAodRoots[layer] ?: return
            for (r in prev) {
                if (forceRestore || !r.isShown || r.visibility != View.VISIBLE) restoreSystemAodChildren(r)
            }
            if (forceRestore) systemAodRoots.remove(layer)
            return
        }
        var roots = systemAodRoots[layer]
        if (roots == null || roots.none { it.isShown && it.isAttachedToWindow }) {
            val fresh = findSystemAodRoots(layer)
            if (fresh.isEmpty()) {
                logThrottled("stage-aodcontent-miss", "树里没有息屏根，系统残留照旧")
                return
            }
            if (roots != null) {
                for (r in roots) if (r !in fresh) restoreSystemAodChildren(r)
                logThrottled("stage-aodcontent-stale", "息屏根已换实例，重新查找")
            }
            roots = fresh
            systemAodRoots[layer] = fresh
        }
        for (r in roots) {
            hideSystemAodChildren(r, layer)
            hideSystemAodRoot(r)
        }
        installAodRootGuard(layer)
    }

    /**
     * 撤层前把系统内容交回：本层压过锁屏钟与息屏子树，门控一关不还原会把锁屏停在无时钟状态。
     */
    private fun handBackSystemContent(layer: AodTransitionLayer) {
        layer.bindSelfClock(null)
        removeLockClockGuard(layer)
        syncSystemAodContent(layer, active = false, forceRestore = true)
        syncLockClockHidden(layer, active = false, forceRestore = true)
        restoreHiddenLockClocks()
    }

    /**
     * 息屏静止期压掉系统锁屏时钟：AOD 面由本层自绘时钟，锁屏钟留在屏上就是两颗钟。
     *
     * 只在自绘钟在场时压；息屏边一开（`surface` 回到 LOCK）立即还原，
     * 转场期仍由系统玻璃钟参与形变，不受影响。
     * [allowHide] 为 false 时只做还原：V2 幕布期锁屏面没有本链舞台，压掉就再没人画。
     */
    private fun syncLockClockHidden(
        layer: AodTransitionLayer,
        active: Boolean,
        forceRestore: Boolean = false,
        allowHide: Boolean = true,
    ) {
        val host = layer.parent as? ViewGroup
        val guard = lockClockGuards[layer]
        // 解锁独立窗只画自绘钟，原厂钟仍在锁屏窗口。
        val stage = when {
            !active || !allowHide -> guard?.stage ?: host
            host != null && host === overlayHost && overlayEdge == TransitionEdge.LOCK_TO_HOME &&
                layer.selfClockBound && layer.isAttachedToWindow && host.isShown -> {
                guard?.stage?.takeIf { it.isAttachedToWindow } ?: (shadeRootOrNull() as? ViewGroup)
            }
            else -> host
        }
        if (stage == null) {
            removeLockClockGuard(layer)
            if (forceRestore) restoreHiddenLockClocks()
            return
        }
        if (active && allowHide) {
            findLockClock(stage)?.let {
                if (hideLockClock(it) && stage !== host) {
                    logThrottled("stage-unlock-clock", "独立窗自绘已接管锁屏钟 view=${it.javaClass.simpleName}")
                }
            }
            installLockClockGuard(layer, stage)
            if (stage !== host) unlockHandoff?.takeIf { it.target === layer }?.onClockBound()
            return
        }
        removeLockClockGuard(layer)
        val clock = findLockClock(stage)
        if (clock == null) {
            if (forceRestore) restoreHiddenLockClocks()
            return
        }
        val origin = hiddenLockClocks.remove(clock) ?: return
        if (clock.alpha == 0f) clock.alpha = origin
        Lg.i(TAG, "stage-lockclock-restore origin=$origin")
    }

    /**
     * V2 收幕后把锁屏钟交回系统：幕布期压掉的 alpha 与每帧守卫在这里强制还原。
     *
     * 只还原锁屏钟；息屏内容由既有静态链按显示状态自己收。
     */
    fun restoreSystemClocksForV2(reason: String) {
        var restored = 0
        for (layer in mounted.values.toList()) {
            val stage = layer.parent as? ViewGroup ?: continue
            removeLockClockGuard(layer)
            val clock = findLockClock(stage) ?: continue
            val origin = hiddenLockClocks.remove(clock) ?: continue
            if (clock.alpha == 0f) {
                clock.alpha = origin
                restored++
            }
        }
        restored += restoreHiddenLockClocks()
        Lg.i(TAG, "stage-v2-restore reason=$reason clocks=$restored")
    }

    internal fun onV2CurtainShown() {
        cancelAllV2ClockTails()
        for (layer in mounted.values.toList()) layer.bindCurtainCovered(true)
    }

    /**
     * V2 收幕：清静止判重并按面补一帧静态世界。
     *
     * 幕布期照片世界由幕布独画（见 [v2PhotoCurtainActive]），静态层可能停在边前状态；
     * 不补这一帧，幕布撤掉后会露出旧画面。
     */
    fun onV2CurtainHidden(reason: String, edge: TransitionEdge? = null, edgeMs: Long = 0L) {
        var redrawn = 0
        cancelAllV2ClockTails()
        if (edge != null) {
            v2SettledState = if (edge.to == SceneState.AOD) SceneState.AOD else SceneState.LOCK
        }
        for (layer in mounted.values.toList()) {
            layer.bindCurtainCovered(false)
            lastPumpNanos.remove(layer)
            settledLayers.remove(layer)
            doneEdges.remove(layer)
            // 旧链的换宿主持握面只在等旧泵起播时有意义；V2 收幕必须按边终点交回，否则静态层一直画上一态
            val wasHeld = layer.heldSurface != null
            if (wasHeld) clearHeldSurface(layer)
            if (reason == "bouncer") continue
            if (!wasHeld && staticState(layer) != SceneState.AOD) continue
            applyStatic(layer)
            redrawn++
            if (edge != null && edgeMs > 0L && AodClockEntry.entering(edge)) {
                startV2ClockTail(layer, edge, edgeMs)
            }
        }
        Lg.i(TAG, "stage-v2-restage reason=$reason layers=$redrawn")
    }

    /** V2 幕布正在画照片世界：静态链不得再用不同输入重画同一个渲染器。 */
    private fun v2PhotoCurtainActive(): Boolean =
        worldSpec()?.photo != null &&
            com.coloros16.liquidglass.hook.aod.v2.TransitionSignalBus.curtainShowing()

    /** 按记账还原全部被压的锁屏钟再清账：当前视图找不到时也不能把 alpha 留在 0。 */
    private fun restoreHiddenLockClocks(): Int {
        var restored = 0
        for ((clock, origin) in hiddenLockClocks) {
            if (clock.alpha == 0f) {
                clock.alpha = origin
                restored++
            }
        }
        hiddenLockClocks.clear()
        return restored
    }

    private fun hideLockClock(clock: View): Boolean {
        if (clock.alpha == 0f) return false
        hiddenLockClocks.putIfAbsent(clock, clock.alpha)
        clock.alpha = 0f
        // 系统每帧把锁屏钟淡回可见，这里每帧重压；日志必须节流
        logThrottled("stage-lockclock-hidden", "origin=${hiddenLockClocks[clock]}")
        return true
    }

    /**
     * 系统进 AOD 定态会把锁屏钟重新淡回可见（原厂 AOD 的钟就是这颗）。
     * 挂在绘制前回调上就地压回：只在树真要绘制时才跑，系统一露头即清零，
     * 不占常驻线程也不起定时器；换实例时按 id 重新取。
     */
    private fun installLockClockGuard(layer: AodTransitionLayer, stage: ViewGroup) {
        val observer = stage.viewTreeObserver
        val previous = lockClockGuards[layer]
        if (previous != null && previous.stage === stage && previous.observer === observer) return
        removeLockClockGuard(layer)
        var target: View? = null
        val listener = ViewTreeObserver.OnPreDrawListener {
            val host = stage.takeIf {
                it.isAttachedToWindow && layer.parent != null && lockClockGuards[layer]?.stage === it
            }
            // 自绘钟已撤的同一趟绘制里必须放行：分发中的监听删了也会被调，
            // 不按在场判断就会多压一帧，交回系统时闪一下空屏。
            if (host != null && layer.selfClockBound) {
                val clock = target?.takeIf { it.isAttachedToWindow } ?: findLockClock(host)
                if (clock != null) {
                    target = clock
                    hideLockClock(clock)
                }
            }
            true
        }
        observer.addOnPreDrawListener(listener)
        lockClockGuards[layer] = LockClockGuard(observer, listener, stage)
    }

    private fun removeLockClockGuard(layer: AodTransitionLayer) {
        val guard = lockClockGuards.remove(layer) ?: return
        runCatching { guard.observer.removeOnPreDrawListener(guard.listener) }
    }

    private class LockClockGuard(
        val observer: ViewTreeObserver,
        val listener: ViewTreeObserver.OnPreDrawListener,
        val stage: ViewGroup? = null,
    )

    /**
     * 息屏落位后一次性转储窗口根与父容器的直接子视图序。
     *
     * 我方层在屏上不出像素时，只能靠 z 序判断是被哪个不透明兄弟压住；只在落位后打一次。
     */
    private fun dumpAodTree(layer: AodTransitionLayer, reason: String) {
        if (aodTreeDumped) return
        aodTreeDumped = true
        val root = layer.rootView as? ViewGroup
        if (root == null) {
            Lg.i(TAG, "stage-tree-dump reason=$reason root=null att=${layer.isAttachedToWindow}")
            return
        }
        Lg.i(TAG, "stage-tree-dump reason=$reason root=${root.javaClass.simpleName} n=${root.childCount}${dumpChildren(root, layer)}")
        val parent = layer.parent as? ViewGroup
        if (parent != null && parent !== root) {
            Lg.i(TAG, "stage-tree-dump-parent parent=${parent.javaClass.simpleName} n=${parent.childCount}${dumpChildren(parent, layer)}")
        }
        val roots = findSystemAodRoots(layer)
        val sb = StringBuilder("stage-tree-dump-aodroots n=${roots.size}")
        for (r in roots) {
            sb.append(" | ").append(r.javaClass.simpleName).append('#').append(entryName(r))
                .append(" n=").append(r.childCount).append(" a=").append("%.2f".format(r.alpha))
            for (i in 0 until r.childCount) {
                val c = r.getChildAt(i) ?: continue
                sb.append(" [").append(i).append(':').append(c.javaClass.simpleName)
                    .append('#').append(entryName(c)).append(" a=").append("%.2f".format(c.alpha))
                    .append(" v=").append(c.visibility).append(']')
            }
        }
        Lg.i(TAG, sb.toString())
    }

    private fun dumpChildren(parent: ViewGroup, layer: View): String {
        val sb = StringBuilder()
        for (i in 0 until parent.childCount) {
            val c = parent.getChildAt(i) ?: continue
            sb.append(" | ").append(i).append(':').append(c.javaClass.simpleName)
                .append('#').append(entryName(c))
                .append(" a=").append("%.2f".format(c.alpha))
                .append(" v=").append(c.visibility)
                .append(" s=").append(if (c.isShown) 1 else 0)
                .append(" lg=").append(if (c === layer) 1 else 0)
        }
        return sb.toString()
    }

    private fun entryName(view: View): String =
        runCatching { view.context.resources.getResourceEntryName(view.id) }.getOrNull() ?: "-"

    /** 息屏根只按 id 取：类名在 C15/C16 间可能换包，id 是两边都有的锚点。 */
    private fun findSystemAodRoots(layer: AodTransitionLayer): List<ViewGroup> {
        val rootId = id(ID_AOD_ROOT)
        if (rootId == 0) return emptyList()
        val tree = layer.rootView ?: (layer.parent as? View) ?: return emptyList()
        val out = ArrayList<ViewGroup>(2)
        collectViewsWithId(tree, rootId, out, 0)
        return out
    }

    private fun collectViewsWithId(view: View, rootId: Int, out: MutableList<ViewGroup>, depth: Int) {
        if (depth > MAX_CLOCK_DEPTH) return
        if (view is ViewGroup) {
            if (view.id == rootId) out.add(view)
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i) ?: continue
                collectViewsWithId(child, rootId, out, depth + 1)
            }
        }
    }

    /** 隐系统内容用 alpha 归零而非 INVISIBLE：子视图仍会失效，息屏根的屏幕状态请求才不断。 */
    private fun hideSystemAodChildren(root: ViewGroup, layer: View) {
        var hidden = 0
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i) ?: continue
            if (child === layer || child.tag == LAYER_TAG) continue
            if (child.alpha == 0f) continue
            systemAodAlpha.putIfAbsent(child, child.alpha)
            child.alpha = 0f
            hidden++
        }
        // 系统每帧都会把内容 alpha 复位，这里每帧重压一次；日志必须节流，否则静止期刷屏
        if (hidden > 0) {
            logThrottled("stage-aod-content-hidden", "n=$hidden total=${root.childCount}")
        }
    }

    /**
     * 息屏根整棵树压零：自带不透明黑底（aod_off_layout 背景 #ff000000），只隐子视图挡不住这层底。
     *
     * 整根 alpha 归零连同现时与以后 inflate 的子内容一起让位，我方层才不会被黑底盖住。
     */
    private fun hideSystemAodRoot(root: View) {
        if (root.alpha == 0f) return
        systemAodAlpha.putIfAbsent(root, root.alpha)
        root.alpha = 0f
        logThrottled("stage-aod-root-hidden", "cls=${root.javaClass.simpleName} origin=${systemAodAlpha[root]}")
    }

    /** 系统进息屏定态会把根 alpha 复位（setVisibility(0) 里 setAlpha(1)），绘制前就地重压。 */
    private fun installAodRootGuard(layer: AodTransitionLayer) {
        if (aodRootGuards.containsKey(layer)) return
        val anchor = layer.parent as? ViewGroup ?: layer
        val observer = anchor.viewTreeObserver
        val listener = ViewTreeObserver.OnPreDrawListener {
            val roots = systemAodRoots[layer]
            if (roots != null && layer.paintsPixels) {
                for (r in roots) {
                    if (r.isAttachedToWindow && r.alpha != 0f) {
                        // 复用首压那条日志会被节流吞掉，复位重压必须单独留痕：偶发亮帧就是这一帧露的。
                        logThrottled(
                            "stage-aod-root-rehide",
                            "cls=${r.javaClass.simpleName} alpha=${r.alpha} vis=${r.visibility}",
                        )
                        hideSystemAodRoot(r)
                    }
                }
            }
            true
        }
        observer.addOnPreDrawListener(listener)
        aodRootGuards[layer] = LockClockGuard(observer, listener)
    }

    private fun removeAodRootGuard(layer: AodTransitionLayer) {
        val guard = aodRootGuards.remove(layer) ?: return
        runCatching { guard.observer.removeOnPreDrawListener(guard.listener) }
    }

    private fun restoreSystemAodChildren(root: ViewGroup) {
        var restored = 0
        val rootOrigin = systemAodAlpha.remove(root)
        if (rootOrigin != null && root.alpha != rootOrigin) {
            root.alpha = rootOrigin
            restored++
        }
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i) ?: continue
            val origin = systemAodAlpha.remove(child) ?: continue
            if (child.alpha != origin) child.alpha = origin
            restored++
        }
        if (restored > 0) {
            Lg.i(TAG, "stage-aod-content-restored n=$restored total=${root.childCount}")
        }
    }

    /**
     * 时钟 miss 的可裁决诊断：扫全树（不限深度）报候选 id 是否存在、时钟类名是否出现、树规模。
     *
     * 只在 miss 时按需算一次并由调用方节流，不进逐帧热路径。
     */
    private fun clockMissDiag(stage: ViewGroup, surface: EditSurface): String {
        val root = (stage.rootView as? ViewGroup) ?: stage
        val scan = ClockTreeScan()
        scan.walk(root, 0)
        val idHits = StringBuilder()
        for (name in AodStageAnchors.AOD_CLOCK_IDS) {
            val rid = id(name)
            if (rid == 0) continue
            val v = runCatching { root.findViewById<View>(rid) }.getOrNull() ?: continue
            idHits.append(name).append('=').append(v.width).append('x').append(v.height)
            idHits.append('@').append(scan.depthOf(v)).append(' ')
        }
        return "root=${root.javaClass.simpleName} nodes=${scan.nodes} maxDepth=${scan.maxDepth} " +
            "clockClassHits=${scan.clockHits} anyClockHits=${scan.anyClockHits} " +
            "deepClockHits=${scan.deepClockHits} " +
            "idPresent=[${idHits.toString().trim()}] " +
            "clockClasses=[${scan.clockClassSummary()}] surface=$surface"
    }

    /** 一次性全树扫描：统计规模、时钟类名命中与深度，供 miss 诊断裁决三种可能。 */
    private class ClockTreeScan {
        var nodes = 0
        var maxDepth = 0
        var clockHits = 0
        var anyClockHits = 0
        var deepClockHits = 0
        private val depths = HashMap<Int, Int>()
        private val clockClasses = LinkedHashMap<String, ClockClassHit>()

        fun walk(group: ViewGroup, depth: Int) {
            if (depth > SCAN_MAX_DEPTH) return
            if (depth > maxDepth) maxDepth = depth
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i) ?: continue
                nodes++
                depths[System.identityHashCode(child)] = depth + 1
                val name = child.javaClass.name
                if (name.contains("Clock") || name.contains("clock")) {
                    anyClockHits++
                    val key = child.javaClass.simpleName
                    val hit = clockClasses[key]
                    if (hit == null) {
                        clockClasses[key] = ClockClassHit(
                            1, depth + 1, child.width, child.height, child.isShown,
                        )
                    } else {
                        hit.count++
                    }
                }
                if (name.endsWith(CLASS_AOD_CLOCK_SUFFIX) ||
                    name.endsWith(AodStageAnchors.SUFFIX_AOD_CLOCK_INNER)
                ) {
                    clockHits++
                    if (depth + 1 > MAX_CLOCK_DEPTH) deepClockHits++
                }
                if (child is ViewGroup) walk(child, depth + 1)
            }
        }

        /** 类名直方图：条数多的在前，带首次命中的深度与尺寸，用于辨认真正的时钟视图。 */
        fun clockClassSummary(limit: Int = 8): String =
            clockClasses.entries
                .sortedByDescending { it.value.count }
                .take(limit)
                .joinToString(" ") { (name, hit) ->
                    "$name x${hit.count} d${hit.depth} ${hit.w}x${hit.h} ${if (hit.shown) "shown" else "hidden"}"
                }

        fun depthOf(view: View): Int = depths[System.identityHashCode(view)] ?: -1

        private class ClockClassHit(
            var count: Int,
            val depth: Int,
            val w: Int,
            val h: Int,
            val shown: Boolean,
        )
    }

    /**
     * 安全门：只有会被本层盖住的安全界面（密码键盘 / 生物识别提示）才撤效果。
     *
     * 锁屏舞台挂在 bouncer 容器的插入位（层在 bouncer 之下），此时密码盘画在层之上，
     * 我们盖不住它，没有理由把整条转场撤掉；AOD 舞台或层级不可比时才按老逻辑撤。
     */
    private fun secureInputUnderLayer(layer: AodTransitionLayer): Boolean {
        val root = (layer.rootView as? ViewGroup) ?: return false
        for (suffix in SECURE_SUFFIXES) {
            val v = findByClassSuffix(root, suffix, depth = 0) ?: continue
            if (!v.isShown || v.alpha <= 0.01f) continue
            if (!AodStageAnchors.isSecureInput(v.javaClass.name)) continue
            val above = drawsAbove(v, layer)
            logThrottled(
                "stage-secure-z",
                "安全界面 ${v.javaClass.simpleName} above=$above layerAtt=${layer.isAttachedToWindow} " +
                    "layerParent=${layer.parent?.javaClass?.simpleName} root=${layer.rootView?.javaClass?.simpleName} " +
                    "hint=${zOrderHint(v, layer)}",
            )
            if (above) continue
            return true
        }
        return false
    }

    /** 同一窗口内按「高度 Z → 子序号」判 a 是否画在 b 之上；不同窗口或同节点一律返回 false。 */
    private fun drawsAbove(a: View, b: View): Boolean {
        if (a === b) return false
        val pa = ancestorsOf(a)
        val pb = ancestorsOf(b)
        if (pa.isEmpty() || pb.isEmpty() || pa.first() !== pb.first()) return false
        var i = 0
        while (i < pa.size && i < pb.size && pa[i] === pb[i]) i++
        if (i >= pa.size || i >= pb.size) return false
        val parent = pa[i].parent as? ViewGroup ?: return false
        val za = pa[i].elevation + pa[i].translationZ
        val zb = pb[i].elevation + pb[i].translationZ
        if (za != zb) return za > zb
        return parent.indexOfChild(pa[i]) > parent.indexOfChild(pb[i])
    }

    /** 层级判定的取证摘要：分歧处两侧的类名、子序号与高度 Z。 */
    private fun zOrderHint(a: View, b: View): String {
        val pa = ancestorsOf(a)
        val pb = ancestorsOf(b)
        if (pa.isEmpty() || pb.isEmpty()) return "chain-empty"
        if (pa.first() !== pb.first()) {
            return "root=${pa.first()?.javaClass?.simpleName}/${pb.first()?.javaClass?.simpleName}"
        }
        var i = 0
        while (i < pa.size && i < pb.size && pa[i] === pb[i]) i++
        if (i >= pa.size || i >= pb.size) return "nested"
        val p = pa[i].parent as? ViewGroup ?: return "noparent"
        return "a=${pa[i].javaClass.simpleName}#${p.indexOfChild(pa[i])}z=${pa[i].elevation + pa[i].translationZ} " +
            "b=${pb[i].javaClass.simpleName}#${p.indexOfChild(pb[i])}z=${pb[i].elevation + pb[i].translationZ} " +
            "p=${p.javaClass.simpleName} n=${p.childCount}"
    }

    /** 从根的子节点到该视图的祖先链（含自身）；根不可达时返回空。 */
    private fun ancestorsOf(v: View): List<View> {
        val out = ArrayList<View>(8)
        var cur: View? = v
        while (cur != null) {
            out.add(cur)
            cur = cur.parent as? View
        }
        out.reverse()
        return out
    }

    private fun id(name: String): Int {
        ids[name]?.let { return it }
        val ctx = Lg.processContext() ?: return 0
        val value = runCatching { ctx.resources.getIdentifier(name, "id", PKG_SYSTEMUI) }.getOrDefault(0)
        if (value != 0) {
            ids[name] = value
        } else {
            logThrottled("stage-id-miss", "id.$name 解析不到")
        }
        return value
    }

    private fun refreshGate(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (gateReadAt != 0L && now - gateReadAt < GATE_TTL_MS) return gateEnabled
        gateReadAt = now
        val a = api ?: return gateEnabled
        val prev = gateEnabled
        val prevScreen = screenShow
        val prevLock = lockShow
        gateEnabled = try {
            val prefs = Prefs.read(a)
            screenShow = prefs.getBoolean(Prefs.KEY_ALIVE_AOD_SCREEN, Prefs.DEFAULT_ALIVE_AOD_SCREEN)
            lockShow = prefs.getBoolean(Prefs.KEY_ALIVE_AOD_LOCK_SHOW, Prefs.DEFAULT_ALIVE_AOD_LOCK_SHOW)
            AodSurfaceGate.global(
                prefs.getBoolean(Prefs.KEY_MASTER, false),
                prefs.getBoolean(Prefs.KEY_ALIVE_AOD_HANDOFF, false),
            )
        } catch (t: Throwable) {
            logThrottled("stage-gate-read", "读键失败 ${t.javaClass.simpleName} 保持 $prev")
            screenShow = prevScreen
            lockShow = prevLock
            prev
        }
        if (prev != gateEnabled || prevScreen != screenShow || prevLock != lockShow) {
            Lg.i(TAG, "stage-gate global=$gateEnabled screen=$screenShow lock=$lockShow")
        }
        return gateEnabled
    }

    /** 该面是否接管：全局闸 ∧ 分面开关。读键走 [refreshGate] 的 TTL 缓存。 */
    private fun surfaceGate(surface: SceneState): Boolean {
        refreshGate()
        return AodSurfaceGate.surface(gateEnabled, surface, screenShow, lockShow)
    }

    /** 自绘层所属面：息屏根布局 = AOD，其余（窗口根）= LOCK。 */
    private fun surfaceStateOf(layer: AodTransitionLayer): SceneState = hostSurface(layer)
}
