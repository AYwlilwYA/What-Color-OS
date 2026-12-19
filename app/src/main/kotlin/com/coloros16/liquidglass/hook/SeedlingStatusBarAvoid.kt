package com.coloros16.liquidglass.hook

import android.graphics.Rect
import android.os.SystemClock
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.util.concurrent.atomic.AtomicLong

/**
 * 状态栏图标避让：接管开时把宿主「隐藏区域」替换成我们岛的实际矩形，
 * 状态栏图标据此主动挤开（原生 placeholder 同款机制），而不是我们躲图标。
 *
 * 两条通道，互补：
 * 1. 方法级替换：原插件发 placeholder_width → 宿主 setHiddenIconAreas 时换成我们的矩形，
 *    防止原生值覆盖（原插件按被抑制的原岛几何计算，位置/宽度不一定与我们一致）。
 * 2. 主动推送：岛几何目标变化 / 撤窗 / 隐待机时直接调一次，原插件静默时也能生效。
 * 接管关或无岛时原样放行/清空。无轮询：全部挂在几何变化与原生事件上。
 */
object SeedlingStatusBarAvoid {

    private const val TAG = "LiquidGlass"
    private const val CLASS_DISPATCHER = "com.oplus.systemui.statusbar.seeding.HiddenIconDispatcherImpl"
    private const val CLASS_LOCATION = "com.android.systemui.statusbar.phone.StatusBarLocation"
    private const val METHOD = "setHiddenIconAreas"
    private const val LOG_THROTTLE_MS = 1000L

    /** 岛当前占据的矩形（屏幕坐标）；null=不占位。由岛窗口提供，调用时刻惰性读取。 */
    @Volatile
    var occupyRectProvider: (() -> Rect?)? = null

    @Volatile
    private var mounted = false

    @Volatile
    private var dispatcher: Any? = null

    @Volatile
    private var homeLocation: Any? = null

    @Volatile
    private var methodRef: java.lang.reflect.Method? = null

    private val lastLogAt = AtomicLong(0L)
    private val lastSkipLogAt = AtomicLong(0L)
    private val lastQueryLogAt = AtomicLong(0L)

    fun install(api: XposedInterface, classLoader: ClassLoader) {
        if (mounted) return
        Lg.i(TAG, "seedling-sbavoid: install begin")
        try {
            val cls = Class.forName(CLASS_DISPATCHER, false, classLoader)
            val locCls = Class.forName(CLASS_LOCATION, false, classLoader)
            val home = locCls.getField("HOME").get(null)
            val setMethod = cls.getMethod(METHOD, locCls, java.util.List::class.java)
            homeLocation = home
            methodRef = setMethod

            hookConstructor(api, cls)
            api.hook(setMethod)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    try {
                        val self = chain.getThisObject()
                        if (self != null) dispatcher = self
                    } catch (_: Throwable) {
                    }
                    if (!SeedlingTakeoverHook.takeoverEnabled()) return@intercept chain.proceed()
                    try {
                        val rect = occupiedRect()
                        val args = chain.getArgs().toTypedArray()
                        args[1] = arrayListOf(rect ?: Rect())
                        logThrottled(rect)
                        chain.proceed(args)
                    } catch (t: Throwable) {
                        Lg.w(TAG, "seedling-sbavoid: replace failed (${t.message}), pass through")
                        chain.proceed()
                    }
                }
            mountQueryChannel(api, cls, locCls)
            mounted = true
            Lg.i(TAG, "seedling-sbavoid: mounted $CLASS_DISPATCHER#$METHOD")
        } catch (t: Throwable) {
            Lg.w(TAG, "seedling-sbavoid: unavailable (${t.javaClass.simpleName}), status icons keep native placement")
        }
    }

    /**
     * 查询侧注入：状态栏布局每次问「哪些区域要隐藏」时直接回我们的矩形。
     * 不依赖 dispatcher 实例（实例可能早于 hook 创建，构造捕获会落空）。
     */
    private fun mountQueryChannel(api: XposedInterface, cls: Class<*>, locCls: Class<*>) {
        try {
            val getMethod = cls.getMethod("getHiddenAreas", locCls)
            api.hook(getMethod)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    try {
                        chain.getThisObject()?.let { if (dispatcher == null) dispatcher = it }
                    } catch (_: Throwable) {
                    }
                    if (!SeedlingTakeoverHook.takeoverEnabled()) return@intercept chain.proceed()
                    val rect = occupiedRect() ?: return@intercept chain.proceed()
                    val baseRaw = chain.proceed()
                    val base = baseRaw as? List<*> ?: return@intercept baseRaw
                    try {
                        val out = ArrayList<Rect>(base.size + 1)
                        var replaced = false
                        for (item in base) {
                            val r = item as? Rect
                            val ours = r != null && r.left < rect.right && r.right > rect.left &&
                                r.top <= 8 && r.bottom > 0
                            if (ours && !replaced) {
                                out.add(rect)
                                replaced = true
                            } else if (!ours && r != null) {
                                out.add(r)
                            }
                        }
                        if (!replaced) out.add(rect)
                        logQuery(rect)
                        out
                    } catch (t: Throwable) {
                        Lg.w(TAG, "seedling-sbavoid: query replace failed (${t.message}), pass through")
                        baseRaw
                    }
                }
            Lg.i(TAG, "seedling-sbavoid: query channel mounted getHiddenAreas")
        } catch (t: Throwable) {
            Lg.w(TAG, "seedling-sbavoid: query channel unavailable (${t.javaClass.simpleName})")
        }
    }

    private fun logQuery(rect: Rect) {
        val now = SystemClock.uptimeMillis()
        val last = lastQueryLogAt.get()
        if (now - last < LOG_THROTTLE_MS) return
        if (lastQueryLogAt.compareAndSet(last, now)) {
            Lg.i(TAG, "seedling-sbavoid: query yield rect=$rect")
        }
    }

    /** 捕获 dispatcher 实例，供主动推送直接调用。 */
    private fun hookConstructor(api: XposedInterface, cls: Class<*>) {
        for (ctor in cls.declaredConstructors) {
            try {
                api.hook(ctor)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val result = chain.proceed()
                        try {
                            val self = chain.getThisObject()
                            if (self != null) dispatcher = self
                        } catch (_: Throwable) {
                        }
                        result
                    }
            } catch (_: Throwable) {
            }
        }
    }

    /** 岛几何目标变化或候选池变化时主动推一次；无实例时记录原因（等原生事件补位）。 */
    fun pushOccupy() {
        if (SeedlingIslandWindow.systemOwnsIsland) return
        if (!mounted) return logSkip("not-mounted")
        if (!SeedlingTakeoverHook.takeoverEnabled()) return logSkip("takeover-off")
        val d = dispatcher ?: return logSkip("no-dispatcher")
        val m = methodRef ?: return logSkip("no-method")
        val loc = homeLocation ?: return logSkip("no-location")
        try {
            val rect = occupiedRect()
            m.invoke(d, loc, arrayListOf(rect ?: Rect()))
            logThrottled(rect)
        } catch (t: Throwable) {
            Lg.w(TAG, "seedling-sbavoid: push failed (${t.message})")
        }
    }

    private fun logSkip(reason: String) {
        val now = SystemClock.uptimeMillis()
        val last = lastSkipLogAt.get()
        if (now - last < LOG_THROTTLE_MS) return
        if (lastSkipLogAt.compareAndSet(last, now)) {
            Lg.i(TAG, "seedling-sbavoid: push skipped ($reason)")
        }
    }

    /** 接管开且岛确实占位时返回矩形。 */
    private fun occupiedRect(): Rect? {
        val r = occupyRectProvider?.invoke() ?: return null
        return if (r.width() > 0) r else null
    }

    private fun logThrottled(r: Rect?) {
        val now = SystemClock.uptimeMillis()
        val last = lastLogAt.get()
        if (now - last < LOG_THROTTLE_MS) return
        if (lastLogAt.compareAndSet(last, now)) {
            Lg.i(TAG, "seedling-sbavoid: occupy rect=${r ?: "none"} status-icons yield")
        }
    }

    fun shutdown() {
        mounted = false
        dispatcher = null
        homeLocation = null
        methodRef = null
        occupyRectProvider = null
    }
}
