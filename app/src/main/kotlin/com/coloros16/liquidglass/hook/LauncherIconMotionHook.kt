package com.coloros16.liquidglass.hook

import android.content.Context
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.LauncherIconMotion
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.IdentityHashMap
import kotlin.math.abs

object LauncherIconMotionHook {
    private const val TAG = "LiquidGlass"
    private const val PREFIX = "com.android.launcher3."
    private var active: Session? = null
    @Volatile private var installed = false
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var foreground = WeakReference<ViewGroup>(null)
    private var stopWatching: (() -> Unit)? = null
    private val diagnostics = HashMap<String, Long>()
    private var gravityAvailable = false
    private var orbitAvailable = false

    private inline fun trace(key: String, message: () -> String) {
        val now = SystemClock.uptimeMillis()
        val last = diagnostics[key]
        if (last != null && now - last < 2500L) return
        diagnostics[key] = now
        Lg.i(TAG, "icon-motion " + message())
    }

    private class Host(private val loader: ClassLoader) {
        private fun type(name: String) = Class.forName(PREFIX + name, false, loader)
        val workspace = type("OplusWorkspace")
        val cell = type("CellLayout")
        val icon = type("BubbleTextView")
        val folder = type("folder.FolderIcon")
        val normal by lazy { type("LauncherState").getField("NORMAL").get(null) }
        fun existing(): ViewGroup? {
            val cls = launcher.returnType
            val tracker = cls.getField("ACTIVITY_TRACKER").get(null) ?: return null
            val activity = tracker.javaClass.getMethod("getCreatedActivity").invoke(tracker) ?: return null
            val view = cls.getMethod("getWorkspace").invoke(activity) as? ViewGroup
            return view?.takeIf { workspace.isInstance(it) }
        }
        val current = workspace.getMethod("getCurrentPage")
        val anchor = workspace.getMethod("getScrollForPage", Integer.TYPE)
        val content = cell.getMethod("getShortcutsAndWidgets")
        val scrolling = workspace.getMethod("isPageInTransition")
        val switching = workspace.getMethod("isSwitchingState")
        private val launcher = workspace.getMethod("getLauncher")
        private val manager = launcher.returnType.getMethod("getStateManager")
        private val state = manager.returnType.getMethod("getState")

        fun normalState(view: ViewGroup) = state.invoke(manager.invoke(launcher.invoke(view))) === normal

        fun onDesktop(view: ViewGroup): Boolean =
            view.hasWindowFocus() && view.isShown && switching.invoke(view) == false && normalState(view)
    }

    fun shutdownForHotReload() {
        installed = false
        runCatching { stopWatching?.invoke() }
        stopWatching = null
        val cleanup = Runnable {
            foreground.clear()
            active?.close()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) cleanup.run() else main.post(cleanup)
    }

    fun install(api: XposedInterface, classLoader: ClassLoader) {
        if (installed) return
        try {
            val host = Host(classLoader)
            val events = setOf("onResume", "onPause", "onWindowFocusChanged", "setState", "setStateWithAnimation",
                "onScrollChanged", "onPageBeginTransition", "onPageEndTransition", "dispatchTouchEvent")
            val methods = host.workspace.declaredMethods.filter { method ->
                method.name in events && !method.isBridge && !method.isSynthetic &&
                    when (method.name) {
                        "onScrollChanged" -> method.parameterTypes.contentEquals(Array(4) { Integer.TYPE })
                        "dispatchTouchEvent" -> method.parameterTypes.contentEquals(arrayOf(MotionEvent::class.java))
                        "onPageBeginTransition", "onPageEndTransition" -> method.parameterCount == 0
                        "setState", "setStateWithAnimation" -> method.parameterTypes.firstOrNull()?.name == PREFIX + "LauncherState"
                        else -> method.parameterCount == 1
                    }
            }
            val mounted = mutableSetOf<String>()
            for (method in methods) {
                val name = method.name
                try {
                    api.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                    if (!installed) return@intercept chain.proceed()
                    val view = chain.getThisObject() as? ViewGroup ?: return@intercept chain.proceed()
                    val current = active?.takeIf { it.workspace === view }
                    if (name == "dispatchTouchEvent") {
                        val event = chain.getArg(0) as? MotionEvent
                        if (event?.actionMasked == MotionEvent.ACTION_DOWN && current == null) {
                            runCatching { activate(api, host, view, source = "down") }
                                .onFailure { trace("down") { "activate down failed=${it.javaClass.simpleName}" } }
                        }
                        if (event != null && current?.consume(event) == true) return@intercept true
                        return@intercept chain.proceed()
                    }
                    val result = chain.proceed()
                    try {
                        when (name) {
                            "onPageBeginTransition" -> activate(api, host, view, source = "page")
                            "onScrollChanged" -> {
                                val x = chain.getArg(0) as Int
                                if (x != chain.getArg(2)) current?.scroll(x)
                            }
                            "onPageEndTransition" -> current?.finishScroll()
                            "onPause" -> leave(view)
                            "onWindowFocusChanged" -> if (chain.getArg(0) == true) activate(api, host, view, source = name) else leave(view)
                            "onResume" -> activate(api, host, view, source = name)
                            else -> if (chain.getArg(0) === host.normal) activate(api, host, view, true, name) else leave(view)
                        }
                    } catch (t: Throwable) {
                        current?.close()
                        Lg.w(TAG, "icon-motion event=$name", t)
                    }
                    result
                    }
                    mounted.add(name)
                } catch (failure: Throwable) {
                    Lg.w(TAG, "icon-motion skip event=$name reason=${failure.javaClass.simpleName}")
                }
            }
            orbitAvailable = "onScrollChanged" in mounted && "onPageEndTransition" in mounted
            gravityAvailable = "dispatchTouchEvent" in mounted && "onWindowFocusChanged" in mounted
            check(orbitAvailable || gravityAvailable) { "no complete motion channel: $mounted" }
            installed = true
            try {
                val prefs = Prefs.read(api)
                val watcher = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    if (key == null || key == Prefs.KEY_MASTER || key == Prefs.KEY_ICON_ORBIT_ENABLE ||
                        key == Prefs.KEY_ICON_GRAVITY_ENABLE) main.post {
                        if (installed) reconnect(api, host, "prefs")
                    }
                }
                prefs.registerOnSharedPreferenceChangeListener(watcher)
                stopWatching = { prefs.unregisterOnSharedPreferenceChangeListener(watcher) }
            } catch (t: Throwable) {
                Lg.w(TAG, "icon-motion prefs listener unavailable", t)
            }
            Lg.i(TAG, "icon-motion mounted count=${mounted.size} orbit=$orbitAvailable gravity=$gravityAvailable missing=${events - mounted}")
            main.post { if (installed) reconnect(api, host, "install") }
        } catch (t: Throwable) {
            Lg.w(TAG, "icon-motion unavailable", t)
        }
    }

    private fun reconnect(api: XposedInterface, host: Host, source: String) {
        try {
            val view = foreground.get()?.takeIf { it.isAttachedToWindow } ?: host.existing()
            if (view == null) {
                trace("wait") { "waiting workspace source=$source" }
                return
            }
            activate(api, host, view, source = source)
        } catch (failure: Throwable) {
            Lg.w(TAG, "icon-motion reconnect $source failed", failure)
        }
    }

    private fun leave(view: ViewGroup) {
        if (foreground.get() === view) foreground.clear()
        active?.takeIf { it.workspace === view }?.close()
    }

    private fun activate(api: XposedInterface, host: Host, view: ViewGroup, entering: Boolean = false, source: String) {
        if (!installed || !view.isAttachedToWindow || !view.hasWindowFocus()) {
            trace("detached") { "wait source=$source attached=${view.isAttachedToWindow} focus=${view.hasWindowFocus()}" }
            leave(view)
            return
        }
        if (!entering && !host.normalState(view)) {
            trace("state") { "wait source=$source normal=false" }
            leave(view)
            return
        }
        foreground = WeakReference(view)
        val prefs = Prefs.read(api)
        val master = prefs.getBoolean(Prefs.KEY_MASTER, false)
        val orbit = orbitAvailable && master && prefs.getBoolean(Prefs.KEY_ICON_ORBIT_ENABLE, false)
        val gravity = gravityAvailable && master && prefs.getBoolean(Prefs.KEY_ICON_GRAVITY_ENABLE, false)
        trace("config-$orbit-$gravity") {
            "config source=$source master=$master orbit=$orbit gravity=$gravity pages=${view.childCount} shown=${view.isShown}"
        }
        val previous = active
        if (previous != null && previous.workspace === view && previous.orbit == orbit && previous.gravity == gravity) return
        previous?.close()
        if (!orbit && !gravity) return
        val session = Session(view, host, orbit, gravity)
        active = session
        try {
            session.start()
        } catch (t: Throwable) {
            session.close()
            throw t
        }
    }

    // 只撤销当前仍由本次效果持有的变换。
    private class Pose(val view: View) {
        private var baseX = view.translationX
        private var baseY = view.translationY
        private var baseR = view.rotation
        private var baseScaleX = view.scaleX
        private var baseScaleY = view.scaleY
        private var lastX = baseX
        private var lastY = baseY
        private var lastR = baseR
        private var lastScaleX = baseScaleX
        private var lastScaleY = baseScaleY
        var frame = 0

        fun move(x: Float, y: Float, angle: Float, scale: Float = 1f) {
            if (view.translationX != lastX) baseX = view.translationX
            if (view.translationY != lastY) baseY = view.translationY
            if (view.rotation != lastR) baseR = view.rotation
            if (view.scaleX != lastScaleX) baseScaleX = view.scaleX
            if (view.scaleY != lastScaleY) baseScaleY = view.scaleY
            lastX = baseX + x
            lastY = baseY + y
            lastR = baseR + angle
            lastScaleX = baseScaleX * scale
            lastScaleY = baseScaleY * scale
            view.translationX = lastX
            view.translationY = lastY
            view.rotation = lastR
            view.scaleX = lastScaleX
            view.scaleY = lastScaleY
        }
    }

    private class Session(
        val workspace: ViewGroup, val host: Host, val orbit: Boolean, val gravity: Boolean,
    ) : SensorEventListener, View.OnAttachStateChangeListener, Runnable {
        private val poses = IdentityHashMap<View, Pose>()
        private val clipping = IdentityHashMap<ViewGroup, Pair<Boolean, Boolean>>()

        // 翻页时允许两页的图标跨越页界。
        private fun allowOverlap(group: ViewGroup) {
            var node: ViewGroup? = group
            while (node != null && node !== workspace) {
                if (!clipping.containsKey(node)) {
                    clipping[node] = node.clipChildren to node.clipToPadding
                    node.clipChildren = false
                    node.clipToPadding = false
                }
                node = node.parent as? ViewGroup
            }
        }

        private val falling = ArrayList<Pose>()
        private val shake = LauncherIconMotion.Shake()
        private var sensors: SensorManager? = null
        private var world: LauncherIconMotion.Gravity? = null
        private var frameQueued = false
        private var lastFrame = 0L
        private var eatTouch = false
        private var turnFrame = 0
        private var lastSensor = 0L
        private var filteredX = 0f
        private var filteredY = 0f
        private var filteredZ = 0f

        fun start() {
            workspace.addOnAttachStateChangeListener(this)
            if (!gravity) return
            runCatching {
                val manager = workspace.context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
                val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                if (manager != null && sensor != null &&
                    manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, main)) sensors = manager
                trace("sensor") { "sensor registered=${sensors != null} present=${sensor != null}" }
            }.onFailure { Lg.w(TAG, "icon-motion sensor failed", it) }
        }

        fun close() {
            if (active === this) active = null
            sensors?.unregisterListener(this)
            sensors = null
            workspace.removeOnAttachStateChangeListener(this)
            restore()
        }

        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) = leave(workspace)

        fun restore() {
            workspace.removeCallbacks(this)
            frameQueued = false
            lastFrame = 0L
            if (world != null) Lg.i(TAG, "icon-motion gravity exit")
            world = null
            falling.clear()
            for (pose in poses.values) pose.move(0f, 0f, 0f)
            poses.clear()
            for ((node, flags) in clipping) {
                if (!node.clipChildren) node.clipChildren = flags.first
                if (!node.clipToPadding) node.clipToPadding = flags.second
            }
            clipping.clear()
        }

        fun consume(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                eatTouch = world != null
                if (eatTouch) restore()
            }
            val consumed = eatTouch
            if (event.actionMasked == MotionEvent.ACTION_CANCEL || event.actionMasked == MotionEvent.ACTION_UP) eatTouch = false
            return consumed
        }

        private fun container(index: Int): ViewGroup? {
            val page = workspace.getChildAt(index) ?: return null
            if (!host.cell.isInstance(page)) return null
            return host.content.invoke(page) as? ViewGroup
        }

        private inline fun forIcons(group: ViewGroup, block: (View) -> Unit) {
            for (i in 0 until group.childCount) {
                val v = group.getChildAt(i) ?: continue
                if (v.visibility == View.VISIBLE && v.width > 0 && v.height > 0 &&
                    (host.icon.isInstance(v) || host.folder.isInstance(v))) block(v)
            }
        }

        fun finishScroll() {
            if (world == null) restore()
        }

        fun scroll(x: Int) {
            if (world != null) restore()
            if (!orbit) return
            if (!host.onDesktop(workspace)) {
                trace("orbit-block") { "orbit blocked shown=${workspace.isShown} focus=${workspace.hasWindowFocus()} switching=${host.switching.invoke(workspace)} normal=${host.normalState(workspace)}" }
                if (poses.isNotEmpty() || clipping.isNotEmpty()) restore()
                return
            }
            var left = -1
            var right = -1
            var lo = Int.MIN_VALUE
            var hi = Int.MAX_VALUE
            for (i in 0 until workspace.childCount) {
                val pos = host.anchor.invoke(workspace, i) as Int
                if (pos == x) {
                    restore()
                    return
                }
                if (pos < x && pos > lo) { lo = pos; left = i }
                if (pos > x && pos < hi) { hi = pos; right = i }
            }
            if (left < 0 || right < 0) {
                trace("anchor") { "orbit outside x=$x pages=${workspace.childCount} anchors=$lo/$hi" }
                restore()
                return
            }
            val t = (x - lo).toFloat() / (hi - lo)
            turnFrame++
            val outgoing = container(left)
            val incoming = container(right)
            var count = 0
            if (outgoing != null) forIcons(outgoing) { count++ }
            val startRight = count
            if (incoming != null) forIcons(incoming) { count++ }
            trace("orbit") { "orbit x=$x anchors=$lo/$hi icons=$startRight/${count - startRight} pages=${workspace.childCount}" }
            val stride = (hi - lo).toFloat()
            if (outgoing != null) turn(outgoing, -t, stride, startRight)
            if (incoming != null) turn(incoming, 1f - t, stride, count - startRight)
            val iterator = poses.values.iterator()
            while (iterator.hasNext()) {
                val pose = iterator.next()
                if (pose.frame == turnFrame) continue
                pose.move(0f, 0f, 0f)
                iterator.remove()
            }
        }

        private fun turn(group: ViewGroup, offset: Float, stride: Float, count: Int) {
            if (count <= 0) return
            allowOverlap(group)
            val radius = minOf(group.width, group.height) * 0.34f
            var index = 0
            forIcons(group) { view ->
                val pose = poses.getOrPut(view) { Pose(view) }
                pose.frame = turnFrame
                val delta = LauncherIconMotion.orbit(
                    view.left + (view.width - group.width) * 0.5f,
                    view.top + (view.height - group.height) * 0.5f, offset, stride, radius, index++, count,
                )
                pose.move(delta.x, delta.y, delta.degrees, delta.scale)
            }
        }

        private fun drop() {
            if (!host.onDesktop(workspace) || host.scrolling.invoke(workspace) == true) {
                trace("blocked") { "gravity blocked focus=${workspace.hasWindowFocus()} switching=${host.switching.invoke(workspace)} scrolling=${host.scrolling.invoke(workspace)}" }
                return
            }
            val index = host.current.invoke(workspace) as Int
            val group = container(index)
            if (group == null || group.width <= 0 || group.height <= 0) {
                trace("page") { "gravity invalid page=$index class=${workspace.getChildAt(index)?.javaClass?.simpleName}" }
                return
            }
            restore()
            val bodies = ArrayList<LauncherIconMotion.Body>()
            forIcons(group) { view ->
                val pose = Pose(view)
                poses[view] = pose
                falling.add(pose)
                val vx = (bodies.size * 37 % 19 - 9) * view.width * 0.16f
                bodies.add(LauncherIconMotion.Body(view.left + view.width * 0.5f, view.top + view.height * 0.5f,
                    view.width * 0.43f, view.height * 0.45f, vx))
            }
            if (bodies.isEmpty()) {
                trace("empty") { "gravity no icons page=$index children=${group.childCount}" }
                return
            }
            world = LauncherIconMotion.Gravity(group.width.toFloat(), group.height.toFloat(), bodies)
            Lg.i(TAG, "icon-motion gravity enter icons=${bodies.size}")
            queueFrame()
        }

        private fun queueFrame() {
            if (frameQueued) return
            frameQueued = true
            workspace.postOnAnimation(this)
        }

        override fun run() {
            frameQueued = false
            val scene = world ?: return
            if (!workspace.isShown || !workspace.hasWindowFocus()) {
                close()
                return
            }
            val now = System.nanoTime()
            val running = scene.advance(if (lastFrame == 0L) 1f / 60f else (now - lastFrame) / 1e9f)
            lastFrame = now
            for (i in falling.indices) {
                val b = scene.bodies[i]
                val icon = falling[i]
                if (!icon.view.isAttachedToWindow) {
                    restore()
                    return
                }
                icon.move(b.x - b.originX, b.y - b.originY, b.degrees)
            }
            if (running) queueFrame() else lastFrame = 0L
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        override fun onSensorChanged(event: SensorEvent) {
            if (active !== this || event.values.size < 3) return
            val x = event.values[0]
            val y = event.values[1]
            val z = event.values[2]
            val ms = event.timestamp / 1_000_000L
            val dt = ms - lastSensor
            if (lastSensor == 0L) trace("sample") { "sensor first sample" }
            lastSensor = ms
            if (dt <= 0L || dt > 300L) {
                filteredX = x
                filteredY = y
                filteredZ = z
                return
            }
            val k = dt / (180f + dt)
            filteredX += (x - filteredX) * k
            filteredY += (y - filteredY) * k
            filteredZ += (z - filteredZ) * k
            if (world == null) {
                val fired = shake.sample(ms, x - filteredX, y - filteredY, z - filteredZ)
                if (shake.accepted) trace("shake") { "shake pulse accepted" }
                if (fired) {
                    try { drop() } catch (t: Throwable) {
                        close()
                        Lg.w(TAG, "icon-motion gravity failed", t)
                    }
                }
                return
            }
            val gx = -filteredX / SensorManager.GRAVITY_EARTH
            val gy = filteredY / SensorManager.GRAVITY_EARTH
            val scene = world ?: return
            val changed = if (abs(gx) + abs(gy) < 0.18f) scene.tilt(0f, 1f)
            else when (workspace.display?.rotation) {
                Surface.ROTATION_90 -> scene.tilt(-gy, gx)
                Surface.ROTATION_180 -> scene.tilt(-gx, -gy)
                Surface.ROTATION_270 -> scene.tilt(gy, -gx)
                else -> scene.tilt(gx, gy)
            }
            if (changed) queueFrame()
        }
    }
}
