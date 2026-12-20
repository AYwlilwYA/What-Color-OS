package com.coloros16.liquidglass.hook

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.QuickBackScope
import com.coloros16.liquidglass.engine.QuickBackScope.Action
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object QuickBackHook {
    private const val TAG = "LgQuickBack"
    private const val RUNNER = "com.android.launcher3.LauncherAnimationRunner"
    private const val SWIPE = "com.oplus.quickstep.gesture.OplusBaseSwipeUpHandler"
    private const val FEATURE = "com.oplus.quickstep.utils.AnimationFeatureHelper"
    private const val MANAGER = "com.oplus.quickstep.utils.OplusAnimManager"
    private val remove = mutableListOf<() -> Unit>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val mode = XposedInterface.ExceptionMode.PROTECTIVE
    private val imeHeight by lazy {
        runCatching {
            android.view.inputmethod.InputMethodManager::class.java.getMethod("getInputMethodWindowVisibleHeight")
        }.getOrNull()
    }

    private fun interactive(ctx: Context): Boolean {
        if (ctx.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked != false) return false
        if (ctx.getSystemService(android.os.PowerManager::class.java)?.isInteractive != true) return false
        val height = imeHeight ?: return true
        return runCatching {
            val manager = ctx.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            height.invoke(manager) == 0
        }.getOrDefault(false)
    }

    @Synchronized
    fun shutdownForHotReload() {
        remove.asReversed().forEach { runCatching { it() } }
        remove.clear()
    }

    private fun enabled(api: XposedInterface) = runCatching {
        val prefs = Prefs.read(api)
        prefs.getBoolean(Prefs.KEY_MASTER, false) && prefs.getBoolean(Prefs.KEY_QUICK_BACK, false)
    }.getOrDefault(false)

    private class Opening(val pkg: String, var task: Int, var owner: Any?) {
        val started = SystemClock.uptimeMillis()
        val scope = QuickBackScope()
        var source = ""
        var finished = false
        fun live() = !finished && SystemClock.uptimeMillis() - started < 1500L
    }

    private class Host(private val loader: ClassLoader) {
        private fun type(name: String) = Class.forName(name, false, loader)
        private val mgr = type(MANAGER)
        private val instance = mgr.getField("INSTANCE")
        private val helper = mgr.getMethod("getInterceptKeyHelper")
        private val send = helper.returnType.getMethod("sendBackKeyEvent", Context::class.java)
        private val service = type("com.android.quickstep.OplusBaseTouchInteractionService")
        private val getService = service.getMethod("getInstance")
        private val slide = runCatching { service.getMethod("simulateUpSlide", java.lang.Boolean.TYPE) }
            .getOrElse { service.getMethod("simulateUpSlide") }

        fun sendBack(context: Context) {
            send.invoke(helper.invoke(instance.get(null)), context)
        }

        fun interrupt(): Boolean {
            val owner = getService.invoke(null) ?: return false
            if (slide.parameterCount == 0) slide.invoke(owner) else slide.invoke(owner, false)
            return true
        }
    }

    private class Route(val api: XposedInterface, val host: Host) {
        private var active: Opening? = null
        private var pending: Runnable? = null
        @Volatile var closed = false

        fun reset() {
            pending?.let { main.removeCallbacks(it) }
            pending = null
            active = null
        }

        fun begin(pkg: String, task: Int = -1, owner: Any? = null) {
            if (closed || pkg == VersionPool.PKG_LAUNCHER) return
            val old = active
            if (owner != null && old != null && old.owner == null && old.pkg == pkg && old.live()) {
                old.owner = owner
                old.task = task
                return
            }
            reset()
            active = Opening(pkg, task, owner)
        }

        fun finish(owner: Any, cancelled: Boolean) {
            val opening = active ?: return
            if (opening.owner !== owner) return
            if (cancelled) {
                reset()
                return
            }
            opening.finished = true
            opening.scope.finish()
            if (opening.scope.pending) schedule(opening, 40)
        }

        @Suppress("DEPRECATION")
        private fun top(context: Context): ActivityManager.RunningTaskInfo? =
            runCatching { context.getSystemService(ActivityManager::class.java)?.getRunningTasks(1)?.firstOrNull() }.getOrNull()

        // 只在原目标任务已接手时补送按键，阻止切换到其他应用后误发。
        private fun schedule(opening: Opening, delay: Long) {
            pending?.let { main.removeCallbacks(it) }
            val action = Runnable {
                if (closed || active !== opening || !opening.scope.claim() || !enabled(api)) return@Runnable
                pending = null
                val context = Lg.processContext() ?: return@Runnable
                val task = top(context)
                if (task == null || !interactive(context) || task.topActivity?.packageName != opening.pkg ||
                    (opening.task >= 0 && task.taskId != opening.task)) {
                    Lg.i(TAG, "route=" + opening.source + " action=drop-target-changed")
                    return@Runnable
                }
                runCatching {
                    host.sendBack(context)
                    Lg.i(TAG, "route=" + opening.source + " action=app")
                }.onFailure { Lg.w(TAG, "send failed", it) }
            }
            pending = action
            main.postDelayed(action, delay)
        }

        fun press(source: String, owner: Any?, downTime: Long? = null): Action {
            if (closed || Looper.myLooper() !== Looper.getMainLooper() || !enabled(api)) return Action.PASS
            var current = active?.takeIf { it.live() }
            if (current == null && source == "window") return Action.PASS
            val context = Lg.processContext() ?: return Action.PASS
            if (!interactive(context)) return Action.PASS
            if (current == null || (source == "runner" && current.owner != null && current.owner !== owner)) {
                val target = top(context) ?: return Action.PASS
                val pkg = target.topActivity?.packageName ?: return Action.PASS
                if (pkg == VersionPool.PKG_LAUNCHER) return Action.PASS
                begin(pkg, target.taskId, owner)
                current = active ?: return Action.PASS
            }
            val action = current.scope.press(SystemClock.uptimeMillis(), downTime)
            when (action) {
                Action.APP -> {
                    current.source = source
                    schedule(current, if (current.owner == null) 350 else 1200)
                }
                Action.INTERRUPT -> {
                    pending?.let { main.removeCallbacks(it) }
                    pending = null
                }
                else -> Unit
            }
            Lg.i(TAG, "route=$source decision=$action")
            return action
        }
    }

    @Synchronized
    fun install(api: XposedInterface, loader: ClassLoader) {
        if (remove.isNotEmpty()) return
        val pkg = VersionPool.PKG_LAUNCHER
        val profile = VersionPool.query(pkg, VersionPool.readVersion(pkg))
        fun type(name: String) = Class.forName(name, false, loader)
        val flag = java.lang.Boolean.TYPE
        val host = type(RUNNER)
        val runner = host.declaredMethods.singleOrNull {
            it.name == "lambda\$interceptKeyEvent\$1" &&
                !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
                (it.parameterCount == 0 || it.parameterTypes.contentEquals(arrayOf(flag)))
        } ?: return Lg.i(TAG, "unsupported runner major=" + profile.major)
        val legacy = runner.parameterCount == 0
        val threshold = type(FEATURE).getDeclaredMethod("getInterruptThreshold")
        check(threshold.returnType == Float::class.javaPrimitiveType)
        val recent = runCatching {
            val swipe = type(SWIPE)
            swipe.declaredMethods.singleOrNull {
                Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE && if (legacy) {
                    it.name == "notifyInterceptKeyEvent\$lambda\$18" && it.parameterTypes.contentEquals(arrayOf(swipe))
                } else {
                    it.name in setOf("handleInterceptKeyEvent\$lambda\$30", "handleInterceptKeyEvent\$lambda\$38") &&
                        it.parameterTypes.contentEquals(arrayOf(swipe, flag, flag, Float::class.javaObjectType))
                }
            }
        }.getOrNull()

        val routes = Route(api, Host(loader))
        val interrupt = ThreadLocal<Boolean>()
        fun route(method: Method, source: String) {
            runCatching { api.deoptimize(method) }
            val handle = api.hook(method).setExceptionMode(mode).intercept { chain ->
                val owner = if (method === runner) chain.getThisObject() else chain.getArg(0)
                when (routes.press(source, owner)) {
                    Action.APP, Action.IGNORE -> null
                    Action.PASS -> chain.proceed()
                    Action.INTERRUPT -> {
                        interrupt.set(true)
                        try {
                            if (method === runner && !legacy) chain.proceed(arrayOf<Any>(true))
                            else chain.proceed()
                        } finally {
                            interrupt.remove()
                        }
                    }
                }
            }
            remove.add { handle.unhook() }
        }
        try {
            remove.add {
                routes.closed = true
                main.post { routes.reset() }
            }
            val handle = api.hook(threshold).setExceptionMode(mode).intercept { chain ->
                if (interrupt.get() == true) Float.MAX_VALUE else chain.proceed()
            }
            remove.add { handle.unhook() }
            route(runner, "runner")
            if (recent != null) route(recent, "recents")
            bindWindow(api, loader, host, routes)
            VersionPool.notePatch(pkg, "quickBack", runner.name + "/" + recent?.name)
            Lg.i(TAG, "mounted legacy=$legacy recents=" + (recent != null))
        } catch (failure: Throwable) {
            shutdownForHotReload()
            throw failure
        }
    }

    private fun bindWindow(api: XposedInterface, loader: ClassLoader, runner: Class<*>, routes: Route) {
        val launcher = Class.forName("com.android.launcher.Launcher", false, loader)
        val info = Class.forName("com.android.launcher3.model.data.ItemInfo", false, loader)
        val tap = launcher.getDeclaredMethod("startActivitySafely", View::class.java, Intent::class.java, info)
        val dispatch = launcher.getDeclaredMethod("dispatchKeyEvent", KeyEvent::class.java)
        val start = runner.declaredMethods.single {
            it.name == "onAnimationStart" && it.parameterTypes.getOrNull(1)?.componentType?.name == "android.view.RemoteAnimationTarget"
        }
        val target = start.parameterTypes[1].componentType!!
        val taskInfo = target.getField("taskInfo")
        val targetMode = target.getField("mode")
        val end = runner.declaredMethods.single {
            it.name.startsWith("lambda\$onAnimationStart\$") &&
                it.parameterTypes.firstOrNull() == BooleanArray::class.java &&
                it.parameterTypes.getOrNull(1) == start.parameterTypes[1]
        }
        val cancel = runner.getDeclaredMethod("onAnimationCancelled")
        val tapHandle = api.hook(tap).setExceptionMode(mode).intercept { chain ->
            val result = chain.proceed()
            if (result == true && enabled(api)) {
                val intent = chain.getArg(1) as? Intent
                intent?.component?.packageName?.let { routes.begin(it) }
            }
            result
        }
        remove.add { tapHandle.unhook() }
        val beginHandle = api.hook(start).setExceptionMode(mode).intercept { chain ->
            val owner = chain.getThisObject()
            val targets = chain.getArg(1) as? Array<*>
            val opening = targets?.singleOrNull { it != null && targetMode.getInt(it) == 0 }
            val task = opening?.let { taskInfo.get(it) as? ActivityManager.RunningTaskInfo }
            val pkg = task?.topActivity?.packageName
            if (pkg != null && owner != null && enabled(api)) {
                val id = task.taskId
                if (Looper.myLooper() == Looper.getMainLooper()) routes.begin(pkg, id, owner)
                else main.post { routes.begin(pkg, id, owner) }
            }
            chain.proceed()
        }
        remove.add { beginHandle.unhook() }
        for (method in listOf(end, cancel)) {
            val finishHandle = api.hook(method).setExceptionMode(mode).intercept { chain ->
                val result = chain.proceed()
                val owner = chain.getThisObject() ?: return@intercept result
                if (Looper.myLooper() == Looper.getMainLooper()) routes.finish(owner, method === cancel)
                else main.post { routes.finish(owner, method === cancel) }
                result
            }
            remove.add { finishHandle.unhook() }
        }
        val window = api.hook(dispatch).setExceptionMode(mode).intercept { chain ->
            val event = chain.getArg(0) as? KeyEvent
            if (event == null || event.keyCode != KeyEvent.KEYCODE_BACK || event.action != KeyEvent.ACTION_UP ||
                event.isCanceled || event.repeatCount != 0) return@intercept chain.proceed()
            when (routes.press("window", null, event.downTime)) {
                Action.APP, Action.IGNORE -> true
                Action.INTERRUPT -> if (routes.host.interrupt()) true else chain.proceed()
                Action.PASS -> chain.proceed()
            }
        }
        remove.add { window.unhook() }
    }


    private class Transition(val task: Int, val top: android.content.ComponentName, val token: Any) {
        val scope = QuickBackScope()
        val opened = SystemClock.uptimeMillis()
        var pending: (() -> Unit)? = null
        @Volatile var finished = false
    }

    @Synchronized
    fun installSystemUi(api: XposedInterface, classLoader: ClassLoader) {
        if (remove.isNotEmpty()) return
        val pkg = VersionPool.PKG_SYSTEMUI
        val profile = VersionPool.query(pkg, VersionPool.readVersion(pkg))
        fun type(name: String) = Class.forName(name, false, classLoader)
        val transitions = type("com.android.wm.shell.transition.Transitions")
        val info = type("android.window.TransitionInfo")
        val change = type("android.window.TransitionInfo\$Change")
        val ready = transitions.getDeclaredMethod("onTransitionReady", android.os.IBinder::class.java, info,
            android.view.SurfaceControl.Transaction::class.java, android.view.SurfaceControl.Transaction::class.java)
        val finish = transitions.getDeclaredMethod("onFinish", android.os.IBinder::class.java,
            type("android.window.WindowContainerTransaction"))
        val getType = info.getMethod("getType")
        val getChanges = info.getMethod("getChanges")
        val getTask = change.getMethod("getTaskInfo")
        val getMode = change.getMethod("getMode")
        val taskClass = ActivityManager.RunningTaskInfo::class.java
        val windowingMode = taskClass.getMethod("getWindowingMode")
        val display = taskClass.getField("displayId")
        val back = type("com.android.wm.shell.back.BackAnimationController")
        val inject = back.getDeclaredMethod("injectBackKey").apply { isAccessible = true }
        val navigation = back.getDeclaredField("mBackNavigationInfo").apply { isAccessible = true }
        val current = java.util.concurrent.atomic.AtomicReference<Transition?>()
        val replay = ThreadLocal<Boolean>()

        // 只匹配桌面离场且唯一全屏应用进入主屏的转场。
        fun opening(token: Any, value: Any): Transition? {
            val kind = getType.invoke(value) as Int
            if (kind != 1 && kind != 3) return null
            var home = false
            var app: ActivityManager.RunningTaskInfo? = null
            for (c in getChanges.invoke(value) as List<*>) {
                val task = getTask.invoke(c) as? ActivityManager.RunningTaskInfo ?: continue
                if (display.getInt(task) != 0) return null
                when (getMode.invoke(c) as Int) {
                    1, 3 -> {
                        if (app != null || windowingMode.invoke(task) != 1) return null
                        app = task
                    }
                    2, 4 -> if (task.topActivity?.packageName == VersionPool.PKG_LAUNCHER ||
                        task.baseActivity?.packageName == VersionPool.PKG_LAUNCHER) home = true
                }
            }
            val target = app ?: return null
            val top = target.topActivity ?: return null
            if (!home || top.packageName == VersionPool.PKG_LAUNCHER || top.packageName == pkg) return null
            return Transition(target.taskId, top, token)
        }

        @Suppress("DEPRECATION")
        fun allowed(state: Transition, verifyTarget: Boolean): Boolean {
            if (SystemClock.uptimeMillis() - state.opened > 1600 || !enabled(api)) return false
            val ctx = Lg.processContext() ?: return false
            if (!interactive(ctx)) return false
            if (!verifyTarget) return true
            val task = ctx.getSystemService(ActivityManager::class.java)?.getRunningTasks(1)?.firstOrNull() ?: return false
            return task.taskId == state.task && task.topActivity == state.top && display.getInt(task) == 0
        }

        fun hold(state: Transition, from: String, send: () -> Unit): Boolean {
            val handler = Handler(Looper.myLooper() ?: return false)
            if (!allowed(state, false)) return false
            synchronized(state) {
                if (state.finished || state !== current.get()) return false
                val action = state.scope.press(SystemClock.uptimeMillis())
                Lg.i(TAG, "route=$from decision=$action")
                when (action) {
                    Action.IGNORE -> return true
                    Action.PASS -> return false
                    Action.INTERRUPT -> {
                        state.pending = null
                        // 二次返回直接交给系统打开桌面，避免桌面代理重新按首次计数。
                        if (!allowed(state, true) || !current.compareAndSet(state, null)) return true
                        val context = Lg.processContext() ?: return false
                        return runCatching {
                            context.startActivity(Intent(Intent.ACTION_MAIN)
                                .addCategory(Intent.CATEGORY_HOME)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            Lg.i(TAG, "route=$from action=home")
                            true
                        }.getOrElse {
                            Lg.w(TAG, "home failed", it)
                            false
                        }
                    }
                    Action.APP -> {
                        state.pending = {
                            handler.postDelayed({
                                runCatching {
                                    if (allowed(state, true) && current.get() === state && state.scope.claim()) {
                                        replay.set(true)
                                        try { send() } finally { replay.remove() }
                                        Lg.i(TAG, "route=$from action=app")
                                    } else Lg.i(TAG, "route=$from action=drop-target-changed")
                                }.onFailure { Lg.w(TAG, "dispatch failed", it) }
                                current.compareAndSet(state, null)
                            }, 48L)
                        }
                        return true
                    }
                }
            }
        }

        fun complete(state: Transition) {
            synchronized(state) {
                if (state.finished || state !== current.get()) return
                state.finished = true
                state.scope.finish()
                val send = state.pending
                state.pending = null
                if (send == null) current.compareAndSet(state, null) else send()
            }
        }

        try {
            remove.add { current.set(null) }
            val begin = api.hook(ready).setExceptionMode(mode).intercept { chain ->
                val token = chain.getArg(0)
                val value = chain.getArg(1)
                if (token != null && value != null) {
                    val state = if (enabled(api)) opening(token, value) else null
                    current.set(state)
                    if (state != null) {
                        Lg.i(TAG, "route=shell opening")
                        main.postDelayed({ complete(state) }, 1200L)
                    }
                }
                chain.proceed()
            }
            remove.add { begin.unhook() }
            val end = api.hook(finish).setExceptionMode(mode).intercept { chain ->
                val state = current.get()
                val result = chain.proceed()
                if (state != null && state.token === chain.getArg(0)) complete(state)
                result
            }
            remove.add { end.unhook() }
            val handle = api.hook(inject).setExceptionMode(mode).intercept { chain ->
                val state = current.get()
                val owner = chain.getThisObject()
                if (state != null && owner != null && replay.get() != true && navigation.get(owner) == null &&
                    hold(state, "edge") { inject.invoke(owner) }) null else chain.proceed()
            }
            remove.add { handle.unhook() }
            runCatching {
                val button = runCatching { type("com.android.systemui.navigationbar.views.buttons.KeyButtonView") }
                    .getOrElse { type("com.android.systemui.navigationbar.buttons.KeyButtonView") }
                val code = button.getDeclaredField("mCode").apply { isAccessible = true }
                val send = button.getDeclaredMethod("sendEvent", Integer.TYPE, Integer.TYPE, java.lang.Long.TYPE)
                    .apply { isAccessible = true }
                val pressed = java.util.WeakHashMap<Any, Transition>()
                val key = api.hook(send).setExceptionMode(mode).intercept { chain ->
                    val owner = chain.getThisObject() ?: return@intercept chain.proceed()
                    if (replay.get() == true || code.getInt(owner) != KeyEvent.KEYCODE_BACK) return@intercept chain.proceed()
                    val flags = chain.getArg(1) as Int
                    if (chain.getArg(0) == KeyEvent.ACTION_DOWN) {
                        val state = current.get()
                        pressed.remove(owner)
                        if (state == null || state.finished || flags != 0 || !allowed(state, false)) {
                            return@intercept chain.proceed()
                        }
                        pressed[owner] = state
                        return@intercept null
                    }
                    val state = pressed.remove(owner) ?: return@intercept chain.proceed()
                    if (flags and KeyEvent.FLAG_CANCELED != 0) return@intercept null
                    fun dispatch() {
                        send.invoke(owner, 0, 0, SystemClock.uptimeMillis())
                        send.invoke(owner, 1, flags, SystemClock.uptimeMillis())
                    }
                    if (!hold(state, "button", ::dispatch) && allowed(state, true) &&
                        (current.get() === state || (state.finished && current.get() == null))) {
                        replay.set(true)
                        try { dispatch() } finally { replay.remove() }
                    }
                    null
                }
                remove.add { key.unhook() }
            }.onFailure { Lg.w(TAG, "button unavailable", it) }
            VersionPool.notePatch(pkg, "quickBack", "Transitions/injectBackKey")
            Lg.i(TAG, "mounted shell major=" + profile.major)
        } catch (failure: Throwable) {
            shutdownForHotReload()
            throw failure
        }
    }

}
