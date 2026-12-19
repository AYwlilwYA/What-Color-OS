package com.coloros16.liquidglass.hook

import android.os.Looper
import com.coloros16.liquidglass.engine.IosShadeDesktopPolicy
import com.coloros16.liquidglass.engine.IosShadeDesktopPolicy.Action
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Method

internal object IosShadeDesktop {
    private const val TAG = "LgIosShade"
    private const val PATCH = "iosShade.iconZoomProxy"
    private var session: Session? = null

    private class Session(val method: Method) {
        val policy = IosShadeDesktopPolicy()
        var target: WeakReference<Any>? = null
        var resuming = false

        fun release(resume: Boolean) {
            val proxy = target?.get()
            target = null
            val value = policy.release(resume) ?: return
            if (proxy == null) return
            resuming = true
            try {
                method.invoke(proxy, value)
            } catch (error: Throwable) {
                Lg.w(TAG, "desktop resume failed ${error.javaClass.simpleName}")
            } finally {
                resuming = false
            }
        }
    }

    fun release(resume: Boolean = false) {
        session?.release(resume)
    }

    fun install(api: XposedInterface, loader: ClassLoader, shade: () -> Boolean): () -> Unit {
        try {
            // 从通知深度控制器实际持有的服务解析桌面代理接口。
            val depth = Class.forName("com.oplus.systemui.statusbar.NotificationShadeDepthControllerExImp", false, loader)
            val service = depth.getDeclaredField("overviewProxyService").type
            val contract = service.getMethod("getProxy").returnType
            val proxy = Class.forName(contract.name + "\$Stub\$Proxy", false, loader)
            val method = proxy.getDeclaredMethod("iconPaperZoomOut", java.lang.Float.TYPE).apply { isAccessible = true }
            val current = Session(method)
            val handle = api.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (session !== current || Looper.myLooper() != Looper.getMainLooper() || current.resuming)
                        return@intercept chain.proceed()
                    val owner = chain.thisObject ?: return@intercept chain.proceed()
                    val value = chain.getArg(0) as? Float ?: return@intercept chain.proceed()
                    when (current.policy.next(shade(), value, current.target?.get() === owner)) {
                        Action.PASS -> {
                            current.target = null
                            chain.proceed()
                        }
                        Action.RESET -> {
                            current.target = WeakReference(owner)
                            Lg.i(TAG, "desktop icon zoom suppressed")
                            chain.proceed(arrayOf<Any?>(0f))
                        }
                        Action.SKIP -> null
                    }
                }
            session = current
            VersionPool.notePatch(VersionPool.PKG_SYSTEMUI, PATCH, contract.simpleName)
            Lg.i(TAG, "desktop mounted ${contract.simpleName}")
            return {
                if (session === current) {
                    session = null
                    current.release(false)
                    VersionPool.notePatch(VersionPool.PKG_SYSTEMUI, PATCH, null)
                }
                handle.unhook()
            }
        } catch (error: Throwable) {
            Lg.w(TAG, "desktop hook unavailable ${error.javaClass.simpleName}")
            return {}
        }
    }
}
