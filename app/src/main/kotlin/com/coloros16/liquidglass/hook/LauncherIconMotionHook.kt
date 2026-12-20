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
import android.view.ViewTreeObserver
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.LauncherIconMotion
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.IdentityHashMap
import kotlin.math.abs

object LauncherIconMotionHook {
    private const val TAG = "LiquidGlass"
    private const val PREFIX = "com.android.launcher3."
    private var active: Session? = null
    @Volatile private var installed = false
    @Volatile private var boundHost: Host? = null
    private val unhooks = mutableListOf<() -> Unit>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var foreground = WeakReference<ViewGroup>(null)
    private var pendingView = WeakReference<ViewGroup>(null)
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
        val folder = runCatching { type("folder.FolderIcon") }.getOrNull()
        val normal by lazy { type("LauncherState").getField("NORMAL").get(null) }
        fun existing(): ViewGroup? {
            val cls = launcher.returnType
            val tracker = cls.getField("ACTIVITY_TRACKER").get(null) ?: return null
            val activity = tracker.javaClass.getMethod("getCreatedActivity").invoke(tracker) ?: return null
            return workspaceOf(activity)
        }
        val current = workspace.getMethod("getCurrentPage")
        val anchor = workspace.getMethod("getScrollForPage", Integer.TYPE)
        val content = cell.getMethod("getShortcutsAndWidgets")
        val scrolling = workspace.getMethod("isPageInTransition")
        val switching = workspace.getMethod("isSwitchingState")
        private val launcher = workspace.getMethod("getLauncher")
        private val getWorkspace = launcher.returnType.getMethod("getWorkspace")
        private val manager = launcher.returnType.getMethod("getStateManager")
        private val state = manager.returnType.getMethod("getState")

        fun workspaceOf(owner: Any?): ViewGroup? {
            val view = when {
                workspace.isInstance(owner) -> owner
                launcher.returnType.isInstance(owner) -> getWorkspace.invoke(owner)
                else -> null
            }
            return (view as? ViewGroup)?.takeIf { workspace.isInstance(it) }
        }

        // 只查需要的签名，桌面生命周期从 Activity 的无参回调接入。
        fun events(): List<Method> = buildList {
            fun bind(owner: Class<*>, name: String, vararg types: String) {
                runCatching {
                    val args = types.map {
                        when (it) {
                            "int" -> Integer.TYPE
                            "boolean" -> java.lang.Boolean.TYPE
                            "touch" -> MotionEvent::class.java
                            else -> type(it)
                        }
                    }.toTypedArray()
                    val method = if (name == "onAttachedToWindow" || name == "onDetachedFromWindow") {
                        owner.getMethod(name, *args).also {
                            check(it.declaringClass == workspace || it.declaringClass.name == PREFIX + "Workspace")
                        }
                    } else owner.getDeclaredMethod(name, *args)
                    add(method)
                }.onFailure {
                    Lg.w(TAG, "icon-motion missing ${owner.simpleName}.$name ${it.javaClass.simpleName}")
                }
            }
            val activity = launcher.returnType
            bind(activity, "onResume")
            bind(activity, "onPause")
            bind(activity, "finishBindingItems", "util.IntSet")
            bind(activity, "onWindowFocusChanged", "boolean")
            bind(workspace, "onAttachedToWindow")
            bind(workspace, "onDetachedFromWindow")
            bind(workspace, "onWindowFocusChanged", "boolean")
            bind(workspace, "onPageBeginTransition")
            bind(workspace, "onPageEndTransition")
            bind(workspace, "onScrollChanged", "int", "int", "int", "int")
            bind(workspace, "dispatchTouchEvent", "touch")
            bind(workspace, "setState", "LauncherState")
            bind(workspace, "setStateWithAnimation", "LauncherState", "states.StateAnimationConfig", "anim.PendingAnimation")
        }

        fun normalState(view: ViewGroup) = state.invoke(manager.invoke(launcher.invoke(view))) === normal

        fun onDesktop(view: ViewGroup): Boolean =
            view.hasWindowFocus() && view.isShown && switching.invoke(view) == false && normalState(view)
    }

    fun shutdownForHotReload() {
        installed = false
        boundHost = null
        unhooks.forEach { runCatching { it() } }
        unhooks.clear()
        runCatching { stopWatching?.invoke() }
        stopWatching = null
        val cleanup = Runnable {
            if (boundHost == null) {
                foreground.clear()
                pendingView.clear()
            }
            active?.takeIf { it.host !== boundHost }?.close()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) cleanup.run() else main.post(cleanup)
    }

    fun install(api: XposedInterface, classLoader: ClassLoader) {
        if (installed) return
        try {
            val host = Host(classLoader)
            val methods = host.events()
            val mounted = mutableSetOf<String>()
            for (method in methods) {
                val name = method.name
                try {
                    val handle = api.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                        if (!installed || boundHost !== host) return@intercept chain.proceed()
                        val owner = chain.getThisObject()
                        if (name == "dispatchTouchEvent") {
                            val view = owner as? ViewGroup ?: return@intercept chain.proceed()
                            val event = chain.getArg(0) as? MotionEvent
                            if (event?.actionMasked == MotionEvent.ACTION_DOWN && active?.workspace !== view) {
                                runCatching { activate(api, host, view, source = "down") }
                                    .onFailure { trace("down") { "activate down failed=${it.javaClass.simpleName}" } }
                            }
                            val session = active?.takeIf { it.workspace === view }
                            if (event != null && session?.consume(event) == true) return@intercept true
                            return@intercept chain.proceed()
                        }
                        val result = chain.proceed()
                        try {
                            val view = host.workspaceOf(owner) ?: return@intercept result
                            val current = active?.takeIf { it.workspace === view }
                            when (name) {
                                "onPageBeginTransition" -> activate(api, host, view, source = "page")
                                "onScrollChanged" -> {
                                    val x = chain.getArg(0) as Int
                                    if (x != chain.getArg(2)) {
                                        if (current == null && foreground.get() !== view) {
                                            activate(api, host, view, source = "scroll")
                                        }
                                        active?.takeIf { it.workspace === view }?.scroll(x)
                                    }
                                }
                                "onPageEndTransition" -> current?.finishScroll()
                                "onPause", "onDetachedFromWindow" -> leave(view)
                                "onWindowFocusChanged" -> if (chain.getArg(0) == true) {
                                    bindWhenReady(api, host, view, name)
                                } else leave(view)
                                "onResume", "finishBindingItems", "onAttachedToWindow" ->
                                    bindWhenReady(api, host, view, name)
                                else -> if (chain.getArg(0) === host.normal) activate(api, host, view, true, name) else leave(view)
                            }
                        } catch (t: Throwable) {
                            trace("event-$name") { "event=$name failed=${t.javaClass.simpleName}" }
                        }
                        result
                    }
                    unhooks.add { handle.unhook() }
                    mounted.add(name)
                } catch (failure: Throwable) {
                    Lg.w(TAG, "icon-motion skip event=$name reason=${failure.javaClass.simpleName}")
                }
            }
            orbitAvailable = "onPageEndTransition" in mounted || "onScrollChanged" in mounted
            gravityAvailable = "dispatchTouchEvent" in mounted && "onWindowFocusChanged" in mounted
            check(orbitAvailable || gravityAvailable) { "no complete motion channel: $mounted" }
            boundHost = host
            installed = true
            try {
                val prefs = Prefs.read(api)
                val watcher = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    if (key == null || key == Prefs.KEY_MASTER || key == Prefs.KEY_ICON_ORBIT_ENABLE ||
                        key == Prefs.KEY_ICON_GRAVITY_ENABLE) main.post {
                        if (installed && boundHost === host) reconnect(api, host, "prefs")
                    }
                }
                prefs.registerOnSharedPreferenceChangeListener(watcher)
                stopWatching = { prefs.unregisterOnSharedPreferenceChangeListener(watcher) }
            } catch (t: Throwable) {
                Lg.w(TAG, "icon-motion prefs listener unavailable", t)
            }
            Lg.i(TAG, "icon-motion mounted count=${unhooks.size} orbit=$orbitAvailable gravity=$gravityAvailable events=$mounted")
            main.post { if (installed && boundHost === host) reconnect(api, host, "install") }
        } catch (t: Throwable) {
            shutdownForHotReload()
            Lg.w(TAG, "icon-motion unavailable", t)
        }
    }

    // 绑定完成回调可能比焦点标志早一帧，排一次主线程任务重新核验。
    private fun bindWhenReady(api: XposedInterface, host: Host, view: ViewGroup, source: String) {
        if (view.isAttachedToWindow && view.hasWindowFocus() && view.isShown && host.normalState(view)) {
            pendingView.clear()
            activate(api, host, view, source = source)
            return
        }
        if (pendingView.get() === view) return
        val ticket = WeakReference(view)
        pendingView = ticket
        main.post {
            if (!installed || boundHost !== host || pendingView !== ticket) return@post
            val target = ticket.get() ?: return@post
            ticket.clear()
            runCatching { activate(api, host, target, source = "$source-post") }
                .onFailure { trace("late") { "late bind failed=${it.javaClass.simpleName}" } }
        }
    }

    private fun reconnect(api: XposedInterface, host: Host, source: String) {
        try {
            val view = runCatching { host.existing() }.getOrNull()?.takeIf { it.isAttachedToWindow }
                ?: foreground.get()?.takeIf { it.isAttachedToWindow }
            if (view == null) {
                trace("wait") { "waiting workspace source=$source" }
                return
            }
            bindWhenReady(api, host, view, source)
        } catch (failure: Throwable) {
            Lg.w(TAG, "icon-motion reconnect $source failed", failure)
        }
    }

    private fun leave(view: ViewGroup) {
        if (pendingView.get() === view) pendingView.clear()
        if (foreground.get() === view) foreground.clear()
        active?.takeIf { it.workspace === view }?.close()
    }

    private fun activate(api: XposedInterface, host: Host, view: ViewGroup, entering: Boolean = false, source: String) {
        if (!installed || boundHost !== host || !view.isAttachedToWindow || !view.hasWindowFocus()) {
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
        if (previous != null && previous.host === host && previous.workspace === view &&
            previous.orbit == orbit && previous.gravity == gravity) {
            previous.ensureSensor()
            return
        }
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
    ) : SensorEventListener, View.OnAttachStateChangeListener, ViewTreeObserver.OnScrollChangedListener, Runnable {
        private val poses = IdentityHashMap<View, Pose>()
        private val clipping = IdentityHashMap<ViewGroup, Pair<Boolean, Boolean>>()
        private val span = LauncherIconMotion.PageSpan()
        private val anchor: (Int) -> Int = { host.anchor.invoke(workspace, it) as Int }
        private val laidOutLeft: (Int) -> Int? = { index ->
            workspace.getChildAt(index)?.takeIf { it.isLaidOut && it.width > 0 && it.visibility != View.GONE }?.left
        }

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
        private var observer: ViewTreeObserver? = null
        private var observedX = workspace.scrollX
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
            if (orbit) {
                observer = workspace.viewTreeObserver.also { it.addOnScrollChangedListener(this) }
                runCatching { if (host.scrolling.invoke(workspace) == true) scroll(observedX) }
                    .onFailure { trace("resume-page") { "resume page failed=${it.javaClass.simpleName}" } }
            }
            ensureSensor()
        }

        fun ensureSensor() {
            if (!gravity || sensors != null) return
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
            observer?.takeIf { it.isAlive }?.removeOnScrollChangedListener(this)
            observer = null
            sensors?.unregisterListener(this)
            sensors = null
            workspace.removeOnAttachStateChangeListener(this)
            restore()
        }

        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) = leave(workspace)

        override fun onScrollChanged() {
            if (active !== this || workspace.scrollX == observedX) return
            runCatching { scroll(workspace.scrollX) }.onFailure {
                restore()
                trace("scroll-tree") { "tree scroll failed=${it.javaClass.simpleName}" }
            }
        }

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
                    (host.icon.isInstance(v) || host.folder?.isInstance(v) == true)) block(v)
            }
        }

        fun finishScroll() {
            if (world == null) restore()
        }

        fun scroll(x: Int) {
            observedX = x
            if (world != null) restore()
            if (!orbit) return
            if (!host.onDesktop(workspace)) {
                trace("orbit-block") { "orbit blocked shown=${workspace.isShown} focus=${workspace.hasWindowFocus()} switching=${host.switching.invoke(workspace)} normal=${host.normalState(workspace)}" }
                if (poses.isNotEmpty() || clipping.isNotEmpty()) restore()
                return
            }
            if (!span.locate(x, workspace.childCount, anchor, laidOutLeft)) {
                restore()
                return
            }
            val left = span.left
            val right = span.right
            val lo = span.lo
            val hi = span.hi
            val t = (x - lo).toFloat() / (hi - lo)
            turnFrame++
            val outgoing = container(left)
            val incoming = container(right)
            var count = 0
            if (outgoing != null) forIcons(outgoing) { count++ }
            val startRight = count
            if (incoming != null) forIcons(incoming) { count++ }
            trace("orbit") { "orbit x=$x anchors=$lo/$hi icons=$startRight/${count - startRight} pages=${workspace.childCount} fromLayout=${span.fromLayout}" }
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
