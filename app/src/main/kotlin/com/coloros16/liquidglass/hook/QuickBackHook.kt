package com.coloros16.liquidglass.hook

import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.QuickBackScope
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.lang.reflect.Modifier

// 只在桌面决定如何处理本次返回时选择原厂应用分支。
internal object QuickBackHook {
    private const val TAG = "LgQuickBack"
    private const val RUNNER = "com.android.launcher3.LauncherAnimationRunner"
    private const val SWIPE = "com.oplus.quickstep.gesture.OplusBaseSwipeUpHandler"
    private const val FEATURE = "com.oplus.quickstep.utils.AnimationFeatureHelper"
    private val scope = QuickBackScope()
    private val remove = mutableListOf<() -> Unit>()

    @Synchronized
    fun shutdownForHotReload() {
        remove.asReversed().forEach { runCatching { it() } }
        remove.clear()
    }

    private fun enabled(api: XposedInterface) = runCatching {
        val prefs = Prefs.read(api)
        prefs.getBoolean(Prefs.KEY_MASTER, false) && prefs.getBoolean(Prefs.KEY_QUICK_BACK, false)
    }.getOrDefault(false)

    @Synchronized
    fun install(api: XposedInterface, loader: ClassLoader) {
        if (remove.isNotEmpty()) return
        val pkg = VersionPool.PKG_LAUNCHER
        val profile = VersionPool.query(pkg, VersionPool.readVersion(pkg))
        fun type(name: String) = Class.forName(name, false, loader)
        val flag = Boolean::class.javaPrimitiveType!!
        val host = type(RUNNER)
        val runner = host.declaredMethods.singleOrNull {
            it.name == "lambda\$interceptKeyEvent\$1" &&
                !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
                (it.parameterCount == 0 || it.parameterTypes.contentEquals(arrayOf(flag)))
        } ?: return Lg.i(TAG, "unsupported runner major=${profile.major}")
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

        fun route(method: Method, from: String) {
            // 只让返回分支重新读取阈值，避免沿用编译时内联的字段。
            runCatching { api.deoptimize(method) }
                .onFailure { Lg.w(TAG, "route=$from deopt unavailable", it) }
            val handle = api.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (!enabled(api)) return@intercept chain.proceed()
                    scope.dispatch(from) {
                        if (method === runner && !legacy && chain.getArg(0) == true) {
                            val args = chain.getArgs().toTypedArray()
                            args[0] = false
                            chain.proceed(args)
                        } else chain.proceed()
                    }
                }
            remove.add { handle.unhook() }
        }
        try {
            val handle = api.hook(threshold).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val route = scope.current() ?: return@intercept chain.proceed()
                    Lg.i(TAG, "route=$route action=app")
                    QuickBackScope.APP_THRESHOLD
                }
            remove.add { handle.unhook() }
            route(runner, "runner")
            if (recent != null) route(recent, "recents")
            VersionPool.notePatch(pkg, "quickBack", "${runner.name}/${recent?.name}")
            Lg.i(TAG, "mounted legacy=$legacy recents=${recent != null}")
        } catch (failure: Throwable) {
            shutdownForHotReload()
            throw failure
        }
    }
}
