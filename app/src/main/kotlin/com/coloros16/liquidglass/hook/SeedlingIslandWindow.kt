package com.coloros16.liquidglass.hook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.WindowManager
import com.coloros16.liquidglass.engine.SeedlingAction
import com.coloros16.liquidglass.engine.SeedlingActivity
import com.coloros16.liquidglass.engine.SeedlingAlertPolicy
import com.coloros16.liquidglass.engine.SeedlingAnimType
import com.coloros16.liquidglass.engine.SeedlingAutoCollapse
import com.coloros16.liquidglass.engine.SeedlingCapsuleWidth
import com.coloros16.liquidglass.ui.SeedlingCapsulePainter
import com.coloros16.liquidglass.sf.SfGlassChannel
import com.coloros16.liquidglass.engine.SeedlingCardModePolicy
import com.coloros16.liquidglass.engine.SeedlingExpandedLayout
import com.coloros16.liquidglass.engine.SeedlingCardReveal
import com.coloros16.liquidglass.engine.SeedlingCardSwitch
import com.coloros16.liquidglass.engine.SeedlingIslandMotion
import com.coloros16.liquidglass.engine.SeedlingCapsuleStyle
import com.coloros16.liquidglass.engine.SeedlingCardTransform
import com.coloros16.liquidglass.engine.SeedlingCrossfade
import com.coloros16.liquidglass.engine.SeedlingCutoutGeometry
import com.coloros16.liquidglass.engine.SeedlingDemoCards
import com.coloros16.liquidglass.engine.SeedlingDisplayRules
import com.coloros16.liquidglass.engine.SeedlingElement
import com.coloros16.liquidglass.engine.SeedlingExpiry
import com.coloros16.liquidglass.engine.SeedlingGesturePolicy
import com.coloros16.liquidglass.engine.SeedlingIdleHide
import com.coloros16.liquidglass.engine.SeedlingKind
import com.coloros16.liquidglass.engine.SeedlingLaneScroll
import com.coloros16.liquidglass.engine.SeedlingLayout
import com.coloros16.liquidglass.engine.SeedlingLayoutParams
import com.coloros16.liquidglass.engine.SeedlingOpenSourcePolicy
import com.coloros16.liquidglass.engine.SeedlingRectSpring
import com.coloros16.liquidglass.engine.SeedlingScheduler
import com.coloros16.liquidglass.engine.SeedlingShake
import com.coloros16.liquidglass.engine.SeedlingSpring
import com.coloros16.liquidglass.engine.SeedlingTakeoverMotion
import com.coloros16.liquidglass.engine.SeedlingTimerText
import com.coloros16.liquidglass.engine.SeedlingTouchTransform
import com.coloros16.liquidglass.engine.SeedlingTransitionEvent
import com.coloros16.liquidglass.engine.SeedlingTransitionGate
import com.coloros16.liquidglass.engine.SeedlingWaveform
import com.coloros16.liquidglass.log.Lg
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/** 流体云接管独立窗口渲染器与物理弹簧动画调度中心。 */
object SeedlingIslandWindow {

    private const val TAG = "LiquidGlass"
    private const val THROTTLE_MS = 2000L
    private const val WINDOW_TYPE = 2017
    private const val WINDOW_TITLE = "LgIsland"
    private const val TICK_INTERVAL_MS = 250L
    private const val MILESTONE_SWEEP_MS = 1200L
    private const val CARD_SWITCH_MS = SeedlingCardSwitch.DURATION_MS
    private const val POP_IN_DAMPING = 0.78f

    private val throttleAt = ConcurrentHashMap<String, Long>()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var windowManager: WindowManager? = null

    @Volatile
    private var islandView: IslandView? = null

    @Volatile
    private var layoutParams: WindowManager.LayoutParams? = null

    @Volatile
    private var attached = false

    @Volatile
    private var density = 3f

    @Volatile
    private var screenW = 1440

    private var params = SeedlingLayoutParams()

    @Volatile
    private var morphU = 0f

    /** 是否暂停面板下拉收起检测。 */
    @Volatile
    var s6Disabled = false

    /** 当前主岛活动。 */
    @Volatile
    var activity: SeedlingActivity? = null
        private set

    private val scheduler = SeedlingScheduler()
    private val ownership = com.coloros16.liquidglass.engine.SeedlingNativeOwnership()
    @Volatile var systemOwnsIsland = false
        private set

    private fun syncOwnership(current: SeedlingActivity?) {
        val next = ownership.useNative(current)
        if (systemOwnsIsland == next) return
        systemOwnsIsland = next
        islandView?.let { view ->
            view.visibility = if (next) View.INVISIBLE else View.VISIBLE
            if (view.isAttachedToWindow) forceTouchRegionRefresh(view)
        }
        SeedlingTakeoverHook.redrawOriginal()
        Lg.i(TAG, "seedling-island: native owner=$next")
    }

    internal fun updateOwnership(change: com.coloros16.liquidglass.engine.SeedlingNativeOwnership.() -> Unit) {
        if (Looper.myLooper() != mainHandler.looper) {
            mainHandler.post { updateOwnership(change) }
            return
        }
        ownership.change()
        syncOwnership(activity)
    }

    @Volatile
    private var stackCandidates: List<SeedlingActivity> = emptyList()

    /** 真正排队的活动数（不含主卡与左右副岛）；堆叠提示只该由它驱动。 */
    private var stackQueuedCount: Int = 0

    @Volatile
    private var milestoneShownAtMs = 0L

    private val autoCollapse = SeedlingAutoCollapse()
    private var autoCollapseHoldTemp = false
    private var pendingAlert: Runnable? = null

    private fun cancelPendingAlert() {
        pendingAlert?.let { mainHandler.removeCallbacks(it) }
        pendingAlert = null
    }

    private val autoCollapseRunnable = Runnable {
        autoCollapse.cancel()
        logThrottled("island-autocollapse", "seedling-island: auto collapse fired")
        collapseToCapsule()
    }

    // 记录已隐藏活动的召回状态与挖孔周边热区
    private var recallArmed = false
    private var recallOnlyMode = false
    private var recallRect = RectF()

    private val idleHide = SeedlingIdleHide()
    private val idleHideRunnable = Runnable {
        if (idleHide.shouldHide(SystemClock.uptimeMillis())) {
            Lg.i(TAG, "seedling-island: idle hide fired")
            removeInternal()
        }
    }

    /** 统一物理弹簧状态组。 */
    private val rectSpring = SeedlingRectSpring()
    private var rectSpringInitialized = false
    private var rectWasActive = false
    private val morphSpring = SeedlingSpring(0f, 0f, 380f, 0.78f).apply { fineTune() }
    private val dragSpringX = SeedlingSpring(0f, 0f, 420f, 0.72f)
    private val dragSpringY = SeedlingSpring(0f, 0f, 420f, 0.72f)
    private val bodyAlphaSpring = SeedlingSpring(0f, 0f, 340f, 1.0f).apply { fineTune() }

    private var animRunning = false
    private var lastAnimFrameNs = 0L
    private var morphDirection = 0
    private var morphActiveToken = 0L
    private val transitionGate = SeedlingTransitionGate()
    private var targetCardHeaderPx = 0f

    private val shake = SeedlingShake()
    private var shakeActive = false
    private var shakeStartMs = 0L

    private var crossfade: SeedlingCrossfade? = null
    private var crossfadeStartMs = 0L
    private var crossfadeOldLabel = ""

    @Volatile
    private var laneEpochMs = 0L

    @Volatile
    private var cardWidthPx = 1000f

    @Volatile
    private var cutoutHole: SeedlingCutoutGeometry.Hole? = null

    private var lastForegroundPkg: String? = null

    private var tickScheduled = false
    private val tickRunnable = object : Runnable {
        override fun run() {
            tickScheduled = false
            val v = islandView ?: return
            if (!attached || !isIslandVisible()) return
            val act = activity ?: return
            if (needsSlowTick(act)) {
                v.invalidate()
                tickScheduled = true
                mainHandler.postDelayed(this, TICK_INTERVAL_MS)
            }
        }
    }

    private data class TargetRect(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
        val headerPx: Float,
        val wrapCutout: Boolean,
        val opCards: List<SeedlingActivity>,
    )

    /** 判断当前活动是否需要 250ms 节流走时刷新。 */
    private fun needsSlowTick(act: SeedlingActivity): Boolean {
        val now = SystemClock.elapsedRealtime()
        return when (act.kind) {
            SeedlingKind.TIMER -> SeedlingTimerText.display(act, now).ticking
            SeedlingKind.RECORDING -> act.startedAtElapsedMs > 0L
            SeedlingKind.MEDIA -> act.expanded.playing && morphU > 0.3f
            else -> false
        }
    }

    /** 仅在可见且处于走时态时排一次 250ms 刷新。 */
    private fun scheduleTickIfNeeded() {
        val act = activity ?: return
        if (!attached || !isIslandVisible()) return
        if (!tickScheduled && needsSlowTick(act)) {
            tickScheduled = true
            mainHandler.postDelayed(tickRunnable, TICK_INTERVAL_MS)
        }
    }

    private fun cancelSlowTick() {
        if (tickScheduled) {
            mainHandler.removeCallbacks(tickRunnable)
            tickScheduled = false
        }
    }

    /** 配置矩形与形态弹簧的刚度、阻尼和超时。 */
    private fun configureSprings(customRectDamping: Float? = null, shrinking: Boolean = false) {
        val speed = SeedlingTakeoverHook.takeoverSpeed()
        val bounceDp = SeedlingTakeoverHook.takeoverBounceDp()
        val stiffness = SeedlingSpring.scaledStiffness(380f, speed, 1f)
        val rectDamping = SeedlingIslandMotion.damping(
            customRectDamping ?: SeedlingSpring.bounceDpToDamping(bounceDp), shrinking,
        )
        val timeout = SeedlingSpring.scaledTimeoutMs(speed)

        rectSpring.x.stiffness = stiffness
        rectSpring.y.stiffness = stiffness
        rectSpring.w.stiffness = stiffness
        rectSpring.h.stiffness = stiffness
        rectSpring.x.dampingRatio = rectDamping
        rectSpring.y.dampingRatio = rectDamping
        rectSpring.w.dampingRatio = rectDamping
        rectSpring.h.dampingRatio = rectDamping
        rectSpring.x.timeoutMs = timeout
        rectSpring.y.timeoutMs = timeout
        rectSpring.w.timeoutMs = timeout
        rectSpring.h.timeoutMs = timeout

        morphSpring.stiffness = stiffness
        morphSpring.dampingRatio = rectDamping
        morphSpring.timeoutMs = timeout
        bodyAlphaSpring.stiffness = SeedlingSpring.scaledStiffness(440f, speed, 1f)
        bodyAlphaSpring.timeoutMs = timeout

        val dragStiff = SeedlingSpring.scaledStiffness(420f, speed, 1f)
        dragSpringX.stiffness = dragStiff
        dragSpringY.stiffness = dragStiff
        dragSpringX.dampingRatio = rectDamping.coerceIn(0.55f, 0.85f)
        dragSpringY.dampingRatio = rectDamping.coerceIn(0.55f, 0.85f)
    }

    /** 启动单一 Choreographer 帧循环（已运行则幂等返回，跨线程自动切主线程）。 */
    private fun ensureAnimRunning() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { ensureAnimRunning() }
            return
        }
        if (animRunning || !attached || islandView == null) return
        animRunning = true
        lastAnimFrameNs = 0L
        Choreographer.getInstance().postFrameCallback(animCallback)
    }

    /** 单一 Choreographer 帧回调，统一推进全部弹簧与过渡通道。 */
    private val animCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!animRunning) return
            val v = islandView
            if (v == null || !attached) {
                animRunning = false
                lastAnimFrameNs = 0L
                return
            }
            val dtSec = if (lastAnimFrameNs == 0L) {
                1f / 60f
            } else {
                ((frameTimeNanos - lastAnimFrameNs) / 1_000_000_000f).coerceIn(0.001f, SeedlingSpring.MAX_FRAME_SEC)
            }
            lastAnimFrameNs = frameTimeNanos
            val nowMs = frameTimeNanos / 1_000_000L
            var anyActive = false

            val rectActive = rectSpring.advance(dtSec)
            v.islandLeftPx = rectSpring.x.value
            v.islandTop = rectSpring.y.value
            v.islandW = rectSpring.w.value.coerceAtLeast(1f)
            v.islandH = rectSpring.h.value.coerceAtLeast(1f)
            if (rectActive) {
                anyActive = true
                rectWasActive = true
            } else if (rectWasActive) {
                rectWasActive = false
                updateRecallRect(v)
                forceTouchRegionRefresh(v)
            }

            val morphActive = morphSpring.advance(dtSec)
            morphU = morphSpring.value.coerceIn(0f, 1f)
            v.morphU = morphU
            v.cardHeaderPx = targetCardHeaderPx * morphU
            if (morphActive) {
                anyActive = true
            } else if (morphDirection != 0) {
                val finishedDir = morphDirection
                morphU = if (finishedDir > 0) 1f else 0f
                v.morphU = morphU
                v.cardHeaderPx = targetCardHeaderPx * morphU
                val gateDone = transitionGate.complete(morphActiveToken)
                morphDirection = 0
                logThrottled(
                    "seedling-spring",
                    "seedling-spring: morph settled dir=$finishedDir finalU=$morphU gateDone=$gateDone",
                    120L,
                )
                if (gateDone) {
                    scheduler.expandedId = if (finishedDir > 0) activity?.id else null
                    if (finishedDir > 0 && activity != null) armAutoCollapse()
                }
                scheduleTickIfNeeded()
                updateRecallRect(v)
                forceTouchRegionRefresh(v)
            }

            val dragActiveX = dragSpringX.advance(dtSec)
            val dragActiveY = dragSpringY.advance(dtSec)
            v.dragOffsetX = dragSpringX.value
            v.dragOffsetY = dragSpringY.value
            if (dragActiveX || dragActiveY) anyActive = true

            val alphaActive = bodyAlphaSpring.advance(dtSec)
            val wasVisible = v.bodyAlpha > 0.01f
            v.bodyAlpha = bodyAlphaSpring.value.coerceIn(0f, 1f)
            if (!wasVisible && v.bodyAlpha > 0.01f) scheduleTickIfNeeded()
            if (alphaActive) {
                anyActive = true
            } else if (bodyAlphaSpring.target <= 0.01f && activity == null) {
                v.exitActivity = null
                if (recallArmed && scheduler.hiddenCount() > 0) {
                    enterRecallOnlyStandby(v)
                } else {
                    animRunning = false
                    lastAnimFrameNs = 0L
                    removeInternal()
                    return
                }
            }

            if (shakeActive) {
                val elapsed = (nowMs - shakeStartMs).coerceAtLeast(0L)
                v.shakeOffsetPx = shake.offsetAt(elapsed)
                if (shake.settled(elapsed)) {
                    shakeActive = false
                    v.shakeOffsetPx = 0f
                } else {
                    anyActive = true
                }
            }

            val cf = crossfade
            if (cf != null) {
                val s = cf.sample((nowMs - crossfadeStartMs).coerceAtLeast(0L))
                v.crossfadeFromAlpha = s.fromAlpha
                v.crossfadeToAlpha = s.toAlpha
                if (s.done) {
                    crossfade = null
                    v.crossfadeFromAlpha = 0f
                    v.crossfadeToAlpha = 1f
                } else {
                    anyActive = true
                }
            }

            val switchFrom = v.cardSwitchFrom
            if (switchFrom != null) {
                if (nowMs - v.cardSwitchStartMs >= CARD_SWITCH_MS) {
                    v.cardSwitchFrom = null
                    if (!rectActive && !morphActive) forceTouchRegionRefresh(v)
                } else {
                    anyActive = true
                }
            }

            if (milestoneShownAtMs > 0L) {
                val elapsed = nowMs - milestoneShownAtMs
                if (elapsed in 0..MILESTONE_SWEEP_MS) {
                    anyActive = true
                } else {
                    milestoneShownAtMs = 0L
                }
            }

            if (v.hasActiveSatelliteFade(nowMs) || v.advancePressFeedback(nowMs)) {
                anyActive = true
            }

            if (v.needsContinuousVisualFrame()) {
                anyActive = true
            }

            // 几何动画期让下一帧重算可触区域（轻量，仅请求布局）
            if (rectActive || morphActive) v.requestLayout()
            v.invalidate()
            if (anyActive) {
                Choreographer.getInstance().postFrameCallback(this)
            } else {
                animRunning = false
                lastAnimFrameNs = 0L
            }
        }
    }

    /** 打开活动来源应用。 */
    private fun openSourceApp(pkg: String?): Boolean {
        if (!SeedlingOpenSourcePolicy.launchablePackage(pkg)) return false
        val ctx = BlurDrawHook.resolveSystemUiContext() ?: Lg.processContext() ?: return false
        return try {
            val intent = ctx.packageManager.getLaunchIntentForPackage(pkg!!)
            if (intent == null) {
                Lg.i(TAG, "seedling-island: open source skipped, no launch intent pkg=$pkg")
                return false
            }
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            Lg.i(TAG, "seedling-island: open source pkg=$pkg")
            true
        } catch (t: Throwable) {
            Lg.w(TAG, "seedling-island: open source failed pkg=$pkg (${t.message})")
            false
        }
    }

    /** 打开活动对应的通知意图或来源应用。 */
    private fun openSourceForActivity(a: SeedlingActivity?): Boolean {
        val act = a ?: return false
        if (SeedlingNotifSource.ownsActivity(act.id)) {
            if (SeedlingNotifSource.openContentIntent(act.id)) return true
        }
        return openSourceApp(act.source)
    }

    /** 展示演示卡片组并触发展开。 */
    fun showDemoCards(names: List<String>, ctx: Context) {
        if (!SeedlingTakeoverHook.takeoverEnabled()) {
            logThrottled("island-demo-disabled", "seedling-island: demo requires takeover")
            return
        }
        val now = SystemClock.elapsedRealtime()
        val cards = names.mapNotNull { SeedlingDemoCards.create(it, now) }
        val main = cards.firstOrNull() ?: return
        scheduler.removeByIdPrefix("demo:")
        cards.forEach(scheduler::upsert)
        scheduler.compactSelectedId = main.id
        scheduler.expandedId = main.id
        onActivity(main, ctx)
        onTransitionEvent(SeedlingTransitionEvent(SeedlingAnimType.EXPAND_OUT, longArrayOf(), 430, false))
    }

    private fun applyDemoAction(activityId: String, actionId: String) {
        val demo = scheduler.get(activityId) ?: return
        val next = SeedlingDemoCards.act(demo, actionId, SystemClock.elapsedRealtime())
        if (next == null) removeActivityById(activityId)
        else onActivity(next, null)
    }

    private fun rescheduleIdleHide() {
        mainHandler.removeCallbacks(idleHideRunnable)
        idleHide.enabled = SeedlingTakeoverHook.takeoverIdleHide()
        val due = idleHide.dueInMs(SystemClock.uptimeMillis()) ?: return
        mainHandler.postDelayed(idleHideRunnable, due + 20L)
    }

    /** 接收活动更新或按来源撤除活动。 */
    fun onActivity(a: SeedlingActivity?, ctx: Context?, sourceTag: String = "demo") {
        if (Looper.myLooper() != mainHandler.looper) {
            mainHandler.post { onActivity(a, ctx, sourceTag) }
            return
        }
        val previousActivity = activity
        val prevId = previousActivity?.id
        val prevLabel = previousActivity?.compact?.label
        if (a != null) {
            if (a.expanded.milestone) {
                milestoneShownAtMs = SystemClock.uptimeMillis()
                ensureAnimRunning()
            }
            if ((a.expanded.milestone || a.priority >= 85) && morphU < 0.3f) startShake()
            if (scheduler.get(a.id) == null && (a.exclusive || a.priority >= 85 || a.expanded.milestone)) {
                scheduler.compactSelectedId = null
            }
            scheduler.upsert(a)
        } else {
            val prefix = when (sourceTag) {
                "media" -> "media:"
                "recording" -> "recording:"
                "notif" -> "notif:"
                "data" -> "seedling:"
                "status" -> "status:"
                else -> "demo:"
            }
            if (sourceTag == "data") ownership.clearTransit()
            val n = scheduler.removeByIdPrefix(prefix)
            logThrottled("island-source-remove", "seedling-island: source=$sourceTag removed n=$n")
        }
        val layout = relayout()
        activity = layout.main
        recallArmed = scheduler.hiddenCount() > 0
        idleHide.touch(SystemClock.uptimeMillis())
        rescheduleIdleHide()

        val newMain = layout.main
        if (newMain?.id != prevId) cancelPendingAlert()
        val emergedFromEmpty = prevId == null && newMain != null
        if (newMain != null && morphU < 0.3f) {
            if (emergedFromEmpty) {
                laneEpochMs = SystemClock.uptimeMillis()
            } else if (newMain.id != prevId) {
                laneEpochMs = SystemClock.uptimeMillis()
                previousActivity?.let { islandView?.beginCardSwitch(it, 1) }
            } else if (newMain.kind != SeedlingKind.TIMER && newMain.compact.label != prevLabel &&
                !SeedlingCapsuleStyle.shouldUse(newMain)
            ) {
                laneEpochMs = SystemClock.uptimeMillis()
                startContentCrossfade(prevLabel ?: "")
            }
        } else if (newMain != null && previousActivity != null && newMain.id != prevId) {
            islandView?.beginCardSwitch(previousActivity, 1)
        }
        // 面板展开时抑制自动展开，避免下拉通知栏被岛弹开打断；锁屏态 NotificationShade 常驻不算拉下面板
        if (SeedlingSceneGate.visibleNow() && a != null && newMain != null && newMain.id == a.id && morphU < 0.3f &&
            (!BlurDrawHook.isPanelExpanded() || BlurDrawHook.isKeyguardLockedForIsland()) &&
            SeedlingAlertPolicy.shouldAutoExpand(a, a.id != prevId, prevId)
        ) {
            Lg.i(TAG, "seedling-island: auto expand alert id=${a.id} kind=${a.kind}")
            cancelPendingAlert()
            val alertId = a.id
            val alert = Runnable {
                pendingAlert = null
                val visible = SeedlingSceneGate.visibleNow() && !systemOwnsIsland && isIslandVisible()
                if (SeedlingAlertPolicy.canDeliver(alertId, activity?.id, visible, morphU, morphSpring.target)) toggleMorph()
            }
            pendingAlert = alert
            mainHandler.postDelayed(alert, 350L)
        }
        if (layout.main != null && ctx != null && SeedlingTakeoverHook.takeoverEnabled()) {
            mainHandler.post {
                showInternal(ctx, popFromCutout = emergedFromEmpty)
            }
        } else if (layout.isEmpty) {
            mainHandler.post { handleEmptyLayout(previousActivity) }
        } else {
            mainHandler.post {
                if (emergedFromEmpty) {
                    triggerCutoutPopIn("activity-emerge")
                } else {
                    animateToCurrentTarget()
                }
                if (islandView?.needsContinuousVisualFrame() == true) {
                    ensureAnimRunning()
                }
                scheduleTickIfNeeded()
                islandView?.invalidate()
                islandView?.requestLayout()
            }
        }
    }

    /** 触发横向欠阻尼晃动提醒。 */
    private fun startShake() {
        shakeStartMs = SystemClock.uptimeMillis()
        shakeActive = true
        ensureAnimRunning()
        logThrottled("island-shake", "seedling-island: shake triggered")
    }

    /** 触发胶囊内容 200ms 交叉淡化。 */
    private fun startContentCrossfade(oldLabel: String) {
        crossfadeOldLabel = oldLabel
        crossfade = SeedlingCrossfade(200L)
        crossfadeStartMs = SystemClock.uptimeMillis()
        ensureAnimRunning()
    }

    private fun logThrottled(key: String, msg: String, intervalMs: Long = THROTTLE_MS) {
        val now = SystemClock.uptimeMillis()
        val last = throttleAt[key]
        if (last == null || now - last >= intervalMs) {
            throttleAt[key] = now
            if (throttleAt.size > 256) throttleAt.clear()
            Lg.i(TAG, "[$key] $msg")
        }
    }

    /** 接管开启且有内容时确保窗口挂屏。 */
    fun ensureShown(ctx: Context) {
        mainHandler.post { showInternal(ctx, popFromCutout = false) }
    }

    /** 场景门控显隐切换。 */
    fun onSceneVisibilityChanged(visible: Boolean) {
        if (Looper.myLooper() != mainHandler.looper) {
            mainHandler.post { onSceneVisibilityChanged(SeedlingSceneGate.visibleNow()) }
            return
        }
        if (!visible) {
            if (attached) Lg.i(TAG, "seedling-island: scene gate hidden (rules)")
            removeInternal()
            return
        }
        if (activity != null) {
            activity = relayout().main ?: return
            val ctx = BlurDrawHook.resolveSystemUiContext() ?: Lg.processContext() ?: return
            idleHide.touch(SystemClock.uptimeMillis())
            rescheduleIdleHide()
            showInternal(ctx, popFromCutout = true)
        } else if (recallArmed && scheduler.hiddenCount() > 0 && !BlurDrawHook.isKeyguardLockedForIsland()) {
            val ctx = BlurDrawHook.resolveSystemUiContext() ?: Lg.processContext()
            if (ctx != null) showInternal(ctx, popFromCutout = false, restoreRecall = true)
        }
    }

    private fun resumeContent(v: IslandView) {
        val previous = v.exitActivity ?: return
        v.exitActivity = null
        if (previous.id != activity?.id && v.bodyAlpha > .01f) v.beginCardSwitch(previous, 1)
    }

    private fun showInternal(ctx: Context, popFromCutout: Boolean, restoreRecall: Boolean = false) {
        if ((activity == null && !restoreRecall) || !SeedlingSceneGate.allowAttach()) return
        try {
            val appCtx = ctx.applicationContext ?: ctx
            val wmgr = windowManager
                ?: (appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                    ?.also { windowManager = it }
            if (wmgr == null) {
                logThrottled("island-win-nowm", "seedling-island: WindowManager unresolved")
                return
            }
            val dm = appCtx.resources.displayMetrics
            density = dm.density
            screenW = dm.widthPixels
            params = SeedlingTakeoverHook.takeoverLayout()
            cardWidthPx = params.cardWidthPx(screenW, density)

            if (islandView == null) {
                islandView = IslandView(appCtx).apply {
                    if (systemOwnsIsland) visibility = View.INVISIBLE
                }
            }
            val v = islandView ?: return
            val newlyAttached = !attached
            if (newlyAttached) {
                val lp = buildLayoutParams()
                layoutParams = lp
                v.bodyAlpha = 0f
                bodyAlphaSpring.snap(0f)
                wmgr.addView(v, lp)
                attached = true
                Lg.i(TAG, "seedling-island: independent window attached type=$WINDOW_TYPE title=$WINDOW_TITLE")
                if (!installTouchRegion(v)) {
                    Lg.e(TAG, "seedling-island: touch region install failed, removing window (fail-safe)")
                    removeInternal()
                    return
                }
                v.setOnApplyWindowInsetsListener { _, insets ->
                    refreshCutout()
                    insets
                }
            }
            if (restoreRecall && activity == null) {
                refreshCutout()
                enterRecallOnlyStandby(v)
                rescheduleExpiry()
                return
            }
            recallOnlyMode = false
            resumeContent(v)
            refreshCutout()
            bodyAlphaSpring.setTarget(1f)
            if (popFromCutout || newlyAttached || !rectSpringInitialized) {
                triggerCutoutPopIn(if (newlyAttached) "window-attach" else "show-pop")
            } else {
                animateToCurrentTarget()
            }
            scheduleTickIfNeeded()
            v.invalidate()
            v.requestLayout()
        } catch (t: Throwable) {
            Lg.e(TAG, "seedling-island: show failed", t)
            removeInternal()
        }
    }

    private fun buildLayoutParams(): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            WINDOW_TYPE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        )
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.x = 0
        lp.y = 0
        lp.title = WINDOW_TITLE
        lp.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        lp.windowAnimations = 0
        try {
            lp.setFitInsetsTypes(0)
            lp.setFitInsetsSides(0)
            lp.setCanPlayMoveAnimation(false)
        } catch (_: Throwable) {
        }
        return lp
    }

    /** 判断媒体活动是否采用紧凑封面加波形胶囊。 */
    private fun isCompactMediaActivity(act: SeedlingActivity?): Boolean {
        if (act == null || act.kind != SeedlingKind.MEDIA) return false
        val hasCover = !SeedlingDemoCards.owns(act.id) && SeedlingMediaSource.currentCover?.let { !it.isRecycled } == true
        val hasWave = act.compact.trailing is SeedlingElement.Waveform
        return hasCover || hasWave || act.compact.leading != null
    }

    /** 按活动类型计算紧凑胶囊目标宽度；测量规则在 engine，与预览复用。 */
    private fun capsuleWidthForContent(): Float {
        val act = activity
        val d = density
        val hole = capsuleCameraHole()
        val follow = SeedlingTakeoverHook.takeoverAnchorFollow()
        val holeKind = hole?.let(SeedlingCutoutGeometry::classify)
        val centered = holeKind == SeedlingCutoutGeometry.CutoutKind.CENTER ||
            holeKind == SeedlingCutoutGeometry.CutoutKind.WATERDROP
        val wrap = hole != null && (follow || centered)
        if (act != null && !isCompactMediaActivity(act) && SeedlingCapsuleStyle.shouldUse(act)) {
            val cutout = hole.takeIf { wrap }
            val natural = capsulePainter.naturalWidth(act, SystemClock.elapsedRealtime(), params, d, cutout)
            return params.fitCapsule(natural, screenW, d, cutout, compactAccessoryWidth() + 2f * compactBracketEdge())
        }
        val timerAct = act?.takeIf { it.kind == SeedlingKind.TIMER }
        val timerDigits = timerAct?.let {
            SeedlingTimerText.display(it, SystemClock.elapsedRealtime()).digits
        } ?: ""
        val label = if (act == null || timerAct != null) "" else act.compact.label.ifEmpty { act.expanded.title }
        return SeedlingCapsuleWidth.compute(
            kind = act?.kind ?: SeedlingKind.UNKNOWN,
            label = label,
            timerDigits = timerDigits,
            hasTrailing = act?.compact?.trailing != null,
            isCompactMedia = isCompactMediaActivity(act),
            compactAccessoryPx = compactAccessoryWidth(),
            compactBracketEdgePx = compactBracketEdge(),
            params = params,
            density = d,
            screenW = screenW,
            hole = hole,
            wrap = wrap,
            measureText = { text, mono ->
                measurePaint.typeface = if (mono) Typeface.MONOSPACE else Typeface.DEFAULT
                measurePaint.textSize = params.capsuleTextSizePx(d)
                measurePaint.measureText(text)
            },
        )
    }

    private val capsulePainter = SeedlingCapsulePainter()
    private val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun compactAccessoryWidth(): Float =
        if (stackCandidates.size > 1) params.satelliteSizePx(density) + params.satelliteGapPx(density) else 0f

    private fun compactBracketEdge(): Float =
        if (stackCandidates.size > 2) params.bracketEdgePx(density) else 0f

    private fun capsuleCameraHole(): SeedlingCutoutGeometry.Hole? {
        val hole = cutoutHole ?: return null
        val kind = SeedlingCutoutGeometry.classify(hole)
        // 贴边/水滴挖孔按整块保留物理站位；只有居中圆孔收成可见圆弧，避免包围盒把胶囊撑宽
        if (kind != SeedlingCutoutGeometry.CutoutKind.CENTER) return hole
        val r = SeedlingCutoutGeometry.roundPunchRadius(hole, 7f * density)
        return hole.copy(left = hole.centerX - r, right = hole.centerX + r, top = hole.centerY - r, bottom = hole.centerY + r)
    }

    private fun expandedPlan(activity: SeedlingActivity) =
        SeedlingExpandedLayout.plan(activity, params, cardWidthPx / density.coerceAtLeast(.1f))

    private fun cardBodyHeight(activity: SeedlingActivity?): Float =
        if (activity == null) params.cardBodyHeightPx(false, density) else expandedPlan(activity).height * density

    /** 计算当前目标态（胶囊或展开大卡）的矩形几何。 */
    private fun computeTargetRect(expanded: Boolean): TargetRect {
        val v = islandView
        params = SeedlingTakeoverHook.takeoverLayout()
        cardWidthPx = params.cardWidthPx(screenW, density)
        val mode = SeedlingTakeoverHook.takeoverCardMode()
        val isOp = mode == SeedlingCardModePolicy.Mode.OP
        val hole = cutoutHole
        val compactHole = capsuleCameraHole()
        val capW = capsuleWidthForContent()
        val capH = params.capsuleHeightPx(density)
        val capTop = statusBarOffsetPx()
        val followsHole = SeedlingTakeoverHook.takeoverAnchorFollow()
        // 宽度侧包了孔，左侧就必须由孔位反推，否则内容少的一侧会把胶囊推歪、孔与保留位错位
        val wrapsHole = compactHole != null &&
            SeedlingCutoutGeometry.classify(compactHole) != SeedlingCutoutGeometry.CutoutKind.NONE &&
            (followsHole || compactHole.centerX in (screenW * 0.4f)..(screenW * 0.6f))
        // 媒体紧凑态使用更贴边的 pad/gap 与封面宽做前导，锚点必须同口径
        val media = isCompactMediaActivity(activity)
        val anchorGap = if (media) params.mediaGapPx(density) else params.holeGapPx(density)
        val anchorPad = if (media) params.mediaPadPx(density) else capsulePainter.anchorPad(activity, params, density)
        val current = activity
        val anchorLead = if (media) {
            (capH - 6f * density).coerceIn(params.capsuleCoverMinPx(density), params.capsuleCoverMaxPx(density))
        } else if (current != null && SeedlingCapsuleStyle.shouldUse(current)) {
            capsulePainter.leadingWidth(current, SystemClock.elapsedRealtime(), params, density)
        } else {
            params.capsuleIconPx(density)
        }
        val capAnchor = if (wrapsHole) {
            SeedlingCutoutGeometry.capsuleLeft(
                compactHole, screenW.toFloat(), capW, anchorGap, anchorPad, anchorLead,
            ).coerceIn(0f, (screenW - capW).coerceAtLeast(0f))
        } else {
            (screenW - capW) / 2f
        }
        val capLeft = SeedlingCutoutGeometry.compactGroupLeft(
            capAnchor, screenW.toFloat(), capW, compactAccessoryWidth(), compactBracketEdge(),
        )

        val bodyCardH = cardBodyHeight(activity)
        val cutoutFloor = hole?.let { params.cardTopGapPx(it.bottom, density) } ?: 0f
        val plainCardTop = maxOf(cutoutFloor, 39f * density)
        val wrap = SeedlingTakeoverHook.takeoverWrapCutout() && hole != null
        val cardTop = if (wrap) capTop else plainCardTop
        val header = if (wrap) (plainCardTop - cardTop).coerceAtLeast(0f) else 0f
        val cardH = bodyCardH + header
        val cardLeft = (screenW - cardWidthPx) / 2f

        val screenH = v?.resources?.displayMetrics?.heightPixels ?: 2400
        val available = (screenH - cardTop - 24f * density).coerceAtLeast(0f)
        val gap = params.cardStackGapPx(density)
        var stackBottom = cardH
        val opCards = if (isOp) {
            stackCandidates.drop(1).takeWhile { candidate ->
                stackBottom += gap + cardBodyHeight(candidate)
                stackBottom <= available
            }
        } else {
            emptyList()
        }

        return if (expanded) {
            TargetRect(cardLeft, cardTop, cardWidthPx, cardH, header, wrap, opCards)
        } else {
            TargetRect(capLeft, capTop, capW, capH, header, wrap, opCards)
        }
    }

    /** 将目标几何写入视图元数据并驱动矩形弹簧平滑过渡。 */
    private fun animateToCurrentTarget(snap: Boolean = false, customDamping: Float? = null) {
        val v = islandView ?: return
        val expanded = morphSpring.target > 0.5f
        val target = computeTargetRect(expanded)
        val followsHole = SeedlingTakeoverHook.takeoverAnchorFollow()
        val compactHole = capsuleCameraHole()
        v.hole = cutoutHole
        v.capsuleHole = compactHole?.takeIf { followsHole || it.centerX in (screenW * 0.4f)..(screenW * 0.6f) }
        v.opCards = target.opCards
        v.cardWrapCutout = target.wrapCutout
        targetCardHeaderPx = target.headerPx
        v.cardHeaderPx = target.headerPx * morphU

        configureSprings(customDamping, target.height < v.islandH || target.width < v.islandW)
        if (snap || !rectSpringInitialized) {
            rectSpring.snap(target.left, target.top, target.width, target.height)
            rectSpringInitialized = true
            v.islandLeftPx = target.left
            v.islandTop = target.top
            v.islandW = target.width
            v.islandH = target.height
            updateRecallRect(v)
            v.invalidate()
        } else {
            rectSpring.setTarget(target.left, target.top, target.width, target.height)
            ensureAnimRunning()
        }
        SeedlingStatusBarAvoid.pushOccupy()
    }

    /** 从顶部挖孔紧贴尺寸以欠阻尼弹簧弹开到紧凑胶囊。 */
    private fun triggerCutoutPopIn(reason: String) {
        val v = islandView ?: return
        if (morphSpring.target > 0.5f) {
            animateToCurrentTarget()
            return
        }
        if (!SeedlingIslandMotion.restartAtCutout(rectSpringInitialized, v.bodyAlpha)) {
            animateToCurrentTarget()
            return
        }
        moveToCutout(v, immediate = true)
        val userDamping = SeedlingSpring.bounceDpToDamping(SeedlingTakeoverHook.takeoverBounceDp())
        val popDamping = min(userDamping, POP_IN_DAMPING)
        animateToCurrentTarget(snap = false, customDamping = popDamping)
        logThrottled(
            "seedling-spring",
            "seedling-spring: cutout pop-in reason=$reason startW=${v.islandW.toInt()} targetW=${rectSpring.w.target.toInt()} zeta=$popDamping",
        )
    }

    private fun moveToCutout(v: IslandView, immediate: Boolean) {
        val d = density
        val capH = params.capsuleHeightPx(d)
        val compactHole = capsuleCameraHole()
        val startW = if (compactHole != null) {
            (compactHole.width + 10f * d).coerceAtLeast(36f * d)
        } else {
            48f * d
        }
        val startH = capH * 0.86f
        val startLeft = if (compactHole != null) {
            compactHole.centerX - startW / 2f
        } else {
            (screenW - startW) / 2f
        }
        val startTop = statusBarOffsetPx() + (capH - startH) / 2f

        if (!immediate) {
            configureSprings(shrinking = true)
            rectSpring.setTarget(startLeft, startTop, startW, startH)
            morphSpring.setTarget(0f)
            morphDirection = 0
            transitionGate.reset()
            return
        }
        rectSpring.snap(startLeft, startTop, startW, startH)
        rectSpringInitialized = true
        v.islandLeftPx = startLeft
        v.islandTop = startTop
        v.islandW = startW
        v.islandH = startH
    }

    /** 更新挖孔周边召回热区；仅召回待机态时直接暴露热区。 */
    private fun updateRecallRect(v: IslandView) {
        val pad = 12f * density
        val hole = cutoutHole
        val raw = if (hole != null) {
            RectF(hole.left - pad, hole.top - pad, hole.right + pad, hole.bottom + pad)
        } else {
            val cx = if (v.width > 0) v.width / 2f else screenW / 2f
            val cy = statusBarOffsetPx() + params.capsuleHeightPx(density) / 2f
            RectF(cx - 28f * density, cy - 20f * density, cx + 28f * density, cy + 20f * density)
        }
        if (recallOnlyMode) {
            recallRect = raw
            return
        }
        val islandLeft = v.islandLeftPx
        val islandRect = RectF(islandLeft, v.islandTop, islandLeft + v.islandW, v.islandTop + v.islandH)
        recallRect = if (RectF.intersects(raw, islandRect)) RectF() else raw
    }

    /** 多级查询摄像头挖孔矩形并在变化时刷新几何。 */
    private fun refreshCutout() {
        val v = islandView
        val ctx = v?.context
        if (ctx != null) {
            val dm = ctx.resources.displayMetrics
            density = dm.density
            screenW = dm.widthPixels
            cardWidthPx = params.cardWidthPx(screenW, density)
        }
        var cutout: android.view.DisplayCutout? = v?.rootWindowInsets?.displayCutout
        if (cutout == null) {
            cutout = try {
                @Suppress("DEPRECATION")
                v?.display?.cutout
            } catch (_: Throwable) {
                null
            }
        }
        if (cutout == null) {
            cutout = try {
                windowManager?.currentWindowMetrics?.windowInsets?.displayCutout
            } catch (_: Throwable) {
                null
            }
        }
        val rect = cutout?.boundingRects?.firstOrNull()
        val old = cutoutHole
        cutoutHole = if (rect != null && rect.width() > 0) {
            SeedlingCutoutGeometry.Hole(
                rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(), screenW.toFloat(),
            )
        } else null
        if (old != cutoutHole) {
            Lg.i(TAG, "seedling-island: cutout=$cutoutHole")
            animateToCurrentTarget(snap = !rectSpringInitialized)
            islandView?.invalidate()
            islandView?.requestLayout()
        }
    }

    /** 岛占据屏幕的目标矩形，供状态栏图标主动避让；取目标值使避让在动画开始即到位。不占位时返回 null。 */
    fun currentStatusBarOccupyRect(): android.graphics.Rect? {
        if (systemOwnsIsland) return null
        val v = islandView ?: return null
        if (!attached || recallOnlyMode || bodyAlphaSpring.target <= 0.01f || !rectSpringInitialized) return null
        val left = rectSpring.x.target
        val top = rectSpring.y.target
        val w = rectSpring.w.target.coerceAtLeast(1f)
        val h = rectSpring.h.target.coerceAtLeast(1f)
        return android.graphics.Rect(left.toInt(), top.toInt(), (left + w).toInt(), (top + h).toInt())
    }

    /** 计算胶囊顶部偏移。 */
    private fun statusBarOffsetPx(): Float {
        val hole = cutoutHole
        if (hole != null) {
            return SeedlingCutoutGeometry.capsuleTop(hole, params.capsuleHeightPx(density))
        }
        return 20f * density / 3f
    }

    /** 切换胶囊与展开大卡状态。 */
    private fun toggleMorph() {
        val expand = morphSpring.target < 0.5f
        val type = if (expand) SeedlingAnimType.EXPAND_OUT else SeedlingAnimType.SHRINK_IN
        onTransitionEvent(SeedlingTransitionEvent(type, longArrayOf(), lastPlaceholderWidthOr(), false))
    }

    /** 将展开大卡收起为胶囊。 */
    fun collapseToCapsule() {
        if (morphU > 0.05f || morphSpring.target > 0.5f) {
            mainHandler.post {
                onTransitionEvent(SeedlingTransitionEvent(SeedlingAnimType.SHRINK_IN, longArrayOf(), lastPlaceholderWidthOr(), false))
            }
        }
    }

    /** 精确移除单条活动并更新视图。 */
    fun removeActivityById(id: String) {
        if (android.os.Looper.myLooper() != mainHandler.looper) {
            mainHandler.post { removeActivityById(id) }
            return
        }
        val previous = activity
        ownership.remove(id)
        scheduler.remove(id)
        val layout = relayout()
        activity = layout.main
        if (previous != null && activity != null && previous.id != activity?.id) {
            islandView?.beginCardSwitch(previous, 1)
        }
        recallArmed = scheduler.hiddenCount() > 0
        Lg.i(TAG, "seedling-island: activity removed id=$id main=${layout.main?.id}")
        if (layout.isEmpty) {
            handleEmptyLayout(previous)
        } else {
            animateToCurrentTarget()
            scheduleTickIfNeeded()
            islandView?.requestLayout()
        }
    }

    /** 返回独立岛窗口根视图。 */
    internal fun islandRootView(): View? = islandView

    /** 判断指定活动是否为当前主岛。 */
    fun isCurrentMain(activityId: String?): Boolean {
        if (activityId.isNullOrEmpty()) return false
        return activity?.id == activityId
    }

    /** 判断岛本体当前是否可见（召回待机隐身态返回 false 以节省抓屏开销）。 */
    fun isIslandVisible(): Boolean {
        val v = islandView ?: return false
        return try {
            v.isAttachedToWindow && v.isShown && v.windowVisibility == View.VISIBLE &&
                v.width > 0 && v.height > 0 && v.alpha > 0.01f && v.bodyAlpha > 0.01f && !recallOnlyMode
        } catch (_: Throwable) {
            false
        }
    }

    // 旧窗口未被回收时也识别为岛宿主。
    internal fun isIslandHost(view: View): Boolean = view is IslandView

    // 只让当前可见且启用玻璃的岛消费背景。
    internal fun consumesBackground(): Boolean = isIslandVisible() && SeedlingTakeoverHook.takeoverGlassEnabled()

    /** 返回岛本体、副岛及竖排副卡的屏幕区域并集。 */
    fun captureBoundsScreen(): RectF? {
        val v = islandView ?: return null
        if (!isIslandVisible()) return null
        return try {
            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            val out = RectF(v.lastBodyScreenRect(loc[0], loc[1]))
            for (r in v.satelliteBoundsScreen(loc[0], loc[1])) out.union(r)
            for (r in v.opStackScreenRects(loc[0], loc[1])) out.union(r)
            val pad = 6f * v.resources.displayMetrics.density
            out.inset(-pad, -pad)
            out
        } catch (_: Throwable) {
            null
        }
    }

    // 仅响应显式关闭，隐藏当前活动并进入可召回队列
    fun dismissIsland() {
        val requestedId = activity?.id ?: return
        mainHandler.post {
            if (!isIslandVisible() || !SeedlingSceneGate.allowAttach() || BlurDrawHook.isKeyguardLockedForIsland()) return@post
            val previous = activity ?: return@post
            if (previous.id != requestedId) return@post
            val id = previous.id
            val ok = scheduler.hide(id, SystemClock.elapsedRealtime())
            if (!ok) {
                Lg.i(TAG, "seedling-island: dismiss refused (ringing timer) id=$id")
                return@post
            }
            autoCollapse.cancel()
            mainHandler.removeCallbacks(autoCollapseRunnable)
            if (morphSpring.target > 0.5f) {
                morphSpring.snap(0f)
                morphU = 0f
                morphDirection = 0
                scheduler.expandedId = null
            }
            val layout = relayout()
            activity = layout.main
            recallArmed = scheduler.hiddenCount() > 0
            Lg.i(TAG, "seedling-island: dismissed explicitly hidden=${scheduler.hiddenCount()}")
            if (layout.isEmpty) {
                handleEmptyLayout(previous)
            } else {
                islandView?.beginCardSwitch(previous, 1)
                animateToCurrentTarget()
                scheduleTickIfNeeded()
                islandView?.requestLayout()
            }
        }
    }

    // 仅召回仍在调度器内的活动
    fun recallHidden() {
        mainHandler.post {
            if (systemOwnsIsland || !SeedlingSceneGate.allowAttach() || BlurDrawHook.isKeyguardLockedForIsland()) return@post
            val n = scheduler.recallAll()
            if (n == 0) return@post
            recallArmed = false
            recallOnlyMode = false
            val layout = relayout()
            activity = layout.main
            Lg.i(TAG, "seedling-island: hidden content recalled n=$n")
            if (layout.main != null) {
                idleHide.touch(SystemClock.uptimeMillis())
                rescheduleIdleHide()
                val v = islandView
                if (v != null && attached) {
                    v.exitActivity = null
                    bodyAlphaSpring.setTarget(1f)
                    triggerCutoutPopIn("recall")
                    forceTouchRegionRefresh(v)
                    scheduleTickIfNeeded()
                    v.requestLayout()
                } else {
                    val ctx = BlurDrawHook.resolveSystemUiContext() ?: Lg.processContext()
                    if (ctx != null) showInternal(ctx, popFromCutout = true)
                }
            } else {
                handleEmptyLayout(null)
            }
        }
    }

    private fun cycleCompact(direction: Int) {
        val current = activity?.id ?: return
        val target = SeedlingCardModePolicy.cycleExpanded(
            SeedlingCardModePolicy.Mode.APPLE, stackCandidates, current, direction,
        ) ?: return
        promoteSatellite(target, direction)
    }

    private fun promoteSatellite(id: String, direction: Int? = null) {
        val previous = activity ?: return
        if (previous.id == id || stackCandidates.none { it.id == id }) return
        val prevIndex = stackCandidates.indexOfFirst { it.id == previous.id }
        val nextIndex = stackCandidates.indexOfFirst { it.id == id }
        scheduler.compactSelectedId = id
        val layout = relayout()
        activity = layout.main
        if (activity?.id != previous.id) {
            islandView?.beginCardSwitch(previous, direction ?: if (nextIndex >= prevIndex) 1 else -1)
        }
        laneEpochMs = SystemClock.uptimeMillis()
        animateToCurrentTarget()
        scheduleTickIfNeeded()
        islandView?.requestLayout()
        logThrottled("island-rotate", "seedling-island: compact cycle from=${previous.id} to=${activity?.id}")
    }

    private fun relayout(): SeedlingLayout {
        val layout = scheduler.layout(
            SystemClock.elapsedRealtime(),
            includeRegardlessOfKind = { SeedlingDemoCards.owns(it.id) },
            kindAllowed = { SeedlingTakeoverHook.kindSwitches().allows(it) },
        )
        syncOwnership(layout.main)
        scheduler.expandedId = if (morphSpring.target > 0.5f) layout.main?.id else null
        stackCandidates = listOfNotNull(layout.main, layout.left, layout.right) + layout.queued
        stackQueuedCount = layout.queued.size
        if (morphSpring.target > 0.5f && SeedlingCardModePolicy.onlyCompact(stackCandidates)) {
            logThrottled("island-compact-only", "seedling-island: no expandable cards")
            onTransitionEvent(SeedlingTransitionEvent(SeedlingAnimType.SHRINK_IN, longArrayOf(), lastPlaceholderWidthOr(), false))
        }
        rescheduleExpiry()
        return layout
    }

    /** 展开模式切换后重排布局。 */
    fun relayoutForModeChange() {
        mainHandler.post {
            val layout = relayout()
            activity = layout.main
            animateToCurrentTarget()
            islandView?.requestLayout()
        }
    }

    private val expiryRunnable = Runnable {
        mainHandler.post {
            val prevMain = activity?.id
            val previous = activity
            val layout = relayout()
            activity = layout.main
            recallArmed = scheduler.hiddenCount() > 0
            if (layout.main?.id != prevMain) {
                if (previous != null && layout.main != null) islandView?.beginCardSwitch(previous, 1)
                Lg.i(TAG, "seedling-island: expiry relayout main=${layout.main?.id}")
                if (morphU > 0.5f && layout.main == null) collapseToCapsule()
            }
            if (layout.isEmpty) {
                handleEmptyLayout(previous)
            } else {
                animateToCurrentTarget()
                islandView?.requestLayout()
            }
        }
    }

    private fun rescheduleExpiry() {
        mainHandler.removeCallbacks(expiryRunnable)
        val delay = SeedlingExpiry.scheduleDelayMs(
            scheduler.all(), SystemClock.elapsedRealtime(),
        ) ?: return
        mainHandler.postDelayed(expiryRunnable, delay)
        logThrottled("island-expiry-arm", "seedling-island: expiry alarm in ${delay}ms")
    }

    private fun lastPlaceholderWidthOr(): Int =
        SeedlingTakeoverHook.lastPlaceholderWidthPx.takeIf { it > 0 } ?: 430

    /** 处理展开/收起过渡事件，由物理弹簧连续驱动并支持中途打断。 */
    fun onTransitionEvent(event: SeedlingTransitionEvent) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { onTransitionEvent(event) }
            return
        }
        val dir = SeedlingTakeoverMotion.morphDirection(event.type)
        if (dir > 0 && !SeedlingSceneGate.visibleNow()) return
        if (dir == 0 || (activity == null && bodyAlphaSpring.target <= .01f)) return
        val targetU = if (dir > 0) 1f else 0f
        if (morphDirection == dir && abs(morphSpring.target - targetU) < 0.01f && !morphSpring.settled) {
            logThrottled("seedling-spring", "seedling-spring: keep active morph dir=$dir")
            return
        }
        morphDirection = dir
        transitionGate.begin()
        morphActiveToken = transitionGate.activeId()
        if (dir > 0) {
            scheduler.expandedId = activity?.id
            shakeActive = false
            islandView?.shakeOffsetPx = 0f
        } else {
            scheduler.compactSelectedId = activity?.id
            autoCollapseHoldTemp = false
            autoCollapse.cancel()
            mainHandler.removeCallbacks(autoCollapseRunnable)
            scheduler.expandedId = null
        }

        configureSprings()
        morphSpring.setTarget(targetU)
        animateToCurrentTarget()
        scheduleTickIfNeeded()
        islandView?.requestLayout()
        logThrottled(
            "seedling-spring",
            "seedling-spring: morph begin dir=$dir fromU=$morphU targetU=$targetU token=$morphActiveToken type=${event.type}",
            120L,
        )
    }

    private fun armAutoCollapse() {
        if (autoCollapseHoldTemp || !autoCollapse.enabled) return
        val now = SystemClock.uptimeMillis()
        autoCollapse.arm(now)
        val due = autoCollapse.dueInMs(now) ?: return
        mainHandler.removeCallbacks(autoCollapseRunnable)
        mainHandler.postDelayed(autoCollapseRunnable, due)
        logThrottled("island-autocollapse-arm", "seedling-island: auto collapse armed in ${due}ms")
    }

    private fun pauseAutoCollapse() {
        if (!autoCollapse.isArmed()) return
        autoCollapse.pause(SystemClock.uptimeMillis())
        mainHandler.removeCallbacks(autoCollapseRunnable)
    }

    private fun resumeAutoCollapse() {
        if (!autoCollapse.isArmed()) return
        val now = SystemClock.uptimeMillis()
        autoCollapse.resume(now)
        val due = autoCollapse.dueInMs(now) ?: return
        mainHandler.removeCallbacks(autoCollapseRunnable)
        mainHandler.postDelayed(autoCollapseRunnable, due)
    }

    /** 更新媒体活动的当前歌词并触发重绘。 */
    fun refreshLyrics() {
        mainHandler.post {
            val act = activity ?: return@post
            if (act.kind != SeedlingKind.MEDIA) return@post
            val line = SeedlingLyricsBridge.currentLine()
            val updated = act.copy(
                expanded = act.expanded.copy(
                    lyricsLine = line?.text ?: "",
                    lyricsTranslation = line?.translation ?: "",
                ),
            )
            scheduler.upsert(updated)
            activity = updated
            islandView?.invalidate()
        }
    }

    /** 前台应用变化：离开来源应用时触发从挖孔弹开的入岛动效。 */
    fun onForegroundChanged(pkg: String?) {
        mainHandler.post {
            val prevFg = lastForegroundPkg
            lastForegroundPkg = pkg
            scheduler.foregroundPackage = pkg
            val prevMain = activity?.id
            val previous = activity
            val layout = relayout()
            activity = layout.main
            recallArmed = scheduler.hiddenCount() > 0

            val newMain = layout.main
            if (newMain?.id != prevMain) {
                if (previous != null && newMain != null && attached) islandView?.beginCardSwitch(previous, 1)
                Lg.i(TAG, "seedling-island: foreground=$pkg main=${newMain?.id}")
                if (morphU > 0.5f && newMain == null) collapseToCapsule()
            }
            if (layout.isEmpty) {
                handleEmptyLayout(previous)
                return@post
            }
            val exitedSourceApp = newMain != null && prevFg != null &&
                prevFg == newMain.source && pkg != newMain.source
            val emergedFromEmpty = prevMain == null && newMain != null
            if (attached && islandView != null) {
                recallOnlyMode = false
                islandView?.let { resumeContent(it) }
                bodyAlphaSpring.setTarget(1f)
                if ((exitedSourceApp || emergedFromEmpty) && morphU < 0.3f) {
                    triggerCutoutPopIn("app-exit:$prevFg->$pkg")
                } else {
                    animateToCurrentTarget()
                }
                scheduleTickIfNeeded()
                islandView?.requestLayout()
            } else if (newMain != null && SeedlingTakeoverHook.takeoverEnabled()) {
                val ctx = BlurDrawHook.resolveSystemUiContext() ?: Lg.processContext()
                if (ctx != null) showInternal(ctx, popFromCutout = exitedSourceApp || emergedFromEmpty)
            }
        }
    }

    /** 主动撤除独立岛窗口。 */
    fun remove() {
        mainHandler.post { removeInternal() }
    }

    /** 处理空布局：若有已隐藏活动则保留召回待机热区，否则淡出撤窗。 */
    private fun handleEmptyLayout(previous: SeedlingActivity?) {
        if (activity != null) return
        cancelPendingAlert()
        val v = islandView
        if (v == null || !attached) return
        cancelSlowTick()
        autoCollapse.cancel()
        mainHandler.removeCallbacks(autoCollapseRunnable)
        mainHandler.removeCallbacks(idleHideRunnable)
        v.cancelInteraction()
        v.exitActivity = previous ?: v.exitActivity
        bodyAlphaSpring.setTarget(0f)
        moveToCutout(v, immediate = false)
        logThrottled("island-exit", "seedling-spring: retract u=$morphU alpha=${v.bodyAlpha}")
        forceTouchRegionRefresh(v)
        ensureAnimRunning()
        if (recallArmed && scheduler.hiddenCount() > 0) {
            logThrottled("seedling-island", "seedling-island: empty layout with hidden=${scheduler.hiddenCount()}, arming recall standby")
        }
    }

    /** 进入仅保留挖孔召回热区的隐身待机态。 */
    private fun enterRecallOnlyStandby(v: IslandView) {
        if (recallOnlyMode) return
        recallOnlyMode = true
        v.bodyAlpha = 0f
        bodyAlphaSpring.snap(0f)
        SeedlingStatusBarAvoid.pushOccupy()
        updateRecallRect(v)
        v.invalidate()
        forceTouchRegionRefresh(v)
        logThrottled("seedling-island", "seedling-island: recall standby active rect=$recallRect")
    }

    private fun removeInternal() {
        cancelPendingAlert()
        scheduler.expandedId = null
        autoCollapseHoldTemp = false
        animRunning = false
        lastAnimFrameNs = 0L
        Choreographer.getInstance().removeFrameCallback(animCallback)
        cancelSlowTick()
        mainHandler.removeCallbacks(expiryRunnable)
        mainHandler.removeCallbacks(idleHideRunnable)
        mainHandler.removeCallbacks(autoCollapseRunnable)
        autoCollapse.cancel()
        val v = islandView
        val wmgr = windowManager
        if (v != null) uninstallTouchRegion(v)
        if (v != null && wmgr != null && attached) {
            try {
                wmgr.removeViewImmediate(v)
                Lg.i(TAG, "seedling-island: independent window removed")
            } catch (t: Throwable) {
                Lg.w(TAG, "seedling-island: remove failed", t)
            }
        }
        attached = false
        islandView = null
        SeedlingStatusBarAvoid.pushOccupy()
        layoutParams = null
        morphU = 0f
        morphDirection = 0
        rectSpringInitialized = false
        rectWasActive = false
        recallOnlyMode = false
        shakeActive = false
        crossfade = null
        milestoneShownAtMs = 0L
        morphSpring.snap(0f)
        dragSpringX.snap(0f)
        dragSpringY.snap(0f)
        bodyAlphaSpring.snap(0f)
        transitionGate.reset()
    }

    // ------------------------------------------------------------ 触摸区限定岛矩形

    /**
     * 强制让窗口重算可触区域。insets 触区只在窗口 relayout 时才上报给 WMS，
     * 单靠 requestLayout 不够（窗口尺寸 MATCH_PARENT 未变会被跳过），必须 updateViewLayout 触发一次。
     */
    private fun forceTouchRegionRefresh(v: View) {
        val wm = windowManager
        val lp = layoutParams
        if (wm == null || lp == null) {
            v.requestLayout()
            return
        }
        try {
            wm.updateViewLayout(v, lp)
        } catch (t: Throwable) {
            logThrottled("island-touch-refresh-fail", "seedling-island: touch region refresh failed (${t.message})", 2000L)
            v.requestLayout()
        }
    }

    private var touchProxy: Any? = null
    private var touchAddMethod: java.lang.reflect.Method? = null
    private var touchRemoveMethod: java.lang.reflect.Method? = null
    private var touchSetInsets: java.lang.reflect.Method? = null
    private var touchRegionField: java.lang.reflect.Field? = null
    private var touchListenerClass: Class<*>? = null

    /** 计算窗口可触区域：正常态为岛本体与副岛/副卡并集，召回待机态仅暴露挖孔热区。 */
    private fun islandTouchRegion(): android.graphics.Region {
        if (systemOwnsIsland) return android.graphics.Region()
        val v = islandView ?: return android.graphics.Region()
        if (recallOnlyMode) {
            if (recallArmed && !recallRect.isEmpty) {
                return android.graphics.Region(
                    recallRect.left.toInt(), recallRect.top.toInt(),
                    recallRect.right.toInt(), recallRect.bottom.toInt(),
                )
            }
            return android.graphics.Region()
        }
        if (activity == null || bodyAlphaSpring.target <= 0.01f) {
            return android.graphics.Region()
        }
        val pad = (8f * density).toInt()
        val bodyRect = v.toScreenRect(RectF(v.islandLeftPx, v.islandTop, v.islandLeftPx + v.islandW, v.islandTop + v.islandH))
        val region = android.graphics.Region(
            bodyRect.left.toInt() - pad, bodyRect.top.toInt() - pad,
            bodyRect.right.toInt() + pad, bodyRect.bottom.toInt() + pad,
        )
        if (morphU < 0.3f) {
            v.satelliteBounds().forEach { r ->
                val sr = v.toScreenRect(r)
                region.union(Rect(sr.left.toInt() - pad, sr.top.toInt() - pad, sr.right.toInt() + pad, sr.bottom.toInt() + pad))
            }
        }
        if (morphU > 0.5f && SeedlingTakeoverHook.takeoverCardMode() == SeedlingCardModePolicy.Mode.OP) {
            v.opStackLocalRects().forEach { r ->
                val sr = v.toScreenRect(r)
                region.union(Rect(sr.left.toInt() - pad, sr.top.toInt() - pad, sr.right.toInt() + pad, sr.bottom.toInt() + pad))
            }
        }
        if (recallArmed && !recallRect.isEmpty) {
            region.union(Rect(recallRect.left.toInt(), recallRect.top.toInt(), recallRect.right.toInt(), recallRect.bottom.toInt()))
        }
        return region
    }

    /** 安装内部 insets 监听，使岛外触摸完全穿透。 */
    private fun installTouchRegion(v: View): Boolean {
        try {
            val listenerCls = Class.forName("android.view.ViewTreeObserver\$OnComputeInternalInsetsListener")
            val infoCls = Class.forName("android.view.ViewTreeObserver\$InternalInsetsInfo")
            val setInsets = infoCls.getMethod("setTouchableInsets", Int::class.javaPrimitiveType)
            val regionField = infoCls.getField("touchableRegion")
            val addM = android.view.ViewTreeObserver::class.java.getMethod("addOnComputeInternalInsetsListener", listenerCls)
            val removeM = android.view.ViewTreeObserver::class.java.getMethod("removeOnComputeInternalInsetsListener", listenerCls)
            val handler = java.lang.reflect.InvocationHandler { proxy, method, args ->
                when (method.name) {
                    "onComputeInternalInsets" -> {
                        val info = args?.getOrNull(0)
                        if (info != null) {
                            try {
                                setInsets.invoke(info, 3)
                                val region = regionField.get(info) as android.graphics.Region
                                val target = islandTouchRegion()
                                if (target.isEmpty) region.setEmpty() else region.set(target)
                            } catch (t: Throwable) {
                                Lg.w(TAG, "seedling-island: touch region apply failed: ${t.message}")
                            }
                        }
                        null
                    }
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.getOrNull(0)
                    "toString" -> "lg-island-insets-listener"
                    else -> null
                }
            }
            val proxy = java.lang.reflect.Proxy.newProxyInstance(listenerCls.classLoader, arrayOf(listenerCls), handler)
            addM.invoke(v.viewTreeObserver, proxy)
            touchProxy = proxy
            touchAddMethod = addM
            touchRemoveMethod = removeM
            touchSetInsets = setInsets
            touchRegionField = regionField
            touchListenerClass = listenerCls
            Lg.i(TAG, "seedling-island: touch region installed (island-only touchable)")
            return true
        } catch (t: Throwable) {
            Lg.e(TAG, "seedling-island: touch region install error", t)
            return false
        }
    }

    private fun uninstallTouchRegion(v: View) {
        val proxy = touchProxy ?: return
        try {
            touchRemoveMethod?.invoke(v.viewTreeObserver, proxy)
        } catch (t: Throwable) {
            Lg.w(TAG, "seedling-island: touch region uninstall failed: ${t.message}")
        }
        touchProxy = null
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)

    private fun smoothstep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private fun formatTimeMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d", min, sec)
    }

    private data class CardButtonHit(val rect: RectF, val activityId: String, val action: SeedlingAction)

    private class ActionHit(val rect: RectF, val id: String)

    private data class CardPress(val from: Float, val target: Float, val start: Long) {
        fun scaleAt(now: Long): Float =
            SeedlingCardTransform.pressScaleAt(from, target, now - start)
    }

    /** 岛本体自绘视图，统一渲染液态玻璃底、胶囊与展开卡片及交互手势。 */
    private class IslandView(ctx: Context) : View(ctx) {
        var exitActivity: SeedlingActivity? = null
        var islandW = 360f
        var islandH = 120f
        var islandTop = 20f
        var islandLeftPx = 0f
        var hole: SeedlingCutoutGeometry.Hole? = null
        var capsuleHole: SeedlingCutoutGeometry.Hole? = null
        var cardHeaderPx = 0f
        var opCards: List<SeedlingActivity> = emptyList()
        var morphU = 0f
        var bodyAlpha = 1f
        var crossfadeFromAlpha = 0f
        var crossfadeToAlpha = 1f
        var shakeOffsetPx = 0f
        var dragOffsetX = 0f
        var dragOffsetY = 0f
        var cardWrapCutout = false

        /** 换卡过渡：旧卡内容快照与起始时刻，dir=+1 表示新卡自右侧进入。 */
        private var carriedCards: List<SeedlingIslandMotion.Slice> = emptyList()
        internal var cardSwitchFrom: SeedlingActivity? = null
            set(value) {
                field = value
                if (value == null) carriedCards = emptyList()
            }
        internal var cardSwitchStartMs = 0L
        internal var cardSwitchDir = 1

        // 预分配复用绘制对象
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
        private val contentPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 36f
            textAlign = Paint.Align.CENTER
        }
        private val capsuleTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
        }
        private val cardTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.LEFT
        }
        private val cardSubPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.LEFT
        }
        private val timeTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
        }
        private val pillTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        private val sharedPath = Path()
        private val clipPath = Path()
        private val tmpRectF = RectF()
        private val regionRectF = RectF()
        private val switchClip = Path()
        private val tmpRect = Rect()

        private val cardPress = mutableMapOf<String, CardPress>()
        private var pressedCardId: String? = null

        private var cachedWaveCoverHash = 0
        private var cachedWaveColors = intArrayOf(
            0xFF7DD3FC.toInt(),
            0xFFA78BFA.toInt(),
            0xFFF472B6.toInt(),
            0xFF38BDF8.toInt(),
        )

        private fun setPressedCard(id: String?) {
            if (id == pressedCardId) return
            val now = SystemClock.uptimeMillis()
            pressedCardId?.let { previous ->
                val value = cardPress[previous]?.scaleAt(now) ?: 1f
                cardPress[previous] = CardPress(value, 1f, now)
            }
            pressedCardId = id
            id?.let {
                val from = cardPress[it]?.scaleAt(now) ?: 1f
                cardPress[it] = CardPress(from, 0.96f, now)
            }
            ensureAnimRunning()
            invalidate()
        }

        private fun scalePressedCard(canvas: Canvas, id: String?, x: Float, y: Float) {
            val press = cardPress[id] ?: return
            val scale = press.scaleAt(SystemClock.uptimeMillis())
            if (scale != 1f) canvas.scale(scale, scale, x, y)
        }

        fun advancePressFeedback(now: Long): Boolean {
            if (cardPress.isEmpty()) return false
            val iterator = cardPress.values.iterator()
            var needsFrame = false
            while (iterator.hasNext()) {
                val press = iterator.next()
                if (press.scaleAt(now) != press.target) needsFrame = true
                else if (press.target == 1f) iterator.remove()
            }
            return needsFrame
        }

        private var bodyOffsetX = 0f
        private var bodyOffsetY = 0f
        private var bodyScale = 1f

        /** 屏幕触摸坐标逆变换为本体局部坐标。 */
        fun toBodyLocal(x: Float, y: Float): Pair<Float, Float> =
            SeedlingTouchTransform.toLocal(
                x, y, islandLeftPx, islandW, islandH, islandTop, bodyOffsetX, bodyOffsetY, bodyScale,
            )

        fun opStackLocalRects(): List<RectF> = cardStackHits.map { it.rect }

        /** 本体局部矩形正变换为屏幕坐标。 */
        fun toScreenRect(r: RectF): RectF {
            val a = SeedlingTouchTransform.toScreen(
                r.left, r.top, r.right, r.bottom, islandLeftPx, islandW, islandH, islandTop, bodyOffsetX, bodyOffsetY, bodyScale,
            )
            return RectF(a[0], a[1], a[2], a[3])
        }

        private val iconCache = android.util.LruCache<String, android.graphics.drawable.Drawable>(16)

        private fun resolveAppIcon(pkg: String?): android.graphics.drawable.Drawable? {
            if (!SeedlingOpenSourcePolicy.launchablePackage(pkg)) return null
            val key = pkg ?: return null
            return iconCache.get(key) ?: try {
                context.packageManager.getApplicationIcon(key).also { iconCache.put(key, it) }
            } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                null
            }
        }

        private val assetPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        private fun drawAsset(canvas: Canvas, image: android.graphics.Bitmap?, x: Float, y: Float, size: Float, alpha: Int = 255): Boolean {
            if (image == null || image.isRecycled || size <= 0f) return false
            val scale = size * .5f / maxOf(image.width, image.height)
            val dx = image.width * scale
            val dy = image.height * scale
            tmpRectF.set(x - dx, y - dy, x + dx, y + dy)
            assetPaint.alpha = alpha.coerceIn(0, 255)
            canvas.drawBitmap(image, null, tmpRectF, assetPaint)
            return true
        }

        private fun drawActivityIcon(
            canvas: Canvas, act: SeedlingActivity,
            cx: Float, cy: Float, size: Float, fallbackColor: Int,
        ) {
            if (capsulePainter.drawBattery(canvas, act, cx, cy, size)) return
            val nativeIcon = SeedlingDataHook.iconOf(act.id)
            val half = size / 2f
            tmpRectF.set(cx - half, cy - half, cx + half, cy + half)
            if (nativeIcon != null && !nativeIcon.isRecycled) {
                val save = canvas.save()
                try {
                    val radius = size * (8f / 42f)
                    clipPath.reset()
                    clipPath.addRoundRect(tmpRectF, radius, radius, Path.Direction.CW)
                    canvas.clipPath(clipPath)
                    canvas.drawBitmap(nativeIcon, null, tmpRectF, null)
                } finally {
                    canvas.restoreToCount(save)
                }
                return
            }
            val icon = resolveAppIcon(act.source)
            if (icon != null) {
                val save = canvas.save()
                try {
                    val radius = size * (8f / 42f)
                    clipPath.reset()
                    clipPath.addRoundRect(tmpRectF, radius, radius, Path.Direction.CW)
                    canvas.clipPath(clipPath)
                    icon.setBounds(tmpRectF.left.toInt(), tmpRectF.top.toInt(), tmpRectF.right.toInt(), tmpRectF.bottom.toInt())
                    icon.draw(canvas)
                } finally {
                    canvas.restoreToCount(save)
                }
            } else {
                drawSymbol(canvas, act.compact.leading, cx, cy, half, fallbackColor)
            }
        }

        /** 提取专辑封面高亮色彩用于动态波形，按位图对象缓存避免每帧采样。 */
        private fun waveformColorsForCover(cover: Bitmap?): IntArray {
            if (cover == null || cover.isRecycled) return cachedWaveColors
            val hash = System.identityHashCode(cover)
            if (hash == cachedWaveCoverHash) return cachedWaveColors
            cachedWaveCoverHash = hash
            return try {
                val w = cover.width
                val h = cover.height
                if (w <= 0 || h <= 0) return cachedWaveColors
                val hsv = FloatArray(3)
                val out = IntArray(4)
                val xs = floatArrayOf(0.25f, 0.75f, 0.35f, 0.65f)
                val ys = floatArrayOf(0.30f, 0.35f, 0.70f, 0.65f)
                for (i in 0..3) {
                    val px = cover.getPixel((w * xs[i]).toInt().coerceIn(0, w - 1), (h * ys[i]).toInt().coerceIn(0, h - 1))
                    Color.colorToHSV(px, hsv)
                    hsv[1] = hsv[1].coerceIn(0.45f, 0.92f)
                    hsv[2] = hsv[2].coerceIn(0.82f, 1.0f)
                    out[i] = Color.HSVToColor(255, hsv)
                }
                cachedWaveColors = out
                out
            } catch (_: Throwable) {
                cachedWaveColors
            }
        }

        /** 判断当前胶囊是否需要连续帧动画（活跃波形或长文案跑马灯）。 */
        fun needsContinuousVisualFrame(): Boolean {
            if (bodyAlpha <= 0.01f || recallOnlyMode) return false
            val act = activity ?: return false
            if (morphU < 0.3f) {
                val trailing = act.compact.trailing
                if (act.kind != SeedlingKind.RECORDING && trailing is SeedlingElement.Waveform && trailing.active) return true
                if (!isCompactMediaActivity(act) && !SeedlingCapsuleStyle.shouldUse(act) && act.kind != SeedlingKind.TIMER && crossfade == null) {
                    val label = act.compact.label.ifEmpty { act.expanded.title }
                    if (label.length > 10) return true
                }
            }
            return false
        }

        init {
            setLayerType(LAYER_TYPE_HARDWARE, null)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        }

        private var collapseTriggered = false

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            SfGlassChannel.beginHostFrame(this)
            if (bodyAlpha <= 0.01f || recallOnlyMode) return
            if (morphU > 0.5f) {
                // 锁屏态 NotificationShade 常驻可见，不能当「面板被拉下」把用户刚展开的卡收掉
                val shouldCollapse = !s6Disabled && BlurDrawHook.isPanelExpanded() &&
                    !BlurDrawHook.isKeyguardLockedForIsland()
                if (shouldCollapse && !collapseTriggered) collapseToCapsule()
                collapseTriggered = shouldCollapse
            } else {
                collapseTriggered = false
            }

            val alphaLayer = if (bodyAlpha < 0.995f) {
                canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (bodyAlpha * 255f).toInt().coerceIn(0, 255))
            } else -1

            try {
                val w = islandW.toInt().coerceAtLeast(1)
                val h = islandH.toInt().coerceAtLeast(1)
                val d = resources.displayMetrics.density
                val shakeX = if (morphU < 0.5f) shakeOffsetPx else 0f
                val totalDx = shakeX + dragOffsetX
                val totalDy = dragOffsetY
                val left = islandLeftPx + totalDx
                val top = islandTop + totalDy
                bodyOffsetX = totalDx
                bodyOffsetY = totalDy
                bodyScale = 1f

                val opStackActive = morphU > 0.5f &&
                    SeedlingTakeoverHook.takeoverCardMode() == SeedlingCardModePolicy.Mode.OP
                regionRectF.set(left, top, left + islandW, top + islandH)
                val cardSave = canvas.save()
                if (morphU > 0.5f) scalePressedCard(canvas, activity?.id, regionRectF.centerX(), regionRectF.centerY())

                val pillR = min(w, h) / 2f
                val cornerR = pillR + (params.cardRadiusPx(d) - pillR) * morphU
                val id = System.identityHashCode(this)
                val glassT = smoothstep(morphU)
                val notchHole = if (morphU < 0.5f) capsuleHole else hole.takeIf { cardWrapCutout }
                val notch = SeedlingCutoutGeometry.notchGeometry(
                    left, top, left + islandW, cornerR, notchHole, 8f * d,
                )
                val glassOn = SeedlingTakeoverHook.takeoverGlassEnabled()
                val cutPath = notch?.let { foreheadPath(regionRectF, cornerR, it) }

                val stackLayers = if (morphU > 0.5f && !opStackActive) params.stackLayerCount(1 + stackQueuedCount) else 0
                if (stackLayers > 0) {
                    logThrottled(
                        "island-stack-layers",
                        "seedling-island: stack layers=$stackLayers queued=$stackQueuedCount peek=${params.stackPeekPx(d)}",
                    )
                    val stackCx = left + islandW / 2f
                    for (i in stackLayers downTo 1) {
                        val layerAlpha = params.stackAlpha(i) * SeedlingIslandMotion.stackAlpha(morphU)
                        if (layerAlpha <= 0.01f) continue
                        val layerW = params.stackWidthPx(islandW, i)
                        val layerH = islandH + params.stackPeekPx(d) * i
                        fillPaint.shader = null
                        fillPaint.color = ((layerAlpha * 140f).toInt().coerceIn(0, 255) shl 24) or 0x0A0C12
                        canvas.drawRoundRect(
                            stackCx - layerW / 2f, top, stackCx + layerW / 2f, top + layerH,
                            cornerR, cornerR, fillPaint,
                        )
                    }
                }

                if (glassOn) {
                    drawGlassCardBackground(canvas, id, w, h, regionRectF, cornerR, cutPath, glassT, left, top)
                } else {
                    fillPaint.shader = null
                    fillPaint.color = Color.BLACK
                    if (cutPath != null) canvas.drawPath(cutPath, fillPaint)
                    else canvas.drawRoundRect(regionRectF, cornerR, cornerR, fillPaint)
                }

                if (SeedlingTakeoverHook.takeoverAmbientStroke()) {
                    val save = canvas.save()
                    if (cutPath != null) canvas.clipPath(cutPath)
                    try {
                        drawAmbientStroke(canvas, regionRectF, cornerR)
                    } finally {
                        canvas.restoreToCount(save)
                    }
                }

                actionRects.clear()
                val act = activity ?: exitActivity
                if (act != null) {
                    val from = cardSwitchFrom
                    val switching = from != null && from.id != act.id
                    val clip = switching || bodyAlpha < .999f || (morphU > 0f && morphU < 1f)
                    val saved = canvas.save()
                    if (clip) {
                        switchClip.rewind()
                        switchClip.addRoundRect(regionRectF, cornerR, cornerR, Path.Direction.CW)
                        canvas.clipPath(cutPath ?: switchClip)
                    }
                    if (switching && from != null) {
                        val frame = SeedlingCardSwitch.sample(
                            SystemClock.uptimeMillis() - cardSwitchStartMs, 1f, cardSwitchDir,
                        )
                        if (carriedCards.isEmpty()) {
                            drawSlice(canvas, from, frame.outgoingX, 1f - frame.incomingAlpha)
                            drawSlice(canvas, act, frame.incomingX, frame.incomingAlpha)
                        } else {
                            for (slice in SeedlingIslandMotion.mixed(carriedCards, act, frame)) {
                                drawSlice(canvas, slice.activity, slice.offset, slice.alpha)
                            }
                        }
                        seekBarRect.setEmpty()
                    } else {
                        cardSwitchFrom = null
                        drawContent(canvas, act, left, top, islandW, islandH)
                    }
                    canvas.restoreToCount(saved)
                }

                canvas.restoreToCount(cardSave)
                if (opStackActive) {
                    drawOpStackExtras(canvas, left, top, w.toFloat(), h.toFloat(), glassOn)
                } else {
                    cardStackHits.clear()
                }

                drawSatellites(canvas, left, top, w.toFloat(), h.toFloat(), glassOn)
                if (glassOn) BlurDrawHook.startIslandRegionCapture()
                scheduleTickIfNeeded()
                logThrottled(
                    "island-view-draw",
                    "seedling-island: draw w=$w h=$h morph=$morphU left=${left.toInt()} top=${top.toInt()} act=${act?.id} sats=${satelliteRects.size} opStack=$opStackActive",
                )
            } finally {
                if (alphaLayer >= 0) canvas.restoreToCount(alphaLayer)
            }
        }

        /** 绘制通透液态玻璃背景与轻度自适应压暗层。 */
        private fun drawGlassCardBackground(
            canvas: Canvas,
            regionId: Int,
            w: Int,
            h: Int,
            region: RectF,
            cornerR: Float,
            cutPath: Path?,
            glassT: Float,
            offsetX: Float,
            offsetY: Float,
        ) {
            try {
                val clipSave = if (cutPath != null) {
                    val cs = canvas.save()
                    canvas.clipPath(cutPath)
                    cs
                } else -1
                val glassAlpha = (255f * (0.55f + 0.45f * glassT)).toInt().coerceIn(0, 255)
                val layerCount = canvas.saveLayerAlpha(region, glassAlpha)
                tmpRect.set(0, 0, w, h)
                BlurDrawHook.registerSeedlingCardRegion(
                    regionId, RectF(region), Rect(tmpRect), this,
                    source = "seedling-takeover",
                    cornerRadiusOverride = cornerR,
                )
                BlurDrawHook.drawSeedlingGlassOnCanvas(
                    canvas, this, regionId, w, h, region,
                    offsetX = offsetX, offsetY = offsetY, sfClip = cutPath,
                )
                canvas.restoreToCount(layerCount)

                // 胶囊态保持适度深底以融合挖孔，展开态仅 52 轻压暗保留通透玻璃质感
                val scrimAlpha = lerp(168f, 52f, glassT).toInt().coerceIn(0, 255)
                fillPaint.shader = null
                fillPaint.color = (scrimAlpha shl 24) or 0x05070B
                if (cutPath != null) canvas.drawPath(cutPath, fillPaint)
                else canvas.drawRoundRect(region, cornerR, cornerR, fillPaint)

                // 轻高光描边增强液态玻璃边缘立体感
                strokePaint.strokeWidth = 0.85f * resources.displayMetrics.density
                strokePaint.color = ((lerp(42f, 68f, glassT).toInt().coerceIn(0, 255)) shl 24) or 0xFFFFFF
                if (cutPath != null) canvas.drawPath(cutPath, strokePaint)
                else canvas.drawRoundRect(region, cornerR, cornerR, strokePaint)

                if (clipSave >= 0) canvas.restoreToCount(clipSave)
            } catch (t: Throwable) {
                Lg.e(TAG, "seedling-island: glass draw failed", t)
                fillPaint.shader = null
                fillPaint.color = 0xCC0A0C12.toInt()
                if (cutPath != null) canvas.drawPath(cutPath, fillPaint)
                else canvas.drawRoundRect(region, cornerR, cornerR, fillPaint)
            }
        }

        // 结束当前触摸并撤销尚未执行的点按和长按
        fun cancelInteraction() {
            releaseLongPressHold()
            actionRects.clear()
            seekBarRect.setEmpty()
            ignoreUntilDown = true
            seekDragActive = false
            longPressTarget = null
            downAction = null
            mainHandler.removeCallbacks(releaseCardPress)
            mainHandler.removeCallbacks(longPressRunnable)
            mainHandler.removeCallbacks(collapseAfterPress)
            setPressedCard(null)
            dragSpringX.setTarget(0f)
            dragSpringY.setTarget(0f)
        }

        // 从当前动画位置接续切卡
        fun beginCardSwitch(from: SeedlingActivity, dir: Int) {
            crossfade = null
            crossfadeFromAlpha = 0f
            crossfadeToAlpha = 1f
            cancelInteraction()
            if (morphSpring.target > 0.5f && morphDirection == 0) armAutoCollapse() else resumeAutoCollapse()
            val now = SystemClock.uptimeMillis()
            val outgoing = cardSwitchFrom
            val start = SeedlingCardSwitch.retarget(
                outgoing, from, activity?.id, cardSwitchStartMs, cardSwitchDir, now, dir,
            )
            val elapsed = now - cardSwitchStartMs
            if (outgoing != null && elapsed in 0L until CARD_SWITCH_MS &&
                (carriedCards.isNotEmpty() || outgoing.id != activity?.id)
            ) {
                carriedCards = SeedlingIslandMotion.capture(outgoing, from, carriedCards, elapsed, cardSwitchDir)
                cardSwitchFrom = from
                cardSwitchStartMs = now
                cardSwitchDir = if (dir >= 0) 1 else -1
            } else {
                carriedCards = emptyList()
                cardSwitchFrom = start.outgoing
                cardSwitchStartMs = start.atMs
                cardSwitchDir = start.direction
            }
            logThrottled("island-switch", "seedling-island: switch from=${from.kind} to=${activity?.kind} dir=$cardSwitchDir count=${stackCandidates.size}")
            ensureAnimRunning()
            invalidate()
        }

        private fun drawSlice(canvas: Canvas, act: SeedlingActivity, offset: Float, opacity: Float) {
            if (opacity <= .001f) return
            val saved = canvas.save()
            val scale = SeedlingIslandMotion.switchScale(opacity)
            canvas.translate(offset * islandW, 0f)
            canvas.scale(scale, scale, regionRectF.centerX(), regionRectF.centerY())
            drawContent(canvas, act, regionRectF.left, regionRectF.top, islandW, islandH, opacity, recordHits = false)
            canvas.restoreToCount(saved)
        }

        private fun drawContent(
            canvas: Canvas,
            act: SeedlingActivity,
            left: Float,
            top: Float,
            w: Float,
            h: Float,
            alphaScale: Float = 1f,
            recordHits: Boolean = true,
        ) {
            val d = resources.displayMetrics.density
            val alpha = SeedlingTakeoverMotion.contentAlpha(morphU)
            val keep = if (recordHits && morphU >= .999f) -1 else actionRects.size
            if (alpha.capsule > 0f) {
                val save = canvas.saveLayerAlpha(left, top, left + w, top + h, (alpha.capsule * alphaScale * 255).toInt())
                try {
                    val capHeight = minOf(h, params.capsuleHeightPx(d))
                    val scale = SeedlingIslandMotion.glyphScale(alpha.capsule)
                    canvas.translate(0f, SeedlingIslandMotion.glyphShift(alpha.capsule, h, false))
                    canvas.scale(scale, scale, left + w * .5f, top + h * .5f)
                    drawCapsuleContent(canvas, act, left, top + (h - capHeight) * .5f, w, capHeight, d)
                } finally {
                    canvas.restoreToCount(save)
                }
            }
            if (alpha.card > 0f) {
                val save = canvas.saveLayerAlpha(left, top, left + w, top + h, (alpha.card * alphaScale * 255).toInt())
                try {
                    val bodyW = if (morphU < .999f) maxOf(w, cardWidthPx) else w
                    val bodyH = if (morphU < .999f) maxOf(h - cardHeaderPx, cardBodyHeight(act)) else h - cardHeaderPx
                    val scale = SeedlingIslandMotion.glyphScale(alpha.card) * (w / bodyW)
                    canvas.translate(0f, SeedlingIslandMotion.glyphShift(alpha.card, h, true))
                    canvas.scale(scale, scale, left + w * .5f, top + cardHeaderPx)
                    drawCardContent(canvas, act, left + (w - bodyW) * .5f, top + cardHeaderPx, bodyW, bodyH, d)
                } finally {
                    canvas.restoreToCount(save)
                }
            } else {
                actionRects.clear()
                seekBarRect.setEmpty()
            }
            if (keep >= 0) {
                seekBarRect.setEmpty()
                while (actionRects.size > keep) actionRects.removeAt(actionRects.size - 1)
            }
        }

        private fun drawCapsuleContent(canvas: Canvas, act: SeedlingActivity, left: Float, top: Float, w: Float, h: Float, d: Float) {
            val cy = top + h / 2f
            if (isCompactMediaActivity(act)) {
                drawCompactMediaCapsule(canvas, act, left, cy, w, h, d)
                return
            }
            if (SeedlingCapsuleStyle.shouldUse(act)) {
                capsulePainter.draw(
                    canvas, act, SystemClock.elapsedRealtime(), params, d, capsuleHole, left, top, w, h,
                    alpha = 1f,
                    drawIcon = { x, y, size, tint -> drawActivityIcon(canvas, act, x, y, size, tint) },
                    drawWave = { x, y, r, playing -> drawWaveform(canvas, x, y, r, cachedWaveColors, playing) },
                    drawTailIcon = { x, y, size ->
                        drawAsset(canvas, SeedlingDataHook.trailingIconOf(act.id), x, y, size)
                    },
                )
                return
            }

            val isTimer = act.kind == SeedlingKind.TIMER
            capsuleTextPaint.reset()
            capsuleTextPaint.isAntiAlias = true
            capsuleTextPaint.color = Color.WHITE
            capsuleTextPaint.textSize = params.capsuleTextSizePx(d)
            capsuleTextPaint.textAlign = Paint.Align.CENTER
            if (isTimer) {
                capsuleTextPaint.fontFeatureSettings = "tnum"
                capsuleTextPaint.typeface = Typeface.MONOSPACE
            }

            var label = act.compact.label.ifEmpty { act.expanded.title }
            val nowElapsed = SystemClock.elapsedRealtime()
            val timer = if (isTimer) SeedlingTimerText.display(act, nowElapsed) else null
            if (timer != null && timer.digits.isNotEmpty()) {
                label = timer.digits
            }
            if (act.kind == SeedlingKind.RECORDING && act.startedAtElapsedMs > 0L) {
                SeedlingTimerText.countUpLabel(act.startedAtElapsedMs, nowElapsed, "录音中")?.let { label = it }
            }

            val iconR = params.capsuleIconPx(d) / 2f
            val trailingW = if (act.compact.trailing == null) 0f else params.capsuleTrailingPx(d)
            val layout = SeedlingCutoutGeometry.capsuleContent(
                left, w, capsuleHole, params.holeGapPx(d), params.padEndPx(d), iconR, trailingW,
            )
            val symCx = layout[0]
            val textL = layout[1]
            val textR = layout[2]
            val waveCx = layout[3]

            val availTextW = (textR - textL).coerceAtLeast(0f)
            val textCx = (textL + textR) / 2f
            val fullClock = timer != null && timer.digits.isNotEmpty()
            if (fullClock && availTextW > 1f) {
                val digitW = capsuleTextPaint.measureText(label)
                if (digitW > availTextW) capsuleTextPaint.textSize *= (availTextW / digitW)
            }
            val textBaseline = cy - (capsuleTextPaint.ascent() + capsuleTextPaint.descent()) / 2f

            fun truncate(s: String): String {
                if (fullClock) return if (availTextW > 1f) s else ""
                if (availTextW < 20f * d) return ""
                return TextUtils.ellipsize(s, capsuleTextPaint, availTextW, TextUtils.TruncateAt.END).toString()
            }

            if (!fullClock && crossfadeFromAlpha > 0.01f && crossfadeOldLabel.isNotEmpty()) {
                capsuleTextPaint.alpha = (255 * crossfadeFromAlpha).toInt().coerceIn(0, 255)
                canvas.drawText(truncate(crossfadeOldLabel), textCx, textBaseline, capsuleTextPaint)
            }
            capsuleTextPaint.alpha = if (fullClock) 255 else (255 * crossfadeToAlpha).toInt().coerceIn(0, 255)

            val fullW = capsuleTextPaint.measureText(label)
            val lane = SeedlingLaneScroll(fullW, availTextW.coerceAtLeast(24f * d), 28f * d)
            if (!fullClock && availTextW >= 24f * d && fullW > availTextW * 1.15f &&
                lane.scrollable && crossfadeFromAlpha <= 0.01f
            ) {
                val offset = lane.offsetAt(SystemClock.uptimeMillis() - laneEpochMs)
                val clipSave = canvas.save()
                canvas.clipRect(textL, top, textR, top + h)
                capsuleTextPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(label, textL - offset, textBaseline, capsuleTextPaint)
                capsuleTextPaint.textAlign = Paint.Align.CENTER
                canvas.restoreToCount(clipSave)
            } else if (availTextW > 1f) {
                canvas.drawText(truncate(label), textCx, textBaseline, capsuleTextPaint)
            }

            drawActivityIcon(canvas, act, symCx, cy, params.capsuleIconPx(d), Color.WHITE)
            val trailing = act.compact.trailing
            if (trailing is SeedlingElement.Waveform && trailing.active) {
                drawWaveform(canvas, waveCx, cy, 9f * d, cachedWaveColors, active = true)
            }
        }

        /** 绘制紧凑音乐胶囊：左贴边专辑封面 + 中间挖孔 + 右贴边动态彩色波形。 */
        private fun drawCompactMediaCapsule(
            canvas: Canvas, act: SeedlingActivity,
            left: Float, cy: Float, w: Float, h: Float, d: Float,
        ) {
            val coverSize = (h - 6f * d).coerceIn(params.capsuleCoverMinPx(d), params.capsuleCoverMaxPx(d))
            val halfCover = coverSize / 2f
            val waveW = 20f * d
            val pad = params.mediaPadPx(d)
            val gap = params.mediaGapPx(d)
            val ch = capsuleHole
            val kind = ch?.let(SeedlingCutoutGeometry::classify) ?: SeedlingCutoutGeometry.CutoutKind.NONE
            val holeW = ch?.width ?: 0f

            val coverCx: Float
            val waveCx: Float
            when (kind) {
                SeedlingCutoutGeometry.CutoutKind.LEFT -> {
                    // 孔贴左：胶囊左内边距+间隙之后是孔位，封面贴孔右
                    coverCx = left + pad + gap + holeW + gap + halfCover
                    waveCx = left + w - pad - waveW / 2f
                }
                SeedlingCutoutGeometry.CutoutKind.RIGHT -> {
                    coverCx = left + pad + halfCover
                    waveCx = left + w - pad - gap - holeW - gap - waveW / 2f
                }
                else -> {
                    coverCx = left + pad + halfCover
                    waveCx = left + w - pad - waveW / 2f
                }
            }

            val cover = if (!SeedlingDemoCards.owns(act.id)) SeedlingMediaSource.currentCover else null
            tmpRectF.set(coverCx - halfCover, cy - halfCover, coverCx + halfCover, cy + halfCover)
            if (cover != null && !cover.isRecycled) {
                val save = canvas.save()
                clipPath.reset()
                clipPath.addRoundRect(tmpRectF, 5f * d, 5f * d, Path.Direction.CW)
                canvas.clipPath(clipPath)
                canvas.drawBitmap(cover, null, tmpRectF, null)
                canvas.restoreToCount(save)
            } else {
                fillPaint.shader = LinearGradient(
                    tmpRectF.left, tmpRectF.top, tmpRectF.right, tmpRectF.bottom,
                    0xFF5A428A.toInt(), 0xFF28587A.toInt(), Shader.TileMode.CLAMP,
                )
                canvas.drawRoundRect(tmpRectF, 5f * d, 5f * d, fillPaint)
                fillPaint.shader = null
                drawSymbol(canvas, act.compact.leading ?: SeedlingElement.Symbol("MUSIC"), coverCx, cy, halfCover * 0.56f, Color.WHITE)
            }

            val trailing = act.compact.trailing
            val waveActive = trailing is SeedlingElement.Waveform && trailing.active
            val colors = waveformColorsForCover(cover)
            drawWaveform(canvas, waveCx, cy, 9.5f * d, colors, active = waveActive)
        }

        /** 绘制展开大卡内容：音乐大卡含右上角应用图标、细进度条两端时间戳与去蓝底控制行。 */
        private class Detail(val source: String, val lines: Int, val layout: StaticLayout)
        private val detailLayouts = android.util.LruCache<String, Detail>(6)
        private val artworkPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        private fun detailLayout(id: String, value: String, width: Int, maxLines: Int): StaticLayout {
            val old = detailLayouts.get(id)
            if (old != null && old.layout.width == width && old.source == value && old.lines == maxLines &&
                old.layout.paint.textSize == cardSubPaint.textSize && old.layout.paint.alpha == cardSubPaint.alpha) return old.layout
            return StaticLayout.Builder.obtain(value, 0, value.length, TextPaint(cardSubPaint), width)
                .setIncludePad(false)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setMaxLines(maxLines)
                .build().also { detailLayouts.put(id, Detail(value, maxLines, it)) }
        }

        private fun drawCardContent(canvas: Canvas, act: SeedlingActivity, left: Float, top: Float, w: Float, h: Float, d: Float) {
            val exp = act.expanded
            val plan = expandedPlan(act)
            val ink = Color.WHITE
            val pad = minOf(params.cardContentPadPx(d), w * .12f)
            val now = SystemClock.elapsedRealtime()
            var big = exp.title.ifBlank { act.compact.label }.trim().take(256)
            var small = exp.subtitle
            if (act.kind == SeedlingKind.TIMER) {
                val timer = SeedlingTimerText.display(act, now)
                if (timer.digits.isNotEmpty()) {
                    big = timer.digits
                    small = exp.title
                }
            } else if (act.kind == SeedlingKind.RECORDING && act.startedAtElapsedMs > 0L) {
                SeedlingTimerText.countUpLabel(act.startedAtElapsedMs, now, "")?.let { big = it.trim() }
                small = exp.title
            } else if (act.kind == SeedlingKind.RECORDING && exp.timerSnapshot.isNotEmpty()) {
                big = exp.timerSnapshot
                small = "录音已暂停"
            }

            val isMedia = act.kind == SeedlingKind.MEDIA
            val timeCard = act.kind == SeedlingKind.TIMER || act.kind == SeedlingKind.RECORDING
            if (!isMedia && !timeCard) {
                small = SeedlingExpandedLayout.detail(act, exp.body.isNotEmpty() && BlurDrawHook.isKeyguardLockedForIsland())
                if (big.isBlank()) big = small.substringBefore('\n')
                if (small == big) small = ""
            }
            val cover = if (isMedia && !SeedlingDemoCards.owns(act.id)) SeedlingMediaSource.currentCover else null
            val iconR = minOf(params.cardIconRadiusPx(d), w * .09f)
            var textX = left + pad + iconR * 2f + 12f * d
            val contentHeight = (h - plan.footer * d).coerceAtLeast(1f)
            val centerY = top + contentHeight / 2f
            var mediaBadgeReserve = 0f

            if (isMedia) {
                val art = params.mediaCoverPx(d)
                val artTop = top + 12f * d
                tmpRectF.set(left + pad, artTop, left + pad + art * 2f, artTop + art * 2f)
                if (cover != null && !cover.isRecycled) {
                    val save = canvas.save()
                    clipPath.reset()
                    clipPath.addRoundRect(tmpRectF, 9f * d, 9f * d, Path.Direction.CW)
                    canvas.clipPath(clipPath)
                    val side = minOf(cover.width, cover.height)
                    val cropX = (cover.width - side) / 2
                    val cropY = (cover.height - side) / 2
                    tmpRect.set(cropX, cropY, cropX + side, cropY + side)
                    canvas.drawBitmap(cover, tmpRect, tmpRectF, artworkPaint)
                    canvas.restoreToCount(save)
                } else {
                    fillPaint.shader = LinearGradient(
                        tmpRectF.left, tmpRectF.top, tmpRectF.right, tmpRectF.bottom,
                        0xFF453366.toInt(), 0xFF234766.toInt(), Shader.TileMode.CLAMP,
                    )
                    canvas.drawRoundRect(tmpRectF, 9f * d, 9f * d, fillPaint)
                    fillPaint.shader = null
                    drawSymbol(canvas, act.compact.leading, left + pad + art, artTop + art, 14f * d, ink)
                }
                strokePaint.strokeWidth = 0.6f * d
                strokePaint.color = 0x26FFFFFF
                canvas.drawRoundRect(tmpRectF, 9f * d, 9f * d, strokePaint)
                textX = left + pad + art * 2f + 14f * d

                // 音乐大卡右上角绘制 22dp 圆角来源应用小图标
                val badgeSize = 22f * d
                val badgeCx = left + w - pad - badgeSize / 2f
                val badgeCy = artTop + badgeSize / 2f
                val appIcon = resolveAppIcon(act.source)
                if (appIcon != null) {
                    tmpRectF.set(badgeCx - badgeSize / 2f, badgeCy - badgeSize / 2f, badgeCx + badgeSize / 2f, badgeCy + badgeSize / 2f)
                    val save = canvas.save()
                    clipPath.reset()
                    clipPath.addRoundRect(tmpRectF, 6f * d, 6f * d, Path.Direction.CW)
                    canvas.clipPath(clipPath)
                    appIcon.setBounds(tmpRectF.left.toInt(), tmpRectF.top.toInt(), tmpRectF.right.toInt(), tmpRectF.bottom.toInt())
                    appIcon.draw(canvas)
                    canvas.restoreToCount(save)
                    mediaBadgeReserve = badgeSize + 8f * d
                }
            } else {
                val iconColor = when (act.kind) {
                    SeedlingKind.TIMER -> 0xFFFFB347.toInt()
                    SeedlingKind.RECORDING -> 0xFFFF5A5F.toInt()
                    else -> ink
                }
                if (act.kind == SeedlingKind.TIMER || act.kind == SeedlingKind.RECORDING) {
                    drawSymbol(canvas, act.compact.leading, left + pad + iconR, centerY, iconR, iconColor)
                } else {
                    drawActivityIcon(canvas, act, left + pad + iconR, centerY, iconR * 2f, iconColor)
                }
            }

            textX += if (isMedia) params.mediaTextOffsetXPx(d) else params.compactTextOffsetXPx(d)
            cardTitlePaint.reset()
            cardTitlePaint.isAntiAlias = true
            cardTitlePaint.color = ink
            cardTitlePaint.textSize = if (isMedia) params.mediaTitleSizePx(d) else if (timeCard) params.timerTitleSizePx(d) else params.compactTitleSizePx(d)
            cardTitlePaint.isFakeBoldText = true
            cardTitlePaint.textAlign = Paint.Align.LEFT
            if (act.kind == SeedlingKind.TIMER) {
                cardTitlePaint.typeface = Typeface.MONOSPACE
                cardTitlePaint.fontFeatureSettings = "tnum"
            }

            cardSubPaint.reset()
            cardSubPaint.isAntiAlias = true
            cardSubPaint.color = ink
            cardSubPaint.alpha = 178
            cardSubPaint.textSize = if (isMedia) params.mediaSubtitleSizePx(d) else params.compactSubtitleSizePx(d)
            cardSubPaint.textAlign = Paint.Align.LEFT

            val actions = exp.actions
            val rowActions = plan.rows > 0
            val actionReserveW = if (rowActions || actions.isEmpty()) {
                mediaBadgeReserve
            } else {
                measureInlineActionsWidth(actions, d) + 8f * d
            }
            val textRight = left + w - pad - actionReserveW
            val maxTextW = (textRight - textX).coerceAtLeast(1f)
            if (timeCard && cardTitlePaint.measureText(big) > maxTextW) {
                cardTitlePaint.textSize *= (maxTextW / cardTitlePaint.measureText(big)).coerceAtMost(1f)
            }

            val detail = if (!isMedia && !timeCard && small.isNotEmpty()) {
                detailLayout(act.id, small, maxTextW.toInt().coerceAtLeast(1), plan.details)
            } else null
            val textCenter = centerY + params.compactTextOffsetYPx(d)
            val mediaTextDy = params.mediaTextOffsetYPx(d)
            val lineGap = maxOf(2f * d, params.lyricOffsetPx(d) - cardSubPaint.textSize)
            val titleHeight = cardTitlePaint.descent() - cardTitlePaint.ascent()
            val subHeight = when {
                detail != null -> detail.height.toFloat()
                small.isEmpty() -> 0f
                else -> cardSubPaint.descent() - cardSubPaint.ascent()
            }
            val blockHeight = titleHeight + if (subHeight > 0f) lineGap + subHeight else 0f
            val bigBase = if (isMedia) top + params.mediaTitleBaselinePx(d) + mediaTextDy
                else textCenter - blockHeight / 2f - cardTitlePaint.ascent()
            val detailTop = bigBase + cardTitlePaint.descent() + lineGap
            val smallBase = if (isMedia) top + params.mediaSubtitleBaselinePx(d) + mediaTextDy else detailTop - cardSubPaint.ascent()

            canvas.drawText(
                TextUtils.ellipsize(big, cardTitlePaint, maxTextW, TextUtils.TruncateAt.END).toString(),
                textX, bigBase, cardTitlePaint,
            )

            // 媒体卡开启歌词时优先展示歌词行
            val lyricText = if (isMedia && SeedlingTakeoverHook.takeoverLyricsEnabled()) {
                exp.lyricsLine.ifEmpty { if (SeedlingLyricsBridge.hasLyrics()) SeedlingLyricsBridge.currentLine()?.text ?: "" else "" }
            } else ""

            if (lyricText.isNotEmpty()) {
                cardSubPaint.alpha = 185
                cardSubPaint.textSize = params.lyricSizePx(d).coerceAtLeast(11f * d)
                canvas.drawText(
                    TextUtils.ellipsize(lyricText, cardSubPaint, maxTextW, TextUtils.TruncateAt.END).toString(),
                    textX, smallBase, cardSubPaint,
                )
            } else if (small.isNotEmpty()) {
                if (detail != null) {
                    val save = canvas.save()
                    canvas.translate(textX, detailTop)
                    detail.draw(canvas)
                    canvas.restoreToCount(save)
                } else {
                    canvas.drawText(
                        TextUtils.ellipsize(small, cardSubPaint, maxTextW, TextUtils.TruncateAt.END).toString(),
                        textX, smallBase, cardSubPaint,
                    )
                }
            }

            val barLeft = left + pad
            val barRight = left + w - pad
            val barY = top + h - if (isMedia) maxOf(params.mediaBarBottomPx(d), SeedlingExpandedLayout.MEDIA_TRACK_BOTTOM * d)
                else (plan.controls + 14f) * d

            if (exp.durationMs > 0) {
                val pos = (exp.positionMs + if (exp.playing) ((now - exp.positionAtElapsedMs) * exp.playbackSpeed).toLong() else 0L)
                    .coerceIn(0L, exp.durationMs)
                val dragging = seekDragActive && !stackSecondaryDrawing
                val frac = if (dragging) seekDragFraction else (pos.toFloat() / exp.durationMs).coerceIn(0f, 1f)
                val displayPos = if (dragging) (exp.durationMs * seekDragFraction).toLong() else pos

                timeTextPaint.textSize = 10f * d
                timeTextPaint.color = 0xA6FFFFFF.toInt()
                val posStr = formatTimeMs(displayPos)
                val durStr = formatTimeMs(exp.durationMs)
                val timeW = maxOf(timeTextPaint.measureText(posStr), timeTextPaint.measureText(durStr))
                val timeGap = 8f * d
                val trackLeft = barLeft + timeW + timeGap
                val trackRight = barRight - timeW - timeGap
                val timeBaseline = barY - (timeTextPaint.ascent() + timeTextPaint.descent()) / 2f

                timeTextPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(posStr, barLeft, timeBaseline, timeTextPaint)
                timeTextPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(durStr, barRight, timeBaseline, timeTextPaint)

                if (trackRight > trackLeft + 12f * d) {
                    seekBarRect.set(
                        trackLeft - bodyOffsetX, barY - bodyOffsetY - 10f * d,
                        trackRight - bodyOffsetX, barY - bodyOffsetY + 10f * d,
                    )
                    linePaint.strokeWidth = 3f * d
                    linePaint.color = 0x38FFFFFF
                    canvas.drawLine(trackLeft, barY, trackRight, barY, linePaint)
                    val knobX = trackLeft + (trackRight - trackLeft) * frac
                    linePaint.color = 0xE6FFFFFF.toInt()
                    canvas.drawLine(trackLeft, barY, knobX, barY, linePaint)
                    fillPaint.shader = null
                    fillPaint.color = Color.WHITE
                    canvas.drawCircle(knobX, barY, if (dragging) 5.5f * d else 3.8f * d, fillPaint)
                } else {
                    seekBarRect.setEmpty()
                }
            } else {
                seekBarRect.setEmpty()
            }

            val chargeCard = SeedlingCapsuleStyle.isCharging(act)
            if (!chargeCard) exp.progress?.let { pr ->
                val barW = barRight - barLeft
                linePaint.strokeWidth = 4f * d
                linePaint.color = 0x30FFFFFF
                canvas.drawLine(barLeft, barY, barRight, barY, linePaint)
                var acc = 0f
                pr.segments.forEach { seg ->
                    val segStart = barLeft + barW * acc
                    val segEnd = barLeft + barW * (acc + seg.fraction).coerceAtMost(1f)
                    val done = (pr.fraction - acc).coerceIn(0f, seg.fraction) / seg.fraction.coerceAtLeast(0.001f)
                    if (done > 0f) {
                        linePaint.color = seg.colorArgb
                        canvas.drawLine(segStart, barY, segStart + (segEnd - segStart) * done, barY, linePaint)
                    }
                    acc += seg.fraction
                }
            }
            if (!chargeCard && exp.progress == null) {
                exp.progressFraction?.let { frac ->
                    linePaint.strokeWidth = 4f * d
                    linePaint.color = SeedlingDataHook.progressBackgroundColorOf(act.id) ?: 0x30FFFFFF
                    val marker = SeedlingDataHook.progressIconOf(act.id)
                    val inset = if (marker != null) 7f * d else 0f
                    val start = barLeft + inset
                    val end = maxOf(start, barRight - inset)
                    val pos = start + (end - start) * frac.coerceIn(0f, 1f)
                    canvas.drawLine(start, barY, end, barY, linePaint)
                    linePaint.color = act.compact.progressColorArgb ?: 0xE6FFFFFF.toInt()
                    canvas.drawLine(start, barY, pos, barY, linePaint)
                    drawAsset(canvas, marker, pos, barY, 14f * d)
                }
            }

            if (exp.milestone && milestoneShownAtMs > 0L) {
                val elapsed = SystemClock.uptimeMillis() - milestoneShownAtMs
                if (elapsed in 0..MILESTONE_SWEEP_MS) {
                    val t = elapsed / MILESTONE_SWEEP_MS.toFloat()
                    val sweepX = left + w * t
                    fillPaint.shader = LinearGradient(
                        sweepX - 30f * d, top, sweepX + 30f * d, top,
                        intArrayOf(0x00FFFFFF, 0x60FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP,
                    )
                    tmpRectF.set(left, top, left + w, top + h)
                    val rr = params.cardRadiusPx(d)
                    canvas.drawRoundRect(tmpRectF, rr, rr, fillPaint)
                    fillPaint.shader = null
                }
            }

            drawCardActions(canvas, act, actions, left, top, w, h, pad, centerY, isMedia, plan, d)
        }

        private fun isPillTextAction(action: SeedlingAction, isMedia: Boolean): Boolean =
            !isMedia && action.symbol == "INFO" && action.label.isNotBlank()

        private fun measurePillActionWidth(action: SeedlingAction, d: Float): Float {
            pillTextPaint.textSize = 12f * d
            val text = action.label.take(64)
            return (pillTextPaint.measureText(text) + 20f * d).coerceIn(48f * d, 84f * d)
        }

        private fun measureInlineActionsWidth(actions: List<SeedlingAction>, d: Float): Float {
            val gap = 8f * d
            var total = 0f
            actions.forEachIndexed { idx, action ->
                if (idx > 0) total += gap
                total += if (isPillTextAction(action, isMedia = false)) {
                    measurePillActionWidth(action, d)
                } else {
                    36f * d
                }
            }
            return total
        }

        /** 绘制卡片交互按钮：音乐大卡去蓝底改轻毛玻璃白底/纯白矢量；通知卡 INFO 改文字胶囊。 */
        private fun drawCardActions(
            canvas: Canvas,
            act: SeedlingActivity,
            actions: List<SeedlingAction>,
            left: Float,
            top: Float,
            w: Float,
            h: Float,
            pad: Float,
            centerY: Float,
            isMedia: Boolean,
            plan: SeedlingExpandedLayout.Plan,
            d: Float,
        ) {
            if (actions.isEmpty()) return
            if (plan.rows > 0) {
                actions.forEachIndexed { index, action ->
                    val row = index / plan.columns
                    val count = minOf(plan.columns, actions.size - row * plan.columns)
                    val buttonY = top + h - (26f + (plan.rows - 1 - row) * 44f) * d
                    val buttonStep = (w - 2f * pad) / count
                    val cx = left + pad + (index % plan.columns + 0.5f) * buttonStep
                    val buttonR = minOf(18f * d, buttonStep * .42f)
                    val hitR = minOf(22f * d, buttonStep / 2f)
                    val pill = isPillTextAction(action, isMedia)
                    val hitW = if (pill) minOf(buttonStep * .5f, 76f * d) else hitR
                    actionRects += CardButtonHit(
                        RectF(
                            cx - hitW - bodyOffsetX, buttonY - hitR - bodyOffsetY,
                            cx + hitW - bodyOffsetX, buttonY + hitR - bodyOffsetY,
                        ),
                        act.id, action,
                    )
                    if (pill) {
                        val half = (hitW - 4f * d).coerceAtLeast(1f)
                        val radius = 17f * d
                        fillPaint.shader = null
                        fillPaint.color = if (action.enabled) 0x30FFFFFF else 0x17FFFFFF
                        canvas.drawRoundRect(cx - half, buttonY - radius, cx + half, buttonY + radius, radius, radius, fillPaint)
                        pillTextPaint.textSize = 13f * d
                        pillTextPaint.color = if (action.enabled) Color.WHITE else 0x66FFFFFF
                        val text = TextUtils.ellipsize(action.label, pillTextPaint, (2f * half - 12f * d).coerceAtLeast(1f), TextUtils.TruncateAt.END)
                        canvas.drawText(text.toString(), cx, buttonY - (pillTextPaint.ascent() + pillTextPaint.descent()) * .5f, pillTextPaint)
                    } else if (isMedia) {
                        val isPlayPause = action.symbol == "PLAY" || action.symbol == "PAUSE"
                        if (isPlayPause) {
                            fillPaint.shader = null
                            fillPaint.color = if (action.enabled) 0x38FFFFFF else 0x1EFFFFFF
                            canvas.drawCircle(cx, buttonY, buttonR, fillPaint)
                        }
                        val symbolInk = when {
                            !action.enabled -> 0x55FFFFFF
                            action.symbol == "HEART" && action.selected -> 0xFFFF5A79.toInt()
                            else -> Color.WHITE
                        }
                        val iconR = if (isPlayPause) minOf(9f * d, buttonR * 0.52f) else minOf(10f * d, buttonR * 0.58f)
                        drawSymbol(canvas, SeedlingElement.Symbol(action.symbol), cx, buttonY, iconR, symbolInk)
                    } else {
                        drawStandardCircleAction(canvas, action, cx, buttonY, buttonR, d)
                    }
                }
                return
            }

            // 非音乐卡右侧行内排布：自右向左依次排布胶囊文字按钮与圆形按钮
            val gap = 8f * d
            var cursorRight = left + w - pad
            for (i in actions.indices.reversed()) {
                val action = actions[i]
                if (isPillTextAction(action, isMedia = false)) {
                    val pw = measurePillActionWidth(action, d)
                    val ph = 28f * d
                    val pr = ph / 2f
                    val pl = cursorRight - pw
                    val pt = centerY - ph / 2f
                    tmpRectF.set(pl, pt, cursorRight, pt + ph)
                    fillPaint.shader = null
                    fillPaint.color = if (action.enabled) 0x33FFFFFF else 0x1CFFFFFF
                    canvas.drawRoundRect(tmpRectF, pr, pr, fillPaint)
                    strokePaint.strokeWidth = 0.6f * d
                    strokePaint.color = 0x2AFFFFFF
                    canvas.drawRoundRect(tmpRectF, pr, pr, strokePaint)

                    pillTextPaint.textSize = 12f * d
                    pillTextPaint.color = if (action.enabled) Color.WHITE else 0x66FFFFFF
                    val text = TextUtils.ellipsize(action.label, pillTextPaint, pw - 14f * d, TextUtils.TruncateAt.END).toString()
                    val baseline = centerY - (pillTextPaint.ascent() + pillTextPaint.descent()) / 2f
                    canvas.drawText(text, tmpRectF.centerX(), baseline, pillTextPaint)

                    val hitPad = 4f * d
                    actionRects += CardButtonHit(
                        RectF(
                            pl - hitPad - bodyOffsetX, pt - hitPad - bodyOffsetY,
                            cursorRight + hitPad - bodyOffsetX, pt + ph + hitPad - bodyOffsetY,
                        ),
                        act.id, action,
                    )
                    cursorRight = pl - gap
                } else {
                    val btnR = 17f * d
                    val cx = cursorRight - btnR
                    drawStandardCircleAction(canvas, action, cx, centerY, btnR, d)
                    val hitR = 21f * d
                    actionRects += CardButtonHit(
                        RectF(
                            cx - hitR - bodyOffsetX, centerY - hitR - bodyOffsetY,
                            cx + hitR - bodyOffsetX, centerY + hitR - bodyOffsetY,
                        ),
                        act.id, action,
                    )
                    cursorRight = cx - btnR - gap
                }
            }
        }

        private fun drawStandardCircleAction(
            canvas: Canvas, action: SeedlingAction, cx: Float, cy: Float, r: Float, d: Float,
        ) {
            val fill = when {
                !action.enabled -> 0x22FFFFFF
                action.symbol == "PHONE_END" -> 0xFFC9343A.toInt()
                action.symbol == "PHONE" -> 0xFF158241.toInt()
                action.primary || action.selected -> 0x42FFFFFF
                else -> 0x2EFFFFFF
            }
            fillPaint.shader = null
            fillPaint.color = fill
            canvas.drawCircle(cx, cy, r, fillPaint)
            val symbolInk = if (action.enabled) Color.WHITE else 0x66FFFFFF
            drawSymbol(canvas, SeedlingElement.Symbol(action.symbol), cx, cy, minOf(9f * d, r * 0.56f), symbolInk)
        }

        private val actionRects = mutableListOf<CardButtonHit>()
        private val cardStackHits = mutableListOf<ActionHit>()
        private val seekBarRect = RectF()
        private var seekDragActive = false
        private var seekDragFraction = 0f
        private var stackSecondaryDrawing = false

        private fun foreheadPath(region: RectF, cornerR: Float, notch: FloatArray): Path {
            val p = sharedPath
            p.reset()
            val nl = notch[0]
            val nr = notch[1]
            val ny = notch[2]
            val cx = (nl + nr) / 2f
            val hw = (nr - nl) / 2f
            p.moveTo(region.left + cornerR, region.top)
            p.lineTo(nl, region.top)
            p.cubicTo(nl + hw * 0.3f, region.top, nl + hw * 0.3f, ny, cx, ny)
            p.cubicTo(nr - hw * 0.3f, ny, nr - hw * 0.3f, region.top, nr, region.top)
            p.lineTo(region.right - cornerR, region.top)
            p.quadTo(region.right, region.top, region.right, region.top + cornerR)
            p.lineTo(region.right, region.bottom - cornerR)
            p.quadTo(region.right, region.bottom, region.right - cornerR, region.bottom)
            p.lineTo(region.left + cornerR, region.bottom)
            p.quadTo(region.left, region.bottom, region.left, region.bottom - cornerR)
            p.lineTo(region.left, region.top + cornerR)
            p.quadTo(region.left, region.top, region.left + cornerR, region.top)
            p.close()
            return p
        }

        /** 绘制竖排副卡，统一走液态玻璃管线与轻暗底高光描边。 */
        private fun drawOpStackExtras(canvas: Canvas, left: Float, top: Float, w: Float, h: Float, glassOn: Boolean) {
            val d = resources.displayMetrics.density
            cardStackHits.clear()
            if (opCards.isEmpty()) return
            val gap = params.cardStackGapPx(d)
            val rr = params.cardRadiusPx(d)
            val baseId = System.identityHashCode(this)
            val cardAlpha = SeedlingIslandMotion.stackAlpha(morphU)
            var ct = top + h + gap
            opCards.forEachIndexed { idx, a ->
                val reveal = SeedlingCardReveal.progress(morphU, idx)
                val alpha = cardAlpha * reveal
                val rowH = cardBodyHeight(a)
                val rowTop = ct
                val r = RectF(left, rowTop, left + w, rowTop + rowH)
                ct += rowH + gap
                if (alpha <= 0.01f) return@forEachIndexed
                val localLeft = left - bodyOffsetX
                val slide = SeedlingCardReveal.slideOffsetPx(reveal, 12f * d)
                val localTop = r.top - bodyOffsetY + slide
                cardStackHits += ActionHit(RectF(localLeft, localTop, localLeft + w, localTop + rowH), a.id)
                val layerSave = canvas.saveLayerAlpha(r.left, r.top + slide, r.right, r.bottom + slide,
                    (alpha * 255f).toInt().coerceIn(0, 255))
                val cardSave = canvas.save()
                canvas.translate(0f, slide)
                scalePressedCard(canvas, a.id, r.centerX(), r.centerY())

                if (glassOn) {
                    val secId = baseId + 100 + idx
                    drawGlassCardBackground(
                        canvas, secId, w.toInt().coerceAtLeast(1), rowH.toInt().coerceAtLeast(1),
                        r, rr, null, 1f, left, rowTop,
                    )
                } else {
                    fillPaint.shader = null
                    fillPaint.color = 0xFF0E1016.toInt()
                    canvas.drawRoundRect(r, rr, rr, fillPaint)
                }
                if (SeedlingTakeoverHook.takeoverAmbientStroke()) {
                    drawAmbientStroke(canvas, r, rr)
                }

                val savedSeek = RectF(seekBarRect)
                val firstButton = actionRects.size
                stackSecondaryDrawing = true
                drawCardContent(canvas, a, left, rowTop, w, rowH, d)
                if (slide != 0f) {
                    for (i in firstButton until actionRects.size) actionRects[i].rect.offset(0f, slide)
                }
                stackSecondaryDrawing = false
                canvas.restoreToCount(cardSave)
                canvas.restoreToCount(layerSave)
                seekBarRect.set(savedSeek)
            }
        }

        /** 绘制随背景明暗自适应的环境描边，圆角与卡片主圆角同源。 */
        private fun drawAmbientStroke(canvas: Canvas, region: RectF, cornerR: Float) {
            val d = resources.displayMetrics.density
            val cx = region.centerX().toInt()
            val cy = region.centerY().toInt()
            val brightness = BlurDrawHook.localBrightnessAt(cx, cy)
            if (brightness in 0..255) {
                val light = brightness > 33
                val strokeAlpha = if (light) 0x52 else 0x1E
                strokePaint.strokeWidth = 1f * d
                strokePaint.color = (strokeAlpha shl 24) or 0xFFFFFF
                canvas.drawRoundRect(region, cornerR, cornerR, strokePaint)
            }
            if (morphU < 0.3f && capsuleHole == null) {
                val t = (SystemClock.uptimeMillis() % 4000L) / 4000f
                val breath = 0.5f + 0.4f * sin(t * 6.283f)
                val mr = 4f * d
                val mx = region.left + 12f * d
                val my = region.centerY()
                val layer = canvas.saveLayer(mx - mr * 2, my - mr * 2, mx + mr * 2, my + mr * 2, null)
                fillPaint.shader = null
                fillPaint.color = ((255 * breath * 0.35f).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
                canvas.drawCircle(mx, my, mr, fillPaint)
                canvas.drawCircle(mx + mr * 0.5f, my - mr * 0.2f, mr * 0.85f, clearPaint)
                canvas.restoreToCount(layer)
            }
        }

        private val satelliteRects = mutableListOf<ActionHit>()
        private val satelliteFade = SeedlingCrossfade(165L)
        private var satelliteSince = 0L
        private var shownSatellite: SeedlingActivity? = null
        private var leavingSatellite: SeedlingActivity? = null

        fun satelliteBounds(): List<RectF> = satelliteRects.map { it.rect }

        fun hasActiveSatelliteFade(nowMs: Long): Boolean {
            if (morphU >= 0.3f) return false
            if (shownSatellite == null && leavingSatellite == null) return false
            val motion = satelliteFade.sample((nowMs - satelliteSince).coerceAtLeast(0L))
            if (motion.done) {
                leavingSatellite = null
                return false
            }
            return true
        }

        override fun onWindowVisibilityChanged(visibility: Int) {
            super.onWindowVisibilityChanged(visibility)
            if (visibility == VISIBLE) {
                scheduleTickIfNeeded()
                BlurDrawHook.startIslandRegionCapture()
            } else {
                cancelSlowTick()
            }
        }

        fun lastBodyScreenRect(originX: Int, originY: Int): RectF {
            val l = islandLeftPx + bodyOffsetX
            val t = islandTop + bodyOffsetY
            val cx = l + islandW / 2f
            val cy = t + islandH / 2f
            val hw = islandW / 2f * bodyScale
            val hh = islandH / 2f * bodyScale
            return RectF(
                originX + cx - hw, originY + cy - hh,
                originX + cx + hw, originY + cy + hh,
            )
        }

        fun satelliteBoundsScreen(originX: Int, originY: Int): List<RectF> =
            satelliteRects.map {
                toScreenRect(it.rect).apply { offset(originX.toFloat(), originY.toFloat()) }
            }

        fun opStackScreenRects(originX: Int, originY: Int): List<RectF> =
            cardStackHits.map {
                toScreenRect(it.rect).apply { offset(originX.toFloat(), originY.toFloat()) }
            }

        /** 绘制右侧小圆副岛与多活动左右弧形括号。 */
        private fun drawSatellites(canvas: Canvas, mainLeft: Float, top: Float, mainW: Float, mainH: Float, glassOn: Boolean) {
            satelliteRects.clear()
            if (morphU >= 0.3f) {
                shownSatellite = null
                leavingSatellite = null
                return
            }
            val sat = stackCandidates.getOrNull(1)
            val now = SystemClock.uptimeMillis()
            if (sat?.id != shownSatellite?.id) {
                leavingSatellite = shownSatellite
                shownSatellite = sat
                satelliteSince = now
                ensureAnimRunning()
            }
            if (sat == null && leavingSatellite == null) return
            val motion = satelliteFade.sample((now - satelliteSince).coerceAtLeast(0L))
            if (motion.done) leavingSatellite = null
            val d = resources.displayMetrics.density
            val diameter = params.satelliteSizePx(d)
            val radius = diameter / 2f
            val cy = top + mainH / 2f
            val left = mainLeft + mainW + params.satelliteGapPx(d)
            val cx = left + radius
            val fade = 1f - smoothstep(morphU / 0.3f)

            fun bubble(entry: SeedlingActivity, opacity: Float) {
                val alpha = (255 * fade * opacity).toInt().coerceIn(0, 255)
                val x = cx - (1f - opacity) * 5f * d
                fillPaint.shader = null
                fillPaint.color = if (glassOn) {
                    ((alpha * 0.78f).toInt().coerceIn(0, 255) shl 24) or 0x0A0C12
                } else {
                    alpha shl 24
                }
                canvas.drawCircle(x, cy, radius, fillPaint)
                if (glassOn) {
                    strokePaint.strokeWidth = 0.8f * d
                    strokePaint.color = ((alpha * 0.24f).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
                    canvas.drawCircle(x, cy, radius - 0.4f * d, strokePaint)
                }
                if (capsulePainter.drawBattery(canvas, entry, x, cy, radius * 1.38f, alpha / 255f)) return
                if (drawAsset(canvas, SeedlingDataHook.iconOf(entry.id), x, cy, radius * 1.38f, alpha)) return
                drawSymbol(
                    canvas, entry.compact.leading ?: SeedlingElement.Symbol("INFO"),
                    x, cy, 6f * d, (alpha shl 24) or 0xFFFFFF,
                )
            }

            leavingSatellite?.let { bubble(it, motion.fromAlpha) }
            if (sat == null) return
            bubble(sat, motion.toAlpha)
            val rect = RectF(left - bodyOffsetX, cy - radius - bodyOffsetY, left + diameter - bodyOffsetX, cy + radius - bodyOffsetY)
            satelliteRects += ActionHit(rect, sat.id)
            if (stackCandidates.size < 3) return

            linePaint.strokeWidth = 1.5f * d
            linePaint.color = (((255 * fade * motion.toAlpha).toInt().coerceIn(0, 255)) shl 24) or 0xC7CCD7
            val height = 16f * d
            val inset = 1.5f * d
            val arcWidth = 6f * d
            canvas.drawArc(mainLeft - inset - arcWidth, cy - height / 2, mainLeft - inset, cy + height / 2, 110f, 140f, false, linePaint)
            val right = left + diameter + inset
            canvas.drawArc(right, cy - height / 2, right + arcWidth, cy + height / 2, -70f, 140f, false, linePaint)
        }

        private fun drawSymbol(
            canvas: Canvas,
            el: SeedlingElement?,
            cx: Float,
            cy: Float,
            r: Float,
            color: Int = Color.WHITE,
        ) {
            if (el !is SeedlingElement.Symbol) return
            fillPaint.shader = null
            fillPaint.color = color
            strokePaint.color = color
            linePaint.color = color
            when (el.name) {
                "PLAY" -> {
                    sharedPath.reset()
                    sharedPath.moveTo(cx - r * 0.45f, cy - r * 0.92f)
                    sharedPath.lineTo(cx + r * 0.92f, cy)
                    sharedPath.lineTo(cx - r * 0.45f, cy + r * 0.92f)
                    sharedPath.close()
                    canvas.drawPath(sharedPath, fillPaint)
                }
                "PAUSE" -> {
                    val rr = r * 0.14f
                    canvas.drawRoundRect(cx - r * 0.68f, cy - r * 0.9f, cx - r * 0.2f, cy + r * 0.9f, rr, rr, fillPaint)
                    canvas.drawRoundRect(cx + r * 0.2f, cy - r * 0.9f, cx + r * 0.68f, cy + r * 0.9f, rr, rr, fillPaint)
                }
                "SKIP_NEXT", "SKIP_PREV" -> {
                    val dir = if (el.name == "SKIP_NEXT") 1f else -1f
                    sharedPath.reset()
                    sharedPath.moveTo(cx - dir * r * 0.9f, cy - r * 0.85f)
                    sharedPath.lineTo(cx + dir * r * 0.35f, cy)
                    sharedPath.lineTo(cx - dir * r * 0.9f, cy + r * 0.85f)
                    sharedPath.close()
                    canvas.drawPath(sharedPath, fillPaint)
                    val rr = r * 0.12f
                    val barL = if (dir > 0) cx + r * 0.42f else cx - r * 0.72f
                    val barR = if (dir > 0) cx + r * 0.72f else cx - r * 0.42f
                    canvas.drawRoundRect(barL, cy - r * 0.85f, barR, cy + r * 0.85f, rr, rr, fillPaint)
                }
                "HEART" -> {
                    sharedPath.reset()
                    sharedPath.moveTo(cx, cy + r * 0.9f)
                    sharedPath.cubicTo(cx - r * 1.4f, cy - r * 0.1f, cx - r * 0.7f, cy - r * 1.1f, cx, cy - r * 0.35f)
                    sharedPath.cubicTo(cx + r * 0.7f, cy - r * 1.1f, cx + r * 1.4f, cy - r * 0.1f, cx, cy + r * 0.9f)
                    sharedPath.close()
                    canvas.drawPath(sharedPath, fillPaint)
                }
                "MIC" -> {
                    canvas.drawRoundRect(cx - r * 0.35f, cy - r, cx + r * 0.35f, cy + r * 0.2f, r * 0.35f, r * 0.35f, fillPaint)
                    strokePaint.strokeWidth = r * 0.18f
                    canvas.drawArc(cx - r * 0.7f, cy - r * 0.5f, cx + r * 0.7f, cy + r * 0.7f, 0f, 180f, false, strokePaint)
                    canvas.drawLine(cx, cy + r * 0.7f, cx, cy + r, strokePaint)
                }
                "TIMER" -> {
                    strokePaint.strokeWidth = r * 0.18f
                    canvas.drawCircle(cx, cy, r * 0.85f, strokePaint)
                    canvas.drawLine(cx, cy, cx, cy - r * 0.55f, strokePaint)
                    canvas.drawLine(cx, cy, cx + r * 0.4f, cy, strokePaint)
                }
                "BATTERY" -> {
                    strokePaint.strokeWidth = r * 0.16f
                    canvas.drawRoundRect(cx - r, cy - r * 0.55f, cx + r * 0.7f, cy + r * 0.55f, r * 0.15f, r * 0.15f, strokePaint)
                    canvas.drawRect(cx + r * 0.75f, cy - r * 0.25f, cx + r, cy + r * 0.25f, fillPaint)
                    canvas.drawRect(cx - r * 0.75f, cy - r * 0.3f, cx + r * 0.1f, cy + r * 0.3f, fillPaint)
                }
                "HEADSET" -> {
                    strokePaint.strokeWidth = r * 0.18f
                    canvas.drawArc(cx - r * 0.8f, cy - r * 0.9f, cx + r * 0.8f, cy + r * 0.7f, 180f, 180f, false, strokePaint)
                    canvas.drawRoundRect(cx - r * 0.95f, cy - r * 0.1f, cx - r * 0.45f, cy + r * 0.7f, r * 0.2f, r * 0.2f, fillPaint)
                    canvas.drawRoundRect(cx + r * 0.45f, cy - r * 0.1f, cx + r * 0.95f, cy + r * 0.7f, r * 0.2f, r * 0.2f, fillPaint)
                }
                "PHONE" -> {
                    sharedPath.reset()
                    sharedPath.moveTo(cx - r * 0.8f, cy - r * 0.6f)
                    sharedPath.cubicTo(cx - r * 0.9f, cy + r * 0.3f, cx - r * 0.3f, cy + r * 0.9f, cx + r * 0.6f, cy + r * 0.8f)
                    sharedPath.lineTo(cx + r * 0.8f, cy + r * 0.4f)
                    sharedPath.lineTo(cx + r * 0.3f, cy + r * 0.1f)
                    sharedPath.lineTo(cx, cy + r * 0.4f)
                    sharedPath.cubicTo(cx - r * 0.3f, cy + r * 0.2f, cx - r * 0.5f, cy - r * 0.1f, cx - r * 0.4f, cy - r * 0.4f)
                    sharedPath.lineTo(cx - r * 0.1f, cy - r * 0.7f)
                    sharedPath.lineTo(cx - r * 0.4f, cy - r * 0.9f)
                    sharedPath.close()
                    canvas.drawPath(sharedPath, fillPaint)
                }
                "PHONE_END" -> {
                    sharedPath.reset()
                    sharedPath.moveTo(cx - r * 0.9f, cy + r * 0.2f)
                    sharedPath.cubicTo(cx - r * 0.5f, cy - r * 0.5f, cx + r * 0.5f, cy - r * 0.5f, cx + r * 0.9f, cy + r * 0.2f)
                    sharedPath.lineTo(cx + r * 0.6f, cy + r * 0.5f)
                    sharedPath.lineTo(cx + r * 0.2f, cy + r * 0.2f)
                    sharedPath.lineTo(cx + r * 0.2f, cy - r * 0.1f)
                    sharedPath.cubicTo(cx, cy - r * 0.2f, cx - r * 0.2f, cy - r * 0.1f, cx - r * 0.2f, cy - r * 0.1f)
                    sharedPath.lineTo(cx - r * 0.2f, cy + r * 0.2f)
                    sharedPath.lineTo(cx - r * 0.6f, cy + r * 0.5f)
                    sharedPath.close()
                    canvas.drawPath(sharedPath, fillPaint)
                }
                "SPEAKER" -> {
                    canvas.drawRect(cx - r * 0.7f, cy - r * 0.3f, cx - r * 0.3f, cy + r * 0.3f, fillPaint)
                    sharedPath.reset()
                    sharedPath.moveTo(cx - r * 0.3f, cy - r * 0.3f)
                    sharedPath.lineTo(cx + r * 0.2f, cy - r * 0.7f)
                    sharedPath.lineTo(cx + r * 0.2f, cy + r * 0.7f)
                    sharedPath.lineTo(cx - r * 0.3f, cy + r * 0.3f)
                    sharedPath.close()
                    canvas.drawPath(sharedPath, fillPaint)
                    strokePaint.strokeWidth = r * 0.15f
                    canvas.drawArc(cx + r * 0.1f, cy - r * 0.5f, cx + r * 0.8f, cy + r * 0.5f, -50f, 100f, false, strokePaint)
                }
                "RESET" -> {
                    linePaint.strokeWidth = r * 0.2f
                    canvas.drawArc(cx - r * 0.7f, cy - r * 0.7f, cx + r * 0.7f, cy + r * 0.7f, -140f, 300f, false, linePaint)
                    canvas.drawLine(cx - r * 0.55f, cy - r * 0.45f, cx - r * 0.85f, cy - r * 0.45f, linePaint)
                    canvas.drawLine(cx - r * 0.55f, cy - r * 0.45f, cx - r * 0.55f, cy - r * 0.82f, linePaint)
                }
                "FLAG" -> {
                    linePaint.strokeWidth = r * 0.18f
                    canvas.drawLine(cx - r * 0.58f, cy - r * 0.75f, cx - r * 0.58f, cy + r * 0.75f, linePaint)
                    canvas.drawRoundRect(cx - r * 0.58f, cy - r * 0.75f, cx + r * 0.65f, cy + r * 0.03f, r * 0.12f, r * 0.12f, fillPaint)
                }
                "STOP" -> canvas.drawRoundRect(cx - r * 0.64f, cy - r * 0.64f, cx + r * 0.64f, cy + r * 0.64f, r * 0.12f, r * 0.12f, fillPaint)
                "CHECK" -> {
                    linePaint.strokeWidth = r * 0.2f
                    canvas.drawLine(cx - r * 0.7f, cy, cx - r * 0.2f, cy + r * 0.5f, linePaint)
                    canvas.drawLine(cx - r * 0.2f, cy + r * 0.5f, cx + r * 0.75f, cy - r * 0.55f, linePaint)
                }
                "INFO" -> {
                    strokePaint.strokeWidth = r * 0.15f
                    canvas.drawCircle(cx, cy, r * 0.85f, strokePaint)
                    canvas.drawCircle(cx, cy - r * 0.34f, r * 0.09f, fillPaint)
                    canvas.drawRoundRect(cx - r * 0.08f, cy - r * 0.1f, cx + r * 0.08f, cy + r * 0.42f, r * 0.08f, r * 0.08f, fillPaint)
                }
                "CLOSE" -> {
                    linePaint.strokeWidth = r * 0.22f
                    canvas.drawLine(cx - r * 0.6f, cy - r * 0.6f, cx + r * 0.6f, cy + r * 0.6f, linePaint)
                    canvas.drawLine(cx + r * 0.6f, cy - r * 0.6f, cx - r * 0.6f, cy + r * 0.6f, linePaint)
                }
                "LOCK_OPEN" -> {
                    strokePaint.strokeWidth = r * 0.16f
                    canvas.drawRoundRect(cx - r * 0.6f, cy - r * 0.1f, cx + r * 0.6f, cy + r * 0.8f, r * 0.15f, r * 0.15f, strokePaint)
                    canvas.drawArc(cx - r * 0.4f, cy - r * 0.9f, cx + r * 0.4f, cy + r * 0.1f, 180f, 200f, false, strokePaint)
                }
                "MESSAGE" -> {
                    canvas.drawRoundRect(cx - r * 0.8f, cy - r * 0.6f, cx + r * 0.8f, cy + r * 0.4f, r * 0.2f, r * 0.2f, fillPaint)
                    sharedPath.reset()
                    sharedPath.moveTo(cx - r * 0.3f, cy + r * 0.4f)
                    sharedPath.lineTo(cx - r * 0.1f, cy + r * 0.8f)
                    sharedPath.lineTo(cx + r * 0.2f, cy + r * 0.4f)
                    sharedPath.close()
                    canvas.drawPath(sharedPath, fillPaint)
                }
                "NAVIGATION" -> {
                    sharedPath.reset()
                    sharedPath.moveTo(cx, cy - r * 0.9f)
                    sharedPath.lineTo(cx + r * 0.7f, cy + r * 0.8f)
                    sharedPath.lineTo(cx, cy + r * 0.4f)
                    sharedPath.lineTo(cx - r * 0.7f, cy + r * 0.8f)
                    sharedPath.close()
                    canvas.drawPath(sharedPath, fillPaint)
                }
                "MUSIC" -> {
                    strokePaint.strokeWidth = r * 0.16f
                    canvas.drawLine(cx + r * 0.4f, cy - r * 0.8f, cx + r * 0.4f, cy + r * 0.4f, strokePaint)
                    canvas.drawLine(cx - r * 0.4f, cy - r * 0.6f, cx - r * 0.4f, cy + r * 0.6f, strokePaint)
                    canvas.drawLine(cx - r * 0.4f, cy - r * 0.6f, cx + r * 0.4f, cy - r * 0.8f, strokePaint)
                    canvas.drawCircle(cx - r * 0.55f, cy + r * 0.6f, r * 0.25f, fillPaint)
                    canvas.drawCircle(cx + r * 0.25f, cy + r * 0.4f, r * 0.25f, fillPaint)
                }
                else -> canvas.drawCircle(cx, cy, r * 0.6f, fillPaint)
            }
        }

        /** 绘制四条动态彩色音频波形。 */
        private fun drawWaveform(canvas: Canvas, cx: Float, cy: Float, r: Float, colors: IntArray, active: Boolean) {
            linePaint.strokeWidth = r * 0.28f
            val tSec = if (active) (SystemClock.uptimeMillis() % 100000L) / 1000.0 else 0.0
            val spacing = r * 0.54f
            for (i in 0..3) {
                val x = cx + (i - 1.5f) * spacing
                val barColor = colors[i % colors.size]
                val amp = if (active) SeedlingWaveform.amplitude(i, tSec) else 0.35f
                if (amp < 0.5f) {
                    fillPaint.shader = null
                    fillPaint.color = barColor
                    canvas.drawCircle(x, cy, r * 0.14f, fillPaint)
                } else {
                    linePaint.color = barColor
                    val half = amp * r / 2f
                    canvas.drawLine(x, cy - half, x, cy + half, linePaint)
                }
            }
        }

        private var downX = 0f
        private var downY = 0f
        private var downDragX = 0f
        private var downDragY = 0f
        private var downAtMs = 0L
        private val velocityTracker = VelocityTracker.obtain()
        private var longPressFired = false
        private var ignoreUntilDown = false
        private var downMainId: String? = null
        private var downAction: CardButtonHit? = null
        private var hadMultipleOnDown = false
        private var movedBeyondSlop = false
        private var downDuringSwitch = false
        private var longPressTarget: SeedlingActivity? = null
        private val releaseCardPress = Runnable { setPressedCard(null) }
        private val collapseAfterPress = Runnable {
            if (isAttachedToWindow && morphU > 0.5f) toggleMorph()
        }
        private val longPressRunnable = Runnable {
            if (!isAttachedToWindow || ignoreUntilDown || movedBeyondSlop || activity?.id != downMainId) return@Runnable
            longPressFired = true
            setPressedCard(null)
            if (systemOwnsIsland || !SeedlingSceneGate.allowAttach() || BlurDrawHook.isKeyguardLockedForIsland()) return@Runnable
            if (morphSpring.target > 0.5f || cardSwitchFrom != null || downDuringSwitch) return@Runnable
            val target = stackCandidates.firstOrNull { it.id == longPressTarget?.id && it.expandable } ?: return@Runnable
            if (target.id != activity?.id) promoteSatellite(target.id)
            if (target.id != activity?.id) return@Runnable
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            autoCollapseHoldTemp = !ignoreUntilDown
            toggleMorph()
            logThrottled("island-longpress", "seedling-island: long-press expand")
        }

        // 长按展开后，从松手开始计算自动收起倒计时
        private fun releaseLongPressHold() {
            if (!autoCollapseHoldTemp) return
            autoCollapseHoldTemp = false
            if (morphSpring.target > 0.5f && morphDirection == 0 && activity != null) armAutoCollapse()
        }

        private fun canDismiss(): Boolean {
            val current = activity ?: return false
            return !systemOwnsIsland && isIslandVisible() && !BlurDrawHook.isKeyguardLockedForIsland() &&
                !(current.kind == SeedlingKind.TIMER && current.priority == 85)
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            if (systemOwnsIsland || BlurDrawHook.isKeyguardLockedForIsland() || (!recallOnlyMode && !isIslandVisible())) {
                info.isVisibleToUser = false
                return
            }
            val origin = IntArray(2)
            getLocationOnScreen(origin)
            val bounds = if (recallOnlyMode) RectF(recallRect).apply {
                offset(origin[0].toFloat(), origin[1].toFloat())
            } else lastBodyScreenRect(origin[0], origin[1])
            val screenRect = android.graphics.Rect()
            bounds.roundOut(screenRect)
            info.setBoundsInScreen(screenRect)
            if (recallArmed) {
                if (recallOnlyMode) info.contentDescription = "召回已隐藏的流体云"
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, "召回已隐藏的流体云"))
            }
            if (canDismiss()) {
                info.contentDescription = "流体云"
                info.isDismissable = true
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_DISMISS)
            }
        }

        override fun performAccessibilityAction(action: Int, arguments: android.os.Bundle?): Boolean {
            if (action == AccessibilityNodeInfo.ACTION_DISMISS && canDismiss()) {
                dismissIsland()
                return true
            }
            if (action == AccessibilityNodeInfo.ACTION_CLICK && recallArmed && !systemOwnsIsland &&
                !BlurDrawHook.isKeyguardLockedForIsland()) {
                recallHidden()
                return true
            }
            return super.performAccessibilityAction(action, arguments)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val d = resources.displayMetrics.density
            val slop = ViewConfiguration.get(context).scaledTouchSlop
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                ignoreUntilDown = false
                velocityTracker.clear()
            } else if (ignoreUntilDown) return true
            velocityTracker.addMovement(event)

            if (recallOnlyMode) {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        val dx = event.x - downX
                        val dy = event.y - downY
                        if (abs(dx) <= slop && abs(dy) <= slop && recallArmed && recallRect.contains(event.x, event.y)) {
                            logThrottled("island-recall", "seedling-island: recall standby tapped")
                            recallHidden()
                        }
                        return true
                    }
                }
                return true
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (activity == null) return false
                    mainHandler.removeCallbacks(longPressRunnable)
                    mainHandler.removeCallbacks(releaseCardPress)
                    mainHandler.removeCallbacks(collapseAfterPress)
                    setPressedCard(null)
                    downX = event.x
                    downY = event.y
                    downAtMs = SystemClock.uptimeMillis()
                    downMainId = activity?.id
                    hadMultipleOnDown = stackCandidates.size > 1
                    movedBeyondSlop = false
                    downDuringSwitch = cardSwitchFrom != null
                    seekDragActive = false
                    longPressFired = false
                    pauseAutoCollapse()
                    idleHide.touch(downAtMs)
                    rescheduleIdleHide()
                    longPressTarget = null
                    downDragX = dragOffsetX
                    downDragY = dragOffsetY
                    dragSpringX.snap(downDragX)
                    dragSpringY.snap(downDragY)

                    val (downLx, downLy) = toBodyLocal(event.x, event.y)
                    downAction = if (morphU > 0.5f && !downDuringSwitch)
                        actionRects.firstOrNull { it.rect.contains(downLx, downLy) } else null
                    if (morphU > 0.5f && !downDuringSwitch && !seekBarRect.isEmpty && seekBarRect.contains(downLx, downLy)) {
                        seekDragActive = true
                        seekDragFraction = ((downLx - seekBarRect.left) / seekBarRect.width()).coerceIn(0f, 1f)
                        invalidate()
                        return true
                    }
                    val secondary = if (morphU > 0.5f) cardStackHits else satelliteRects
                    val hit = secondary.firstOrNull { it.rect.contains(downLx, downLy) }
                    longPressTarget = if (hit == null) activity else stackCandidates.firstOrNull { it.id == hit.id }
                    setPressedCard(longPressTarget?.id?.takeIf { morphU > 0.5f })
                    if (!downDuringSwitch && downAction == null && longPressTarget != null) {
                        mainHandler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (longPressFired) return true
                    if (seekDragActive) {
                        val (moveLx, _) = toBodyLocal(event.x, event.y)
                        seekDragFraction = ((moveLx - seekBarRect.left) / seekBarRect.width()).coerceIn(0f, 1f)
                        invalidate()
                        return true
                    }
                    val rawDx = event.x - downX
                    val rawDy = event.y - downY
                    if (movedBeyondSlop || SeedlingGesturePolicy.moved(rawDx, rawDy, slop)) {
                        movedBeyondSlop = true
                        mainHandler.removeCallbacks(longPressRunnable)
                        setPressedCard(null)
                        val dampedX = SeedlingGesturePolicy.dragOffset(downDragX, rawDx, d)
                        val dampedY = SeedlingGesturePolicy.dragOffset(downDragY, rawDy, d)
                        dragSpringX.snap(dampedX)
                        dragSpringY.snap(dampedY)
                        dragOffsetX = dampedX
                        dragOffsetY = dampedY
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    releaseLongPressHold()
                    resumeAutoCollapse()
                    if (activity?.id != downMainId) {
                        cancelInteraction()
                        return true
                    }
                    dragSpringX.setTarget(0f)
                    dragSpringY.setTarget(0f)
                    if (abs(dragOffsetX) > 0.5f || abs(dragOffsetY) > 0.5f) {
                        ensureAnimRunning()
                    }

                    val dx = event.x - downX
                    val dy = event.y - downY
                    val tap = !movedBeyondSlop && !SeedlingGesturePolicy.moved(dx, dy, slop)
                    val pressDelay = if (tap && pressedCardId != null) {
                        (95L - (SystemClock.uptimeMillis() - downAtMs)).coerceAtLeast(0L)
                    } else 0L
                    if (pressDelay > 0L) mainHandler.postDelayed(releaseCardPress, pressDelay)
                    else setPressedCard(null)

                    if (seekDragActive) {
                        seekDragActive = false
                        logThrottled("island-seek", "seedling-island: seek drag end fraction=$seekDragFraction")
                        val media = activity
                        if (media != null && SeedlingDemoCards.owns(media.id)) {
                            onActivity(SeedlingDemoCards.seek(media, seekDragFraction, SystemClock.elapsedRealtime()), null)
                        } else {
                            SeedlingMediaSource.dispatchSeek(seekDragFraction)
                        }
                        invalidate()
                        return true
                    }
                    if (longPressFired) return true

                    velocityTracker.computeCurrentVelocity(1000)
                    val vx = velocityTracker.xVelocity
                    val vy = velocityTracker.yVelocity
                    val gesture = SeedlingGesturePolicy.classify(
                        dx, dy, vx, vy, slop, d,
                        expanded = morphSpring.target > 0.5f,
                        hasSatellites = hadMultipleOnDown || stackCandidates.size > 1,
                        cardSwipeFloating = SeedlingDisplayRules().cardSwipeFloating,
                        launchableSource = SeedlingOpenSourcePolicy.launchablePackage(activity?.source),
                    )
                    when (gesture) {
                        SeedlingGesturePolicy.Gesture.REBOUND -> {
                            if (!movedBeyondSlop) {
                                dragSpringX.snap(SeedlingGesturePolicy.dragOffset(downDragX, dx, d))
                                dragSpringX.setTarget(0f)
                                ensureAnimRunning()
                            }
                            logThrottled("island-fling", "seedling-island: single card rebound")
                            return true
                        }
                        SeedlingGesturePolicy.Gesture.ROTATE_SATELLITE_LEFT,
                        SeedlingGesturePolicy.Gesture.ROTATE_SATELLITE_RIGHT,
                        -> {
                            val direction = if (gesture == SeedlingGesturePolicy.Gesture.ROTATE_SATELLITE_RIGHT) -1 else 1
                            cycleCompact(direction)
                            return true
                        }
                        SeedlingGesturePolicy.Gesture.PROMOTE_LEFT,
                        SeedlingGesturePolicy.Gesture.PROMOTE_RIGHT,
                        -> {
                            val direction = if (gesture == SeedlingGesturePolicy.Gesture.PROMOTE_LEFT) -1 else 1
                            cycleCompact(direction)
                            return true
                        }
                        SeedlingGesturePolicy.Gesture.CARD_CYCLE_LEFT,
                        SeedlingGesturePolicy.Gesture.CARD_CYCLE_RIGHT,
                        -> {
                            val dir = if (gesture == SeedlingGesturePolicy.Gesture.CARD_CYCLE_LEFT) 1 else -1
                            val newId = SeedlingCardModePolicy.cycleExpanded(
                                SeedlingTakeoverHook.takeoverCardMode(), stackCandidates, activity?.id, dir,
                            )
                            if (newId != null && newId != activity?.id) {
                                val prevAct = activity
                                scheduler.expandedId = newId
                                val nl = relayout()
                                activity = nl.main
                                if (prevAct != null && activity?.id != prevAct.id) {
                                    islandView?.beginCardSwitch(prevAct, dir)
                                }
                                animateToCurrentTarget()
                                scheduleTickIfNeeded()
                                requestLayout()
                                logThrottled("island-card-cycle", "seedling-island: card cycle to $newId")
                            }
                            return true
                        }
                        SeedlingGesturePolicy.Gesture.CARD_COLLAPSE -> {
                            logThrottled("island-swipe", "seedling-island: swipe up collapse")
                            collapseToCapsule()
                            return true
                        }
                        SeedlingGesturePolicy.Gesture.CARD_FLOATING_OPEN -> {
                            logThrottled("island-swipe-down", "seedling-island: swipe down floating open")
                            if (openSourceForActivity(activity)) collapseToCapsule()
                            return true
                        }
                        SeedlingGesturePolicy.Gesture.NONE -> {}
                    }

                    if (!tap || downDuringSwitch || cardSwitchFrom != null) return true
                    val (upLx, upLy) = toBodyLocal(event.x, event.y)
                    val hit = actionRects.firstOrNull { it.rect.contains(upLx, upLy) }
                    if (hit?.activityId != downAction?.activityId || hit?.action != downAction?.action) return true
                    if (tap && hit != null && morphU > 0.5f) {
                        if (!hit.action.enabled) return true
                        val target = scheduler.get(hit.activityId) ?: return true
                        if (hit.action !in target.expanded.actions) return true
                        logThrottled("island-action-${hit.activityId}-${hit.action.id}", "seedling-island: action=${hit.action.id} activity=${hit.activityId}")
                        when {
                            hit.action.id == "open_source" -> openSourceForActivity(target)
                            SeedlingDemoCards.owns(target.id) -> applyDemoAction(target.id, hit.action.id)
                            SeedlingNotifSource.ownsActivity(target.id) -> SeedlingNotifSource.dispatchAction(target.id, hit.action.id)
                            target.id.startsWith("media:") && target.id == activity?.id -> SeedlingMediaSource.dispatchAction(hit.action.id)
                        }
                        return true
                    }
                    val stackHit = cardStackHits.firstOrNull { it.rect.contains(upLx, upLy) }
                    val satHit = satelliteRects.firstOrNull { it.rect.contains(upLx, upLy) }
                    val upTarget = if (morphU > 0.5f) stackHit else satHit
                    if ((upTarget?.id ?: activity?.id) != longPressTarget?.id) return true
                    if (upTarget != null && stackCandidates.none { it.id == upTarget.id }) return true
                    if (stackHit == null && morphU > 0.5f && cardStackHits.isNotEmpty()) {
                        logThrottled(
                            "island-stack-miss",
                            "seedling-island: stack tap miss local=(${upLx.toInt()},${upLy.toInt()}) " +
                                "rects=${cardStackHits.joinToString("|") { "${it.id}:[${it.rect.left.toInt()},${it.rect.top.toInt()},${it.rect.right.toInt()},${it.rect.bottom.toInt()}]" }} " +
                                "actions=${actionRects.joinToString("|") { "${it.action.id}:[${it.rect.left.toInt()},${it.rect.top.toInt()},${it.rect.right.toInt()},${it.rect.bottom.toInt()}]" }}",
                            500L,
                        )
                    }
                    if (stackHit != null && morphU > 0.5f) {
                        logThrottled("island-stack-tap", "seedling-island: stack card tapped id=${stackHit.id}")
                        val prevAct = activity
                        scheduler.expandedId = stackHit.id
                        val nl = relayout()
                        activity = nl.main
                        if (prevAct != null && activity?.id != prevAct.id) {
                            islandView?.beginCardSwitch(prevAct, 1)
                        }
                        animateToCurrentTarget()
                        scheduleTickIfNeeded()
                        requestLayout()
                        return true
                    }
                    if (tap && satHit != null && morphU < 0.3f) {
                        logThrottled("island-satellite", "seedling-island: satellite promoted id=${satHit.id}")
                        promoteSatellite(satHit.id)
                        return true
                    }
                    if (recallArmed && !recallRect.isEmpty && recallRect.contains(event.x, event.y) && tap) {
                        logThrottled("island-recall", "seedling-island: recall zone tapped")
                        recallHidden()
                        return true
                    }
                    if (tap) {
                        logThrottled("island-touch", "seedling-island: island tapped at (${event.x.toInt()},${event.y.toInt()})")
                        performClick()
                        val current = activity
                        if (current != null && morphSpring.target < 0.5f &&
                            SeedlingOpenSourcePolicy.tapAction(current.kind, current.expandable,
                                BlurDrawHook.isKeyguardLockedForIsland()) == SeedlingOpenSourcePolicy.TapAction.OPEN_SOURCE
                        ) {
                            val opened = SeedlingOpenSourcePolicy.launchablePackage(current.source) &&
                                openSourceForActivity(current)
                            if (opened) return true
                            if (!SeedlingOpenSourcePolicy.fallbackExpandOnOpenFail(current.expandable)) {
                                val next = SeedlingCardModePolicy.groupTarget(current, stackCandidates) ?: return true
                                promoteSatellite(next.id)
                                if (activity?.id != next.id) return true
                                logThrottled("island-group", "seedling-island: expand group from=${current.kind} to=${next.kind}")
                            }
                        }
                        if (pressDelay > 0L) {
                            mainHandler.postDelayed(collapseAfterPress, pressDelay)
                        } else toggleMorph()
                    }
                    return true
                }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                    val wasSeeking = seekDragActive
                    cancelInteraction()
                    resumeAutoCollapse()
                    if (abs(dragOffsetX) > 0.5f || abs(dragOffsetY) > 0.5f) {
                        ensureAnimRunning()
                    }
                    if (wasSeeking) invalidate()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        override fun onDetachedFromWindow() {
            autoCollapseHoldTemp = false
            SfGlassChannel.beginHostFrame(this)
            mainHandler.removeCallbacks(longPressRunnable)
            mainHandler.removeCallbacks(releaseCardPress)
            mainHandler.removeCallbacks(collapseAfterPress)
            longPressTarget = null
            pressedCardId = null
            cardPress.clear()
            super.onDetachedFromWindow()
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }
}
