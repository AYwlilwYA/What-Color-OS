package com.coloros16.liquidglass.hook

import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.graphics.Paint
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.RightBackHold
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field

internal object RightBackSidebarHook {
    private const val TAG = "LgRightBack"
    private const val NAV = "com.oplus.systemui.navigationbar"
    private const val SIDE = "$NAV.gesture.sidegesture"
    // 排除输入法、锁屏、验证界面、通知和控制面板。
    private const val BLOCKED = 262144L + 64L + 512L + 8L + 4L + 2048L
    private val main = Handler(Looper.getMainLooper())
    private val handles = mutableListOf<() -> Unit>()
    private val lock = Any()
    private var api: XposedInterface? = null
    private var loader: ClassLoader? = null
    @Volatile private var active = false
    @Volatile private var holdMs = RightBackHold.HOLD_MS.toInt()
    private var session: Session? = null
    @Volatile private var waiting: PendingArrow? = null
    private var downTime = -1L
    private var downOwner: Any? = null
    private val loggedAt = HashMap<String, Long>()

    private fun note(reason: String): Unit = synchronized(loggedAt) {
        val now = SystemClock.uptimeMillis()
        if (now - (loggedAt[reason] ?: -3000L) >= 3000L) {
            loggedAt[reason] = now
            Lg.i(TAG, "gesture $reason")
        }
    }

    fun install(api: XposedInterface, classLoader: ClassLoader) {
        onMain {
            this.api = api
            loader = classLoader
            refreshSettings()
        }
    }

    fun refreshSettings() = onMain {
        val bridge = api ?: return@onMain
        val classes = loader ?: return@onMain
        val prefs = enabledPrefs(bridge)
        if (prefs == null) {
            unmount()
            return@onMain
        }
        val next = RightBackHold.normalize(Prefs.readIntCompat(
            prefs, Prefs.KEY_RIGHT_BACK_SIDEBAR_HOLD_MS, RightBackHold.HOLD_MS.toInt(),
        ))
        if (!active || holdMs != next) {
            holdMs = next
            Lg.i(TAG, "holdMs=$next")
        }
        if (!active) {
            try {
                mount(bridge, classes)
                active = true
                Lg.i(TAG, "mounted")
            } catch (failure: Throwable) {
                unmount()
                Lg.w(TAG, "unavailable ${failure.javaClass.simpleName}")
            }
        }
    }

    fun shutdownForHotReload() = onMain {
        unmount()
        api = null
        loader = null
    }

    private fun enabledPrefs(bridge: XposedInterface) = runCatching {
        Prefs.read(bridge).takeIf {
            it.getBoolean(Prefs.KEY_MASTER, false) && it.getBoolean(Prefs.KEY_RIGHT_BACK_SIDEBAR, false)
        }
    }.getOrNull()

    private fun enabled(bridge: XposedInterface) = enabledPrefs(bridge) != null

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == main.looper) block() else main.post { block() }
    }

    private fun unmount() {
        active = false
        clear()
        handles.forEach { runCatching { it() } }
        handles.clear()
        RightBackSidebarSurface.dismiss()
    }

    private fun clear() = synchronized(lock) {
        session?.let {
            main.removeCallbacks(it.timer)
            it.hold.cancel()
        }
        retract()
        session = null
        waiting = null
        downOwner = null
        downTime = -1L
    }

    private class Host(private val loader: ClassLoader) {
        private fun type(name: String) = Class.forName(name, false, loader)
        private fun Class<*>.field(name: String): Field = getDeclaredField(name).apply { isAccessible = true }
        private val detector = type("$SIDE.SideGestureDetector")
        val motion = detector.getDeclaredMethod("onMotionEventImpl", MotionEvent::class.java).apply { isAccessible = true }
        private val context = detector.field("mContext")
        private val display = detector.field("mDisplayId")
        private val left = detector.field("mIsOnLeftEdge")
        private val allowed = detector.field("mAllowGesture")
        private val crossed = detector.field("mThresholdCrossed")
        private val back = detector.field("mIsBackGestureAllowed")
        private val flags = detector.field("mSysUiFlags")
        private val manager = detector.field("mSideGestureViewManager")
        private val gestureMode = type("$NAV.utils.NavBarUtils").getDeclaredMethod("isGestureSideMode")
        private val version = VersionPool.query(VersionPool.PKG_SYSTEMUI, VersionPool.readVersion(VersionPool.PKG_SYSTEMUI))
        private val preferred = if (version.match != MatchKind.VerUnknown && version.major == 15)
            "$SIDE.SideGestureViewManager" else "$SIDE.view.SideGestureViewManager"
        private val views = runCatching { type(preferred) }.getOrElse {
            type(if (preferred.endsWith(".view.SideGestureViewManager")) "$SIDE.SideGestureViewManager" else "$SIDE.view.SideGestureViewManager")
        }
        private val legacy = views.name == "$SIDE.SideGestureViewManager"
        private val leftView = views.field(if (legacy) "mNavLeftView" else "navLeftView")
        private val rightView = views.field(if (legacy) "mNavRightView" else "navRightView")
        private val state = rightView.type.field(if (legacy) "mGestureState" else "gestureState")
        val icon = rightView.type.field(if (legacy) "mBackIcon" else "backIcon")
        private val down = rightView.type.field(if (legacy) "mHasDownEvent" else "hasDownEvent")
        private val exiting = rightView.type.field(if (legacy) "mExitAnimProcessing" else "exitAnimProcessing")
        private val switching = if (legacy) detector.field("mSwitchAppState") else null
        private val cancelSwitch = if (legacy) detector.getDeclaredMethod("cancelSwitchApp") else null
        private val hover = if (legacy) null else detector.field("mHoverDetector")
        private val hovered = hover?.type?.field("isGestureHover")
        private val cancelDistance = hover?.type?.getDeclaredMethod("cancelToggleSideBarDistanceDelay")
        private val cancelHover = hover?.type?.getDeclaredMethod("cancelHoverCheckDelay")

        init {
            VersionPool.notePatch(VersionPool.PKG_SYSTEMUI, "backGestureViews", views.name)
            Lg.i(TAG, "views=${views.simpleName} legacy=$legacy major=${version.major} match=${version.match}")
        }

        fun primary(owner: Any) = display.getInt(owner) == 0
        fun context(owner: Any) = context.get(owner) as Context
        fun fromLeft(owner: Any) = left.getBoolean(owner)
        fun threshold(owner: Any) = crossed.getBoolean(owner)

        fun blocked(owner: Any): String? {
            val ui = flags.getLong(owner)
            return when {
                !allowed.getBoolean(owner) -> "not-accepted"
                !back.getBoolean(owner) -> "back-disabled"
                (ui and 262144L) != 0L -> "ime"
                (ui and BLOCKED) != 0L -> "keyguard-or-panel"
                switching?.getBoolean(owner) == true -> "app-switch"
                hover != null && hovered?.getBoolean(hover.get(owner)) == true -> "already-hovered"
                else -> null
            }
        }

        fun unavailable(ctx: Context): String? = when {
            ctx.resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT -> "rotation"
            gestureMode.invoke(null) != true -> "navigation-mode"
            ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false -> "locked"
            ctx.getSystemService(PowerManager::class.java)?.isInteractive != true -> "screen-off"
            else -> null
        }

        val draw = rightView.type.getDeclaredMethod("onDraw", Canvas::class.java)

        fun arrowView(owner: Any, fromLeft: Boolean): View? {
            val mgr = manager.get(owner) ?: return null
            val slot = if (fromLeft) leftView else rightView
            return slot.get(mgr) as? View
        }

        fun pulled(owner: Any, left: Boolean): Boolean =
            arrowView(owner, left)?.let { state.getInt(it) == 2 } == true

        fun arrowBlock(owner: Any, fromLeft: Boolean): String? {
            val view = arrowView(owner, fromLeft) ?: return "no-view"
            return when {
                !view.isAttachedToWindow || !view.isShown || view.windowVisibility != View.VISIBLE || view.alpha <= 0f -> "hidden"
                !down.getBoolean(view) || exiting.getBoolean(view) -> "exiting"
                state.getInt(view) !in 1..2 -> "arrow-state"
                (icon.get(view) as? Bitmap)?.isRecycled != false -> "icon-unavailable"
                else -> null
            }
        }

        // 只撤掉本次已确认返回箭头上的待执行悬停任务。
        fun releasePendingHover(owner: Any) {
            if (cancelSwitch != null) {
                cancelSwitch.invoke(owner)
            } else {
                val detector = hover?.get(owner) ?: return
                cancelDistance?.invoke(detector)
                cancelHover?.invoke(detector)
            }
        }
    }

    private class PendingArrow(
        val owner: Any, val time: Long, val x: Float, val y: Float,
        val left: Boolean, val thread: Handler,
    ) {
        var queued = false
    }

    private class Session(val host: Host, val owner: Any, val downTime: Long, val hold: RightBackHold) {
        var timer = Runnable {}
    }

    private class Indicator(val session: Session, val cycle: Long, val view: View, val image: Bitmap) {
        var submitted = false
        var firstDraw = -1L
        var step = -1
        var current = image

        fun frame(): Bitmap {
            val now = SystemClock.uptimeMillis()
            if (firstDraw < 0) firstDraw = now
            val next = RightBackHold.gridStep(now - firstDraw)
            if (next == RightBackHold.GRID_STEPS) {
                current = image
                return image
            }
            if (next != step) {
                step = next
                current = grid(image, RightBackHold.gridScale(next))
            }
            view.postInvalidateOnAnimation()
            return current
        }
    }
    @Volatile private var indicator: Indicator? = null

    // 四格沿用返回箭头的画布、矩阵和系统着色。
    private fun grid(original: Bitmap, scale: Float = 1f): Bitmap {
        val result = Bitmap.createBitmap(original.width, original.height, Bitmap.Config.ARGB_8888)
        result.density = original.density
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
        val side = minOf(original.width, original.height) * scale
        for (row in 0..1) for (col in 0..1) {
            val x = original.width * .5f + (col - .5f) * side * .46f
            val y = original.height * .5f + (row - .5f) * side * .46f
            val d = side * .179f
            canvas.drawRoundRect(x - d, y - d, x + d, y + d, d * .48f, d * .48f, paint)
        }
        return result
    }

    private fun retract() {
        val old = indicator ?: return
        indicator = null
        old.view.postInvalidateOnAnimation()
        onMain { RightBackSidebarSurface.hidePreview(old) }
        note("grid-retracted")
    }

    private fun mount(bridge: XposedInterface, loader: ClassLoader) {
        val host = Host(loader)
        val bar = Class.forName("com.android.systemui.statusbar.StatusBarStateControllerImpl", false, loader)
        val getState = bar.getDeclaredMethod("getState")
        val setState = bar.getDeclaredMethod("setState", Integer.TYPE, java.lang.Boolean.TYPE)
        val status = bridge.hook(setState).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val result = chain.proceed()
                if (active && runCatching { getState.invoke(chain.thisObject) != 0 }.getOrDefault(true)) {
                    clear()
                    onMain { RightBackSidebarSurface.dismiss() }
                }
                result
            }
        handles.add { status.unhook() }
        val draw = bridge.hook(host.draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val view = chain.thisObject as? View
                val mark = indicator
                val original = if (active && mark != null && view === mark.view) runCatching {
                    if (!host.pulled(mark.session.owner, mark.session.hold.left)) return@runCatching null
                    val saved = host.icon.get(view) as? Bitmap ?: return@runCatching null
                    if (saved.isRecycled || saved.width != mark.image.width || saved.height != mark.image.height)
                        return@runCatching null
                    host.icon.set(view, mark.frame())
                    saved
                }.getOrNull() else null
                val result = try {
                    chain.proceed()
                } finally {
                    if (original != null && mark != null && host.icon.get(view) === mark.current)
                        host.icon.set(view, original)
                }
                if (original != null && mark != null && !mark.submitted) {
                    mark.submitted = true
                    mark.view.postOnAnimation {
                        synchronized(lock) {
                            if (indicator === mark && session === mark.session &&
                                mark.session.hold.displayed(SystemClock.uptimeMillis(), mark.cycle)) note("grid-displayed")
                        }
                    }
                }
                val pending = waiting
                if (active && pending != null) {
                    runCatching { afterArrowDraw(host, pending, chain.thisObject) }
                        .onFailure { note("draw-${it.javaClass.simpleName}") }
                }
                result
            }
        handles.add { draw.unhook() }
        val input = bridge.hook(host.motion).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val owner = chain.thisObject ?: return@intercept chain.proceed()
                val event = chain.getArg(0) as? MotionEvent ?: return@intercept chain.proceed()
                if (!active || !host.primary(owner)) return@intercept chain.proceed()
                val action = event.actionMasked
                val commit = synchronized(lock) {
                    val s = session
                    val mark = indicator
                    val confirmed = action == MotionEvent.ACTION_UP && event.pointerCount == 1 &&
                        s != null && s.owner === owner && s.downTime == event.downTime &&
                        mark != null && mark.session === s && runCatching {
                            host.threshold(owner) && host.fromLeft(owner) == s.hold.left &&
                                host.blocked(owner) == null && host.arrowBlock(owner, s.hold.left) == null &&
                                s.hold.release(event.x, host.pulled(owner, s.hold.left))
                        }.getOrDefault(false)
                    if (confirmed) indicator = null
                    if (action != MotionEvent.ACTION_MOVE || event.pointerCount != 1) clear()
                    if (confirmed) mark else null
                }
                if (commit != null) {
                    val releaseY = event.rawY
                    val cancel = MotionEvent.obtain(event)
                    try {
                        cancel.action = MotionEvent.ACTION_CANCEL
                        val args = chain.getArgs().toTypedArray()
                        args[0] = cancel
                        val result = chain.proceed(args)
                        commit.view.postInvalidateOnAnimation()
                        onMain {
                            if (active && api?.let(::enabled) == true && RightBackSidebarSurface.expand(commit, releaseY)) {
                                note("grid-released-open")
                            } else {
                                RightBackSidebarSurface.hidePreview(commit)
                                note("release-rejected")
                            }
                        }
                        return@intercept result
                    } finally {
                        cancel.recycle()
                    }
                }
                val result = try {
                    chain.proceed()
                } catch (failure: Throwable) {
                    clear()
                    throw failure
                }
                if (event.actionMasked != action || !event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)) {
                    clear()
                } else if (active && event.pointerCount == 1) {
                    try {
                        if (action == MotionEvent.ACTION_DOWN) begin(host, owner, event)
                        if (action == MotionEvent.ACTION_MOVE) move(host, owner, event.downTime, event.x, event.y)
                    } catch (failure: Throwable) {
                        clear()
                        note("failed-${failure.javaClass.simpleName}")
                    }
                }
                result
            }
        handles.add { input.unhook() }
    }

    // 按下只记录起点，等系统识别边缘和返回状态后才做门禁判断。
    private fun begin(host: Host, owner: Any, event: MotionEvent) = synchronized(lock) {
        if (!active || !host.primary(owner) || event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER) return@synchronized
        downOwner = owner
        downTime = event.downTime
    }

    // 只在同一手势的同侧箭头确实画出后补一次判定。
    private fun afterArrowDraw(host: Host, pending: PendingArrow, view: Any?) {
        synchronized(lock) {
            if (waiting !== pending || pending.queued || view == null ||
                host.arrowView(pending.owner, pending.left) !== view ||
                host.arrowBlock(pending.owner, pending.left) != null || !host.pulled(pending.owner, pending.left)) return
            pending.queued = true
        }
        pending.thread.post {
            synchronized(lock) {
                if (!active || waiting !== pending) return@synchronized
                waiting = null
                try {
                    if (host.fromLeft(pending.owner) == pending.left) {
                        move(host, pending.owner, pending.time, pending.x, pending.y, fromDraw = true)
                    }
                } catch (failure: Throwable) {
                    clear()
                    note("draw-check-${failure.javaClass.simpleName}")
                }
            }
        }
    }

    private fun move(
        host: Host, owner: Any, time: Long, x: Float, y: Float, fromDraw: Boolean = false,
    ) = synchronized(lock) {
        if (downOwner !== owner || downTime != time) return@synchronized
        waiting = null
        val previous = session
        if (!host.threshold(owner)) {
            if (previous != null) clear()
            return@synchronized
        }
        val left = host.fromLeft(owner)
        val blocked = host.blocked(owner) ?: host.arrowBlock(owner, left)
        if (blocked != null) {
            note(blocked)
            if (previous != null) {
                clear()
            } else if (!fromDraw && (blocked == "hidden" || blocked == "icon-unavailable" || blocked == "arrow-state")) {
                val looper = Looper.myLooper() ?: return@synchronized
                waiting = PendingArrow(owner, time, x, y, left, Handler(looper))
            }
            return@synchronized
        }
        val ctx = host.context(owner)
        val metrics = ctx.resources.displayMetrics
        if (x < 0f || y < 0f || x >= metrics.widthPixels || y >= metrics.heightPixels) {
            note("outside")
            clear()
            return@synchronized
        }
        val s = previous ?: run {
            host.unavailable(ctx)?.let {
                note(it)
                clear()
                return@synchronized
            }
            val edge = if (left) 0f else metrics.widthPixels.toFloat()
            Session(host, owner, time, RightBackHold(left, edge, metrics.density)).also { session = it }
        }
        if (s.hold.left != left) {
            clear()
            return@synchronized
        }
        val old = s.hold.due
        val pulled = host.pulled(owner, left)
        val due = s.hold.move(SystemClock.uptimeMillis(), x, y, arrow = pulled, holdMs = holdMs)
        if (due == RightBackHold.NONE) {
            if (old != RightBackHold.NONE) {
                main.removeCallbacks(s.timer)
                retract()
            }
            if (!pulled && !fromDraw) {
                val looper = Looper.myLooper() ?: return@synchronized
                waiting = PendingArrow(owner, time, x, y, left, Handler(looper))
            }
            return@synchronized
        }
        if (old != due) {
            val id = s.hold.cycle
            s.timer = Runnable { timeout(s, id) }
            if (!main.postAtTime(s.timer, due)) {
                clear()
                return@synchronized
            }
            note(if (left) "armed-left" else "armed-right")
        }
        host.releasePendingHover(owner)
    }

    private fun timeout(s: Session, id: Long) {
        val y = synchronized(lock) {
            if (session !== s || !s.hold.ready(SystemClock.uptimeMillis(), id)) return
            s.hold.y
        }
        runCatching {
            val ctx = s.host.context(s.owner)
            val left = s.hold.left
            val reason = when {
                !active || api?.let(::enabled) != true -> "disabled"
                !s.host.threshold(s.owner) || s.host.fromLeft(s.owner) != left -> "gesture-ended"
                !s.host.pulled(s.owner, left) -> "retracted"
                else -> s.host.blocked(s.owner) ?: s.host.unavailable(ctx) ?: s.host.arrowBlock(s.owner, left)
            }
            if (reason != null) {
                note("timeout-$reason")
                return
            }
            val view = s.host.arrowView(s.owner, left) ?: return
            val original = s.host.icon.get(view) as? Bitmap ?: return
            val mark = Indicator(s, id, view, grid(original))
            if (!RightBackSidebarSurface.preview(mark, ctx, y, left)) {
                note("preview-rejected")
                return
            }
            synchronized(lock) {
                if (session === s && s.hold.ready(SystemClock.uptimeMillis(), id)) {
                    indicator = mark
                    view.postInvalidateOnAnimation()
                } else RightBackSidebarSurface.hidePreview(mark)
            }
        }.onFailure { note("timeout-${it.javaClass.simpleName}") }
    }
}
