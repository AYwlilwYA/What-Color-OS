package com.coloros16.liquidglass.hook

import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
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
    private var session: Session? = null
    private val cancelling = ThreadLocal<Boolean>()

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
        if (!enabled(bridge)) {
            unmount()
        } else if (!active) {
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

    private fun enabled(bridge: XposedInterface) = runCatching {
        val prefs = Prefs.read(bridge)
        prefs.getBoolean(Prefs.KEY_MASTER, false) && prefs.getBoolean(Prefs.KEY_RIGHT_BACK_SIDEBAR, false)
    }.getOrDefault(false)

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
        session = null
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
        private val legacy = if (version.match == MatchKind.VerUnknown) {
            runCatching { type("$SIDE.SideGestureViewManager") }.isSuccess
        } else version.major == 15
        private val views = type(if (legacy) "$SIDE.SideGestureViewManager" else "$SIDE.view.SideGestureViewManager")
        private val right = views.field(if (legacy) "mNavRightView" else "navRightView")
        private val state = right.type.field(if (legacy) "mGestureState" else "gestureState")
        private val icon = right.type.field(if (legacy) "mBackIcon" else "backIcon")
        private val down = right.type.field(if (legacy) "mHasDownEvent" else "hasDownEvent")
        private val exiting = right.type.field(if (legacy) "mExitAnimProcessing" else "exitAnimProcessing")
        private val switching = if (legacy) detector.field("mSwitchAppState") else null

        fun primary(owner: Any) = display.getInt(owner) == 0
        fun context(owner: Any) = context.get(owner) as Context

        fun eligible(owner: Any): Boolean = !left.getBoolean(owner) && allowed.getBoolean(owner) &&
            back.getBoolean(owner) && (flags.getLong(owner) and BLOCKED) == 0L && switching?.getBoolean(owner) != true

        fun unlocked(ctx: Context): Boolean =
            ctx.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT &&
                gestureMode.invoke(null) == true &&
                ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false &&
                ctx.getSystemService(PowerManager::class.java)?.isInteractive == true

        // 仅采用系统已接管并且右侧视图确实绘制返回图标的状态。
        fun arrow(owner: Any): Boolean {
            if (!crossed.getBoolean(owner)) return false
            val view = right.get(manager.get(owner) ?: return false) as? View ?: return false
            return view.isAttachedToWindow && view.isShown && view.windowVisibility == View.VISIBLE &&
                view.alpha > 0f && down.getBoolean(view) && !exiting.getBoolean(view) &&
                state.getInt(view) in 1..2 && (icon.get(view) as? Bitmap)?.isRecycled == false
        }
    }

    private class Session(
        val host: Host, val owner: Any, val downTime: Long, val thread: Handler,
        val hold: RightBackHold, val startX: Float,
    ) {
        var cancelSent = false
        var timer = Runnable {}
        var x = startX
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
        val input = bridge.hook(host.motion).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val owner = chain.thisObject ?: return@intercept chain.proceed()
                val event = chain.getArg(0) as? MotionEvent ?: return@intercept chain.proceed()
                if (!active || cancelling.get() == true || !host.primary(owner)) return@intercept chain.proceed()
                val action = event.actionMasked
                val current = synchronized(lock) {
                    val held = session?.takeIf { it.owner === owner && it.downTime == event.downTime && it.hold.consumed }
                    if (held == null && (action != MotionEvent.ACTION_MOVE || event.pointerCount != 1)) clear()
                    held
                }
                if (action != MotionEvent.ACTION_DOWN && current != null) {
                    if (!current.cancelSent) {
                        val cancel = MotionEvent.obtain(event)
                        try {
                            cancel.action = MotionEvent.ACTION_CANCEL
                            val args = chain.getArgs().toTypedArray()
                            args[0] = cancel
                            chain.proceed(args)
                            current.cancelSent = true
                        } finally {
                            cancel.recycle()
                        }
                    }
                    if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) clear()
                    if (action == MotionEvent.ACTION_CANCEL) onMain { RightBackSidebarSurface.dismiss() }
                    return@intercept null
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
                        if (action == MotionEvent.ACTION_MOVE) move(owner, event)
                    } catch (failure: Throwable) {
                        clear()
                        Lg.w(TAG, "gesture skipped ${failure.javaClass.simpleName}")
                    }
                }
                result
            }
        handles.add { input.unhook() }
    }

    private fun begin(host: Host, owner: Any, event: MotionEvent) {
        val looper = Looper.myLooper() ?: return
        if (!host.eligible(owner) || event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER) return
        val ctx = host.context(owner)
        if (!host.unlocked(ctx)) return
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
        synchronized(lock) {
            if (active) session = Session(host, owner, event.downTime, Handler(looper), RightBackHold(slop), event.x)
        }
    }

    private fun move(owner: Any, event: MotionEvent) = synchronized(lock) {
        val s = session ?: return@synchronized
        if (s.owner !== owner || s.downTime != event.downTime || !s.host.eligible(owner)) {
            clear()
            return@synchronized
        }
        val metrics = s.host.context(owner).resources.displayMetrics
        if (event.x < 0f || event.y < 0f || event.x >= metrics.widthPixels || event.y >= metrics.heightPixels) {
            clear()
            return@synchronized
        }
        val old = s.hold.due
        s.x = event.x
        val due = s.hold.move(SystemClock.uptimeMillis(), event.x, event.y, true,
            event.x < s.startX && s.host.arrow(owner))
        if (old == due) return@synchronized
        main.removeCallbacks(s.timer)
        if (due == RightBackHold.NONE) return@synchronized
        s.timer = Runnable { timeout(s, due) }
        main.postAtTime(s.timer, due)
    }

    private fun timeout(s: Session, due: Long) {
        val y = synchronized(lock) {
            if (session !== s || !s.hold.ready(SystemClock.uptimeMillis(), due)) return
            s.hold.y
        }
        val shown = runCatching {
            val ctx = s.host.context(s.owner)
            active && api?.let(::enabled) == true && s.host.eligible(s.owner) && s.host.unlocked(ctx) &&
                s.host.arrow(s.owner) && RightBackSidebarSurface.show(ctx, y)
        }.getOrDefault(false)
        val accepted = synchronized(lock) {
            session === s && s.hold.finish(SystemClock.uptimeMillis(), due, shown)
        }
        if (!accepted) {
            synchronized(lock) { if (session === s && s.hold.due == RightBackHold.NONE) clear() }
            if (shown) RightBackSidebarSurface.dismiss()
            return
        }
        Lg.i(TAG, "sidebar opened")
        if (s.thread.looper == Looper.myLooper()) cancelNative(s) else s.thread.post { cancelNative(s) }
    }

    // 在手势所属线程走原生取消分支，已释放的序列不可影响下一次返回。
    private fun cancelNative(s: Session) {
        if (s.cancelSent || synchronized(lock) { session !== s }) return
        val cancel = MotionEvent.obtain(s.downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, s.x, s.hold.y, 0)
        try {
            cancelling.set(true)
            cancel.source = InputDevice.SOURCE_TOUCHSCREEN
            s.host.motion.invoke(s.owner, cancel)
            s.cancelSent = true
        } catch (failure: Throwable) {
            Lg.w(TAG, "cancel deferred ${failure.javaClass.simpleName}")
        } finally {
            cancelling.remove()
            cancel.recycle()
        }
    }
}
