package com.coloros16.liquidglass.hook.aod.v2

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.BouncerEdgePolicy
import com.coloros16.liquidglass.engine.ContentLayerConfig
import com.coloros16.liquidglass.engine.EdgeAction
import com.coloros16.liquidglass.engine.EdgeArbitrator
import com.coloros16.liquidglass.engine.MaskLayerConfig
import com.coloros16.liquidglass.engine.SailLensMotion
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.ScreenMetrics
import com.coloros16.liquidglass.engine.SeamProfilePolicy
import com.coloros16.liquidglass.engine.SelfDrivenTimeline
import com.coloros16.liquidglass.engine.StageOverlayFadePolicy
import com.coloros16.liquidglass.engine.StageRenderSnapshot
import com.coloros16.liquidglass.engine.StageSnapshotEvaluator
import com.coloros16.liquidglass.engine.WallpaperZoomSettle
import com.coloros16.liquidglass.engine.StyleCapabilities
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.TransitionEvaluator
import com.coloros16.liquidglass.engine.TransitionParams
import com.coloros16.liquidglass.engine.TransitionProfile
import com.coloros16.liquidglass.engine.from
import com.coloros16.liquidglass.engine.to
import com.coloros16.liquidglass.hook.aod.AodStageHook
import com.coloros16.liquidglass.hook.aod.AodWorldLayer
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.ui.aod.AodSceneCatalog
import com.coloros16.liquidglass.ui.aod.AodStyleCatalog
import io.github.libxposed.api.XposedInterface

/**
 * 路线 B 舞台控制器：薄信号 → 仲裁 → 自驱时间轴 → 常驻幕布。
 *
 * 只处理动态边；静止态仍由既有静态渲染承载（G0-1 未定前的最保守分工）。
 * 开关关闭时本控制器不建窗、不出帧，旧链路原样工作。
 */
object AodStageV2Controller {

    private const val TAG = "LgStageV2"

    private val timeline = SelfDrivenTimeline { SystemClock.uptimeMillis() }
    private val arbitrator = EdgeArbitrator()
    private val fade = SailLensMotion.Fade()

    /** 每帧复用的渲染输入：预览与真机共用的字段定义，帧回调里禁止新建。 */
    private val snapshot = StageRenderSnapshot()
    private val params: TransitionParams get() = snapshot.params
    private val layers: SystemSceneMotion.Layers get() = snapshot.layers

    private var api: XposedInterface? = null
    private var host: PersistentCurtainHost? = null
    private var choreographer: Choreographer? = null
    private var callback: Choreographer.FrameCallback? = null
    @Volatile private var screenOn = true
    @Volatile private var bouncer = false
    @Volatile private var curtainShowing = false
    private var renderEdge: TransitionEdge? = null

    /** 边已到 1.0、等下一帧把落位帧画出来再收幕。 */
    private var pendingSettle: TransitionEdge? = null
    private var styleId: String = Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
    private var screen = ScreenMetrics(1080f, 2400f, 3f)

    /** 每帧复用的渲染输入：预览与真机共用的字段定义，帧回调里禁止新建。 */
    private var lastLogT = -1f
    private var screenReceiver: BroadcastReceiver? = null
    private var handler: Handler? = null

    private val capabilities = StyleCapabilities(sceneContinuous = false, mask = true, crossfade = true)

    private val evaluator = TransitionEvaluator(
        defaultProfile = TransitionProfile(
            mask = MaskLayerConfig(enabled = true),
            content = ContentLayerConfig(),
        ),
    ).apply {
        for (edge in TransitionEdge.values()) {
            val profile = TransitionProfile(
                mask = MaskLayerConfig(enabled = true),
                content = ContentLayerConfig(),
            )
            SeamProfilePolicy.apply(edge, profile)
            setProfile(edge, profile)
        }
    }

    fun install(api: XposedInterface, classLoader: ClassLoader) {
        this.api = api
        TransitionSignalBus.install(api)
        registerScreenReceiver()
    }

    /** 幕布是否正在显示：静态链据此避免与幕布抢同一个照片渲染器。 */
    fun isCurtainShowing(): Boolean = curtainShowing

    /** 边沿入口；返回 true = 本控制器接管，调用方不得再走旧链路。 */
    fun onEdge(edge: TransitionEdge?, source: String): Boolean {
        if (!TransitionSignalBus.gateOpen()) return false
        return runOnMain {
            if (edge == null) {
                onEdgeEnd("system-null")
                return@runOnMain
            }
            if (bouncer) {
                if (!BouncerEdgePolicy.acceptWhileBouncer(edge)) {
                    Lg.i(TAG, "v2-signal drop=bouncer edge=$edge src=$source")
                    return@runOnMain
                }
                // 解锁边说明认证已通过、密码盘正在退场；以边为准收掉让位，否则这条边会被永久丢弃
                bouncer = false
                AodStageHook.onBouncerChanged(false)
                Lg.i(TAG, "v2-signal resume=bouncer edge=$edge src=$source")
            }
            val now = SystemClock.uptimeMillis()
            val decision = arbitrator.decide(timeline.activeEdge, timeline.t, timeline.playing, edge, now)
            Lg.i(
                TAG,
                "v2-signal src=$source edge=$edge from=${edge.from} to=${edge.to} " +
                    "active=${timeline.activeEdge} t=${"%.3f".format(timeline.t)}",
            )
            Lg.i(
                TAG,
                "v2-arb action=${decision.action} reason=${decision.reason} active=${timeline.activeEdge} " +
                    "next=$edge fromT=${"%.3f".format(decision.startT)}",
            )
            if (decision.action == EdgeAction.IGNORE) return@runOnMain
            pendingSettle = null
            val duration = SystemSceneMotion.durationOf(edge)
            styleId = currentStyleId()
            screen = currentScreen()
            renderEdge = edge
            lastLogT = -1f
            val playing = timeline.start(edge, duration, decision.startT)
            Lg.i(TAG, "v2-timeline start edge=$edge dur=${duration}ms t=${"%.3f".format(timeline.t)}")
            if (!playing) {
                settle(edge, "instant")
                return@runOnMain
            }
            if (!ensureHost()) {
                Lg.e(TAG, "v2-curtain unavailable edge=$edge")
                timeline.reset(edge.from)
                renderEdge = null
                return@runOnMain
            }
            val spec = runCatching { AodSceneCatalog.forStyle(styleId) }.getOrNull()
            val fullWallpaper = spec == null && styleId == AodStyleCatalog.ID_FULLSCREEN
            if (fullWallpaper || (spec != null && spec.superScene == null)) {
                AodWorldLayer.ensureWallpaper { host?.layer?.postInvalidate() }
                if (!fullWallpaper) AodWorldLayer.ensureSceneSky { host?.layer?.postInvalidate() }
            }
            render(edge, timeline.t)
            curtainShowing = host?.show() == true
            if (!curtainShowing) {
                timeline.reset(edge.from)
                renderEdge = null
                return@runOnMain
            }
            AodStageHook.onV2CurtainShown()
            Lg.i(TAG, "v2-curtain vis=VISIBLE reason=edge edge=$edge")
            armFrames()
        }
    }

    fun onScreen(on: Boolean) {
        if (screenOn == on) return
        screenOn = on
        Lg.i(TAG, "v2-screen on=$on edge=${timeline.activeEdge}")
    }

    /** 安全输入让位：瞬间收尾并隐窗，绝不遮挡密码盘。 */
    fun onBouncer(visible: Boolean) {
        if (bouncer == visible) return
        bouncer = visible
        if (!visible) return
        runOnMain {
            pendingSettle = null
            val edge = timeline.activeEdge
            if (edge != null) {
                timeline.finish()
                render(edge, 1f)
                if (edge.to != SceneState.AOD) {
                    AodStageHook.restoreSystemClocksForV2("bouncer")
                }
            }
            hideCurtain("bouncer", edge, timeline.durationMs)
            Lg.i(TAG, "v2-curtain vis=GONE reason=bouncer")
            stopFrames()
            renderEdge = null
        }
    }

    private fun onEdgeEnd(reason: String) {
        if (curtainShowing && (timeline.playing || pendingSettle != null)) {
            Lg.i(TAG, "v2-signal retain edge=$renderEdge reason=$reason")
            return
        }
        val edge = timeline.activeEdge
        if (edge == null) {
            hideCurtain("system-null", null, 0L)
            return
        }
        timeline.finish()
        render(edge, 1f)
        settle(edge, reason)
    }

    private fun settle(edge: TransitionEdge, reason: String) {
        pendingSettle = null
        Lg.i(TAG, "v2-timeline end edge=$edge reason=$reason state=${timeline.currentState}")
        if (edge.to != SceneState.AOD) AodStageHook.restoreSystemClocksForV2("settle:$reason")
        hideCurtain(reason, edge, timeline.durationMs)
        Lg.i(TAG, "v2-curtain vis=GONE reason=settle edge=$edge")
        stopFrames()
        renderEdge = null
    }

    /** 撤幕：撤掉后立刻让静态链补一帧息屏世界，避免幕布消失时露出旧画面。 */
    private fun hideCurtain(reason: String, edge: TransitionEdge?, edgeMs: Long) {
        host?.hide()
        if (!curtainShowing) return
        curtainShowing = false
        AodStageHook.onV2CurtainHidden(reason, edge, edgeMs)
    }

    private fun ensureHost(): Boolean {
        host?.let { return it.ensure() }
        val ctx = Lg.processContext() ?: return false
        val created = PersistentCurtainHost(ctx)
        if (!created.ensure()) return false
        host = created
        return true
    }

    private fun armFrames() {
        val choreo = choreographer ?: runCatching { Choreographer.getInstance() }.getOrNull() ?: run {
            Lg.e(TAG, "v2-frame 无 Choreographer，退回静止画面")
            timeline.activeEdge?.let { edge ->
                timeline.finish()
                settle(edge, "no-frame")
            }
            return
        }
        choreographer = choreo
        val cb = callback ?: Choreographer.FrameCallback { frame(it) }.also { callback = it }
        choreo.removeFrameCallback(cb)
        choreo.postFrameCallback(cb)
    }

    private fun stopFrames() {
        val cb = callback ?: return
        choreographer?.removeFrameCallback(cb)
    }

    private fun frame(frameTimeNanos: Long) {
        // 落位帧先上屏一帧再收幕：t=1 的目标帧是动画终点，不画出来会直接跳到静态态。
        pendingSettle?.let { edge ->
            pendingSettle = null
            settle(edge, "done")
            return
        }
        val edge = timeline.activeEdge ?: run {
            renderEdge?.let { settle(it, "frame-end") }
            return
        }
        val playing = timeline.step(SystemClock.uptimeMillis())
        render(edge, timeline.t)
        val t = timeline.t
        if (lastLogT < 0f || (t >= 0.5f && lastLogT < 0.5f) || !playing) {
            lastLogT = t
            Lg.i(TAG, "v2-timeline edge=$edge t=${"%.3f".format(t)} dur=${timeline.durationMs}ms")
        }
        if (!playing) pendingSettle = edge
        choreographer?.postFrameCallback(callback ?: return)
    }

    private fun render(edge: TransitionEdge, t: Float) {
        val layer = host?.layer ?: return
        SystemSceneMotion.sample(edge, t, layers)
        evaluator.evaluate(edge, t, screen, capabilities, capabilities, params, null)
        SeamProfilePolicy.opaqueSlide(evaluator.profileOf(edge).content, params)
        layer.surface = edge.to
        // 边内采样恒 1.1，落位/起手要收系统真值 1.0：与预览、旧链同一件补间，否则 V2 底图几何不同。
        val wallpaperZoom = WallpaperZoomSettle.edgeZoom(edge, t, layers.wallpaperScale)
        StageSnapshotEvaluator.fillWorld(
            snapshot, styleId, edge.to, edge, t, layers,
            StageOverlayFadePolicy.alpha(edge, t, layers.homeAlpha), wallpaperZoom,
        )
        AodStageHook.applyV2World(layer, edge, t, snapshot)
        AodStageHook.applyV2Clock(layer, edge, t, layers.aodClockScale, snapshot)
        layer.bindContentAlpha(snapshot.contentAlpha)
        AodStageHook.applyV2Effect(layer, edge, t, wallpaperZoom)
        layer.bind(params, layers, playing = true)
    }

    private fun currentStyleId(): String {
        val a = api ?: return Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
        return try {
            val p = Prefs.read(a)
            if (!p.getBoolean(Prefs.KEY_ALIVE_AOD_STYLE, Prefs.DEFAULT_ALIVE_AOD_STYLE)) {
                Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
            } else {
                p.getString(Prefs.KEY_ALIVE_AOD_STYLE_ID, Prefs.DEFAULT_ALIVE_AOD_STYLE_ID)
                    ?: Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
            }
        } catch (t: Throwable) {
            Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
        }
    }

    private fun currentScreen(): ScreenMetrics {
        val dm = Lg.processContext()?.resources?.displayMetrics ?: return screen
        val w = dm.widthPixels.toFloat().takeIf { it > 0f } ?: return screen
        val h = dm.heightPixels.toFloat().takeIf { it > 0f } ?: return screen
        return ScreenMetrics(w, h, dm.density.takeIf { it > 0f } ?: 3f)
    }

    private fun runOnMain(block: () -> Unit): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try {
                block()
            } catch (t: Throwable) {
                Lg.e(TAG, "v2-main-err ${t.javaClass.simpleName}: ${t.message}", t)
            }
            return true
        }
        val looper = runCatching { Looper.getMainLooper() }.getOrNull() ?: return false
        val h = handler ?: Handler(looper).also { handler = it }
        return h.post {
            try {
                block()
            } catch (t: Throwable) {
                Lg.e(TAG, "v2-main-err ${t.javaClass.simpleName}: ${t.message}", t)
            }
        }
    }

    private fun registerScreenReceiver() {
        val ctx = Lg.processContext()?.applicationContext ?: run {
            Lg.i(TAG, "v2-screen 进程 context 为空，屏幕事件未挂")
            return
        }
        unregisterScreenReceiver()
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (screenReceiver !== this) {
                        runCatching { ctx.unregisterReceiver(this) }
                        return
                    }
                    when (intent?.action) {
                        Intent.ACTION_SCREEN_ON -> onScreen(true)
                        Intent.ACTION_SCREEN_OFF -> onScreen(false)
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                ctx.registerReceiver(receiver, filter)
            }
            screenReceiver = receiver
            Lg.i(TAG, "v2-screen 已挂")
        } catch (t: Throwable) {
            Lg.e(TAG, "v2-screen 注册失败 ${t.javaClass.simpleName}: ${t.message}", t)
        }
    }

    private fun unregisterScreenReceiver() {
        val receiver = screenReceiver ?: return
        screenReceiver = null
        runCatching { Lg.processContext()?.applicationContext?.unregisterReceiver(receiver) }
    }
}
