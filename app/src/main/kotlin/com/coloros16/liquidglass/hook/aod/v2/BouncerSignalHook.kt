package com.coloros16.liquidglass.hook.aod.v2

import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode

/**
 * 安全输入信号：主 bouncer 显隐直接喂给 V2 薄信号层。
 *
 * 先挂数据仓库的 `setPrimaryShow(boolean)`（状态唯一入口），取不到再挂交互器 show/hide；
 * 全链 fail-open，任一档命中即可。
 */
object BouncerSignalHook {

    private const val TAG = "LgStageV2"
    private const val CLASS_REPO = "com.android.systemui.bouncer.data.repository.KeyguardBouncerRepositoryImpl"
    private const val METHOD_REPO_SHOW = "setPrimaryShow"
    private const val CLASS_INTERACTOR = "com.android.systemui.bouncer.domain.interactor.PrimaryBouncerInteractor"
    private const val METHOD_SHOW = "show"
    private const val METHOD_HIDE = "hide"

    @Volatile private var installed = false

    fun install(api: XposedInterface, classLoader: ClassLoader) {
        if (installed) {
            Lg.i(TAG, "v2-bouncer 已装载，跳过")
            return
        }
        val repo = mountRepo(api, classLoader)
        val interactor = if (repo) 0 else mountInteractor(api, classLoader)
        installed = repo || interactor > 0
        Lg.i(TAG, "v2-bouncer install repo=$repo interactor=$interactor installed=$installed")
    }

    private fun mountRepo(api: XposedInterface, classLoader: ClassLoader): Boolean {
        val cls = try {
            Class.forName(CLASS_REPO, false, classLoader)
        } catch (t: Throwable) {
            Lg.i(TAG, "v2-bouncer repo-miss ${t.javaClass.simpleName}: ${t.message}")
            return false
        }
        val method = try {
            cls.getDeclaredMethod(METHOD_REPO_SHOW, Boolean::class.javaPrimitiveType!!)
        } catch (t: Throwable) {
            Lg.i(TAG, "v2-bouncer repo-method-miss ${t.javaClass.simpleName}")
            return false
        }
        return try {
            api.hook(method).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed()
                try {
                    (chain.args.getOrNull(0) as? Boolean)?.let { TransitionSignalBus.onBouncer(it) }
                } catch (t: Throwable) {
                    Lg.e(TAG, "v2-bouncer repo-cb-err ${t.javaClass.simpleName}: ${t.message}", t)
                }
                result
            }
            Lg.i(TAG, "v2-bouncer mount $CLASS_REPO#$METHOD_REPO_SHOW")
            true
        } catch (t: Throwable) {
            Lg.e(TAG, "v2-bouncer repo-mount-fail ${t.javaClass.simpleName}: ${t.message}", t)
            false
        }
    }

    private fun mountInteractor(api: XposedInterface, classLoader: ClassLoader): Int {
        val cls = try {
            Class.forName(CLASS_INTERACTOR, false, classLoader)
        } catch (t: Throwable) {
            Lg.i(TAG, "v2-bouncer interactor-miss ${t.javaClass.simpleName}: ${t.message}")
            return 0
        }
        var hits = 0
        val showMethod = try {
            cls.getDeclaredMethod(METHOD_SHOW, Boolean::class.javaPrimitiveType!!, String::class.java)
        } catch (t: Throwable) {
            null
        }
        if (showMethod != null) {
            val ok = try {
                api.hook(showMethod).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                    val result = chain.proceed()
                    try {
                        if (result == true) TransitionSignalBus.onBouncer(true)
                    } catch (t: Throwable) {
                        Lg.e(TAG, "v2-bouncer show-cb-err ${t.javaClass.simpleName}: ${t.message}", t)
                    }
                    result
                }
                true
            } catch (t: Throwable) {
                Lg.e(TAG, "v2-bouncer show-mount-fail ${t.javaClass.simpleName}: ${t.message}", t)
                false
            }
            if (ok) hits++
        }
        val hideMethod = try {
            cls.getDeclaredMethod(METHOD_HIDE)
        } catch (t: Throwable) {
            null
        }
        if (hideMethod != null) {
            val ok = try {
                api.hook(hideMethod).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                    val result = chain.proceed()
                    try {
                        TransitionSignalBus.onBouncer(false)
                    } catch (t: Throwable) {
                        Lg.e(TAG, "v2-bouncer hide-cb-err ${t.javaClass.simpleName}: ${t.message}", t)
                    }
                    result
                }
                true
            } catch (t: Throwable) {
                Lg.e(TAG, "v2-bouncer hide-mount-fail ${t.javaClass.simpleName}: ${t.message}", t)
                false
            }
            if (ok) hits++
        }
        if (hits > 0) Lg.i(TAG, "v2-bouncer mount $CLASS_INTERACTOR show/hide hits=$hits")
        return hits
    }
}
