package com.coloros16.liquidglass.hook

import android.app.KeyguardManager
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.IosNotificationMotion
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Method

object IosNotificationCenterHook {
    internal const val TAG = "LgIosShade"
    private val main = Handler(Looper.getMainLooper())
    private val handles = mutableListOf<() -> Unit>()
    private var settings: SharedPreferences? = null
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var refreshNow: (() -> Unit)? = null
    @Volatile private var scene: IosShadeScene? = null
    private var clockPercent = Prefs.DEFAULT_NOTIF_CLOCK_SCALE
    private var separateQs = 0f
    @Volatile private var clean: CleanFrame? = null
    private class CleanFrame(image: Bitmap, val width: Float, val height: Float) {
        val bitmap = WeakReference(image)
        val time = android.os.SystemClock.uptimeMillis()
    }

    // 只向当前下拉手势提供已排除通知窗口的帧。
    internal fun onCleanFrame(image: Bitmap, width: Float, height: Float) {
        if (!active) return
        val last = clean
        if (last != null && last.bitmap.get() === image) {
            if (android.os.SystemClock.uptimeMillis() - last.time <= 250L) return
            clean = CleanFrame(image, width, height)
            scene?.onCleanFrame(duplicate = true)
            return
        }
        clean = CleanFrame(image, width, height)
        scene?.onCleanFrame()
    }

    internal fun background(width: Int, height: Int, opened: Long): Bitmap? {
        val source = clean ?: return null
        if (source.time < opened - 250L || source.width != width.toFloat() || source.height != height.toFloat()) return null
        return source.bitmap.get()?.takeUnless { it.isRecycled }
    }

    // 只共享已在完全展开的通知面板画出的壁纸。
    fun notificationWallpaper(): Bitmap? = scene?.wallpaper?.takeUnless { it.isRecycled }

    private var qs = 0f
    @Volatile private var active = false
    private var controller = WeakReference<Any>(null)
    private var render: ((Any) -> Unit)? = null

    fun install(api: XposedInterface, classLoader: ClassLoader) {
        if (listener != null) return
        val prefs = Prefs.read(api)
        fun refresh() {
            if (settings !== prefs) return
            val enabled = runCatching {
                val current = Prefs.read(api)
                clockPercent = Prefs.readIntCompat(current, Prefs.KEY_NOTIF_CLOCK_SCALE, Prefs.DEFAULT_NOTIF_CLOCK_SCALE)
                    .coerceIn(Prefs.NOTIF_CLOCK_SCALE_MIN, Prefs.NOTIF_CLOCK_SCALE_MAX)
                scene?.setClockScale(clockPercent)
                val master = current.getBoolean(Prefs.KEY_MASTER, false)
                val shade = current.getBoolean(Prefs.KEY_IOS_NOTIFICATION_CENTER, false)
                Lg.i(TAG, "switch master=$master shade=$shade")
                master && shade
            }.getOrElse {
                Lg.w(TAG, "switch unavailable ${it.javaClass.simpleName}")
                false
            }
            if (!enabled) {
                unmount()
                return
            }
            if (!active) runCatching { mount(api, classLoader) }.onFailure {
                unmount()
                Lg.e(TAG, "mount failed ${it.javaClass.simpleName}: ${it.message}", it)
            }
        }
        val watcher = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == Prefs.KEY_MASTER || key == Prefs.KEY_IOS_NOTIFICATION_CENTER || key == Prefs.KEY_NOTIF_CLOCK_SCALE)
                main.post { refresh() }
        }
        settings = prefs
        refreshNow = ::refresh
        listener = watcher
        runCatching { prefs.registerOnSharedPreferenceChangeListener(watcher) }.onFailure {
            Lg.w(TAG, "listener unavailable ${it.javaClass.simpleName}")
        }
        main.post { refresh() }
    }

    // 设置页写入完成后由系统侧观察者在主线程触发。
    fun refreshSettings() {
        refreshNow?.invoke()
    }

    fun shutdownForHotReload() {
        refreshNow = null
        listener?.let { runCatching { settings?.unregisterOnSharedPreferenceChangeListener(it) } }
        listener = null
        settings = null
        if (Looper.myLooper() == Looper.getMainLooper()) unmount() else main.post { unmount() }
    }

    private fun unmount() {
        active = false
        clean = null
        release(resume = true)
        controller.clear()
        render = null
        qs = 0f
        separateQs = 0f
        handles.forEach { runCatching { it() } }
        handles.clear()
    }

    private fun release(resume: Boolean = false) {
        val last = scene ?: return
        scene = null
        IosShadeDesktop.release(resume)
        last.close()
        Lg.i(TAG, "released")
    }

    private fun mount(api: XposedInterface, loader: ClassLoader) {
        fun type(name: String) = Class.forName("com.android.systemui.$name", false, loader)
        fun after(method: Method, run: (Any, Any?) -> Unit) {
            val hook = api.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    val owner = chain.thisObject
                    if (active && owner != null && Looper.myLooper() == Looper.getMainLooper()) {
                        try {
                            run(owner, chain.getArg(0))
                        } catch (failure: Throwable) {
                            active = false
                            main.post { unmount() }
                            Lg.e(TAG, "restoring shade ${failure.javaClass.simpleName}: ${failure.message}", failure)
                        }
                    }
                    result
                }
            handles.add { hook.unhook() }
        }
        // 只在本面板所在窗口临时撤掉系统整窗模糊。
        runCatching {
            val method = type("statusbar.BlurUtils").getDeclaredMethod("applyBlur",
                Class.forName("android.view.ViewRootImpl"), java.lang.Integer.TYPE, java.lang.Boolean.TYPE)
            val hook = api.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val current = scene
                    val root = chain.getArg(0)
                    val owner = chain.thisObject
                    if (current != null && !current.closed && root != null && root === current.windowRoot &&
                        !IosShadePager.controlsOpen() &&
                        owner != null && Looper.myLooper() == Looper.getMainLooper()) {
                        val radius = chain.getArg(1)
                        val opaque = chain.getArg(2)
                        current.restoreBlur = { method.invoke(owner, root, radius, opaque) }
                        return@intercept chain.proceed(arrayOf<Any?>(root, 0, false))
                    }
                    chain.proceed()
                }
            handles.add { hook.unhook() }
        }.onFailure { Lg.w(TAG, "depth unavailable ${it.javaClass.simpleName}") }
        val panel = type("shade.NotificationPanelViewController")
        val tracking = panel.getMethod("isTracking")
        var collapsing = false
        val view = panel.getDeclaredField("mView").apply { isAccessible = true }
        val state = panel.getDeclaredField("mBarState").apply { isAccessible = true }
        val fraction = panel.getDeclaredField("mExpandedFraction").apply { isAccessible = true }
        val split = runCatching { panel.getDeclaredField("mSplitShadeEnabled").apply { isAccessible = true } }.getOrNull()
        val quick = runCatching { panel.getDeclaredField("mQsController").apply { isAccessible = true } }.getOrNull()
        val expanded = runCatching { quick?.type?.getMethod("getExpanded") }.getOrNull()
        val height = runCatching {
            panel.getDeclaredMethod("setExpandedHeightInternal", java.lang.Float.TYPE, java.lang.Boolean::class.java)
        }.recoverCatching {
            panel.getDeclaredMethod("setExpandedHeightInternal", java.lang.Float.TYPE)
        }.getOrElse {
            panel.getDeclaredMethod("setExpandedHeightInternal", java.lang.Float.TYPE, java.lang.Boolean.TYPE)
        }
        val scroller = runCatching {
            panel.getDeclaredField("mNotificationStackScrollLayoutController").apply { isAccessible = true }
        }.getOrNull()
        val stackView = runCatching { scroller?.type?.getDeclaredField("mView")?.apply { isAccessible = true } }.getOrNull()
        var lastBlock = ""
        fun blocked(reason: String) {
            if (reason != lastBlock) Lg.i(TAG, "blocked $reason")
            lastBlock = reason
            release(resume = reason == "separate-controls" || reason.startsWith("qs-"))
        }
        render = render@{ owner ->
            val value = fraction.getFloat(owner)
            val host = view.get(owner) as? FrameLayout
            val barState = state.getInt(owner)
            val splitEnabled = split?.getBoolean(owner) == true
            val qsExpanded = quick?.get(owner)?.let { expanded?.invoke(it) } == true
            if (value > .001f && barState == 0 && IosShadePager.controlsOpen(owner)) {
                return@render blocked("separate-controls")
            }
            val frame = IosNotificationMotion.frame(value, barState, maxOf(qs, separateQs), splitEnabled || qsExpanded)
            if (!frame.visible || host == null || !host.isAttachedToWindow || host.width >= host.height) {
                if (value <= 0.001f) {
                    lastBlock = ""
                    collapsing = false
                    release()
                } else blocked(when {
                    barState != 0 -> "bar=$barState"
                    splitEnabled -> "split"
                    qsExpanded -> "qs-expanded"
                    maxOf(qs, separateQs) > 0.001f -> "qs-moving"
                    host == null || !host.isAttachedToWindow -> "host"
                    else -> "size=${host.width}x${host.height}"
                })
                return@render
            }
            if (scene?.host !== host || scene?.closed == true) {
                release()
                if (host.context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
                    return@render blocked("keyguard")
                val stack = scroller?.get(owner)?.let { stackView?.get(it) as? ViewGroup }
                    ?: host.resources.getIdentifier("notification_stack_scroller", "id", "com.android.systemui")
                        .takeIf { it != 0 }?.let { host.findViewById<ViewGroup>(it) }
                if (stack == null) return@render blocked("stack")
                lastBlock = ""
                val created = IosShadeScene(host, stack, api)
                scene = created
                created.setClockScale(clockPercent)
                created.open()
                Lg.i(TAG, "opened ${host.width}x${host.height} stack=${stack.width}x${stack.height}")
            }
            val held = tracking.invoke(owner) == true
            if (held) collapsing = false
            scene?.update(frame, held, collapsing)
        }
        val bar = type("statusbar.StatusBarStateControllerImpl")
        val current = bar.getMethod("getState")
        after(bar.getDeclaredMethod("setState", java.lang.Integer.TYPE, java.lang.Boolean.TYPE)) { owner, _ ->
            if (current.invoke(owner) != 0) {
                controller.clear()
                release()
            }
        }
        val keyguard = type("statusbar.phone.StatusBarKeyguardViewManager")
        after(keyguard.getDeclaredMethod("setQsExpansion", java.lang.Float.TYPE)) { _, arg ->
            val wasOpen = qs > 0.001f
            qs = (arg as? Float)?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
            if (qs > 0.001f) release(resume = true)
            else if (wasOpen) controller.get()?.let { render?.invoke(it) }
        }
        // 分离式控制中心单独发送展开进度。
        runCatching {
            val separate = Class.forName("com.oplus.systemui.plugins.qs.animator.QSPanelExpandFraction", false, loader)
            after(separate.getDeclaredMethod("setRawFraction", java.lang.Float.TYPE)) { _, arg ->
                val wasOpen = separateQs > 0.001f
                separateQs = (arg as? Float)?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
                if (separateQs > 0.001f) release(resume = true)
                else if (wasOpen) controller.get()?.let { render?.invoke(it) }
            }
        }.onFailure { Lg.i(TAG, "separate controls unavailable ${it.javaClass.simpleName}") }
        // 到底松手可能不再触发高度回调。
        val stopped = panel.getMethod("onTrackingStopped", String::class.java, java.lang.Boolean.TYPE)
        val stopHook = api.hook(stopped).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val result = chain.proceed()
                val owner = chain.thisObject
                if (active && owner != null && owner === controller.get() && scene != null &&
                    Looper.myLooper() == Looper.getMainLooper()) {
                    collapsing = chain.getArg(1) == false
                    runCatching { render?.invoke(owner) }.onFailure {
                        release()
                        Lg.w(TAG, "settle failed ${it.javaClass.simpleName}")
                    }
                }
                result
            }
        handles.add { stopHook.unhook() }
        after(height) { owner, _ ->
            if (controller.get() !== owner) controller = WeakReference(owner)
            render?.invoke(owner)
        }
        handles.add(IosShadePager.install(api, loader, { active }) { release(resume = true) })
        handles.add(IosShadeDesktop.install(api, loader) { active && scene?.closed == false })
        handles.add(IosShadeScroll.install(api, loader) { scene?.scroll })
        active = true
        Lg.i(TAG, "mounted heightArgs=${height.parameterCount}")
    }
}
