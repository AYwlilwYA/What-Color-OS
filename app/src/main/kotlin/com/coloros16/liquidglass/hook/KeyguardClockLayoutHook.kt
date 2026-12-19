package com.coloros16.liquidglass.hook

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import com.coloros16.liquidglass.engine.ClockLayoutBridge
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

/**
 * 让自绘时钟的真实几何参与原生锁屏布局。
 *
 * 控制源（依赖图见 `doc/investigations/2026-12-05-原生锁屏布局依赖图.md`）：
 * - C16：`KeyguardStyleClockControllerImpl.getStyleClockBottomPositionForNotification()` 是通知避让的唯一几何来源；
 *   用自绘钟屏幕底边 + 原生边距替换返回值，bypass / 分屏分支不经过该方法。
 * - C15：`KeyguardClockPositionAlgorithm.run(Result)` 输出两个 padding，`getLockscreenNotifPadding(top)`
 *   另供通知可用高度；两处一起改，bypass / 分屏原值透传。
 *
 * 锁屏目标底边发生变化后请求一次原生排版。
 */
object KeyguardClockLayoutHook {

    private const val TAG = "LgClockLayout"
    private const val THROTTLE_MS = 2000L

    private const val CLASS_STYLE_CLOCK =
        "com.oplus.systemui.keyguard.clockstyle.KeyguardStyleClockControllerImpl"
    private const val METHOD_CLOCK_BOTTOM = "getStyleClockBottomPositionForNotification"

    private const val CLASS_C15_ALGORITHM =
        "com.android.systemui.statusbar.phone.KeyguardClockPositionAlgorithm"
    private const val CLASS_C15_RESULT =
        "com.android.systemui.statusbar.phone.KeyguardClockPositionAlgorithm\$Result"
    private const val METHOD_RUN = "run"
    private const val METHOD_NOTIF_PADDING = "getLockscreenNotifPadding"

    private const val FIELD_BYPASS = "mBypassEnabled"
    private const val FIELD_SPLIT = "mIsSplitShade"
    private const val FIELD_STATUS_HEIGHT = "mKeyguardStatusHeight"
    private const val FIELD_CLOCK_TOP = "clockTop"
    private const val FIELD_CLOCK_HEIGHT = "clockHeight"
    private const val FIELD_CONTEXT = "context"
    private const val FIELD_THEME = "oplusKeyguardStyleTheme"
    private const val FIELD_WALLPAPER_CONTROLLER = "oplusLockScreenWallpaperController"

    private const val RES_BOTTOM_MARGIN = "keyguard_status_view_bottom_margin"
    private const val RES_BOTTOM_MARGIN_THIRD = "keyguard_status_view_bottom_margin_third_theme"

    private val throttleAt = ConcurrentHashMap<String, Long>()
    private val fields = ConcurrentHashMap<String, Field?>()
    private val resIds = ConcurrentHashMap<String, Int>()

    @Volatile
    private var installed = false

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var panel = WeakReference<Any>(null)
    private var position: Method? = null
    private var pending = false
    private var owner = WeakReference<View>(null)

    fun install(api: XposedInterface, classLoader: ClassLoader) {
        if (installed) return
        val c16 = installC16(api, classLoader)
        val c15 = installC15(api, classLoader)
        if (c16 || c15) {
            installed = true
            ClockLayoutBridge.setConsumerAvailable(true)
            observePanel(api, classLoader)
            Lg.i(TAG, "keyguard-clock-layout 已挂载 c16=$c16 c15=$c15")
        } else {
            Lg.i(TAG, "keyguard-clock-layout 未挂载（两档入口均不匹配）")
        }
    }

    // 记录系统通知面板实例供时钟几何变动时重排
    private fun observePanel(api: XposedInterface, classLoader: ClassLoader) {
        runCatching {
            val cls = Class.forName("com.android.systemui.shade.NotificationPanelViewController", false, classLoader)
            val method = cls.getDeclaredMethod("positionClockAndNotifications", Boolean::class.javaPrimitiveType)
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val current = chain.getThisObject()
                    if (current != null && panel.get() !== current) panel = WeakReference(current)
                    chain.proceed()
                }
            position = method
        }.onFailure { logThrottled("clock-layout-unavailable", it.javaClass.simpleName) }
    }

    // 同一帧的旧层退出和新层接管只请求一次布局
    fun waitingForLayout(): Boolean = pending

    fun requestLayout(view: View?) {
        if (!installed) return
        owner = WeakReference<View>(view)
        if (pending || position == null || panel.get() == null) return
        pending = true
        main.post {
            pending = false
            val current = panel.get()
            val method = position
            runCatching {
                if (current != null && method != null) method.invoke(current, false)
                logThrottled("clock-layout-refresh", "bottom=${ClockLayoutBridge.bottomPx()} following=${ClockLayoutBridge.isLayoutFollowing()}")
            }.onFailure { logThrottled("clock-layout-unavailable", it.javaClass.simpleName) }
            if (!ClockLayoutBridge.isLayoutFollowing()) owner.get()?.postInvalidateOnAnimation()
        }
    }

    // 首次采用新底边后允许时钟回到编辑位置
    private fun consumed() {
        if (ClockLayoutBridge.isLayoutFollowing()) return
        ClockLayoutBridge.markConsumed()
        owner.get()?.postInvalidateOnAnimation()
    }

    private fun installC16(api: XposedInterface, classLoader: ClassLoader): Boolean {
        return try {
            val cls = Class.forName(CLASS_STYLE_CLOCK, false, classLoader)
            val method = cls.getDeclaredMethod(METHOD_CLOCK_BOTTOM)
            api.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val original = chain.proceed() as Int
                    if (!ClockLayoutBridge.isActive() || !ClockLayoutBridge.isLockFace()) {
                        return@intercept original
                    }
                    val self = chain.getThisObject()
                    runCatching { c16Bottom(self, original) }.getOrNull() ?: original
                }
            true
        } catch (t: Throwable) {
            Lg.i(TAG, "c16 入口缺失 ${t.javaClass.simpleName}")
            false
        }
    }

    private fun installC15(api: XposedInterface, classLoader: ClassLoader): Boolean {
        return try {
            val cls = Class.forName(CLASS_C15_ALGORITHM, false, classLoader)
            if (fieldOf(cls, FIELD_STATUS_HEIGHT) == null) {
                Lg.i(TAG, "c15 入口缺失（无 $FIELD_STATUS_HEIGHT）")
                return false
            }
            val resultCls = Class.forName(CLASS_C15_RESULT, false, classLoader)
            val run = cls.getDeclaredMethod(METHOD_RUN, resultCls)
            val notifPadding =
                cls.getDeclaredMethod(METHOD_NOTIF_PADDING, Float::class.javaPrimitiveType)
            api.hook(run)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    runCatching {
                        adjustC15Result(chain.getThisObject(), chain.args.getOrNull(0))
                    }
                    result
                }
            api.hook(notifPadding)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val original = chain.proceed() as Float
                    if (!ClockLayoutBridge.isActive() || !ClockLayoutBridge.isLockFace()) {
                        return@intercept original
                    }
                    runCatching { c15NotifPadding(chain.getThisObject(), chain.args.getOrNull(0), original) }
                        .getOrDefault(original)
                }
            true
        } catch (t: Throwable) {
            Lg.i(TAG, "c15 入口缺失 ${t.javaClass.simpleName}")
            false
        }
    }

    /** C16：自绘钟底边 + 原生边距；边距按原生分支取（third-theme 用专属 dimen）。 */
    private fun c16Bottom(controller: Any, original: Int): Int? {
        val bottom = ClockLayoutBridge.bottomPx()
        if (bottom <= 0f) return null
        val ctx = fieldOf(controller.javaClass, FIELD_CONTEXT)?.get(controller) as? Context ?: return null
        val margin = if (wallpaperTypeOf(controller) == 2) {
            dimenPx(ctx, RES_BOTTOM_MARGIN_THIRD) ?: return null
        } else {
            val top = (fieldOf(controller.javaClass, FIELD_CLOCK_TOP)?.get(controller) as? Int) ?: return null
            val declaredHeight =
                (fieldOf(controller.javaClass, FIELD_CLOCK_HEIGHT)?.get(controller) as? Int) ?: 0
            val height = if (declaredHeight != 0) declaredHeight else pluginClockHeight(controller) ?: return null
            original - (top + height)
        }
        if (margin < 0) return null
        val value = (bottom + margin).toInt()
        consumed()
        logThrottled(
            "clock-layout-c16",
            "bottom=${bottom.toInt()} margin=$margin value=$value original=$original",
        )
        return value
    }

    /** C15：按 expanded 的差值同时修正两个 padding，保留展开差与工坊动画偏移。 */
    private fun adjustC15Result(algorithm: Any, result: Any?) {
        if (result == null) return
        val bottom = ClockLayoutBridge.bottomPx()
        if (bottom <= 0f || !ClockLayoutBridge.isLockFace()) return
        if (boolField(algorithm, FIELD_BYPASS) || boolField(algorithm, FIELD_SPLIT)) return
        val resultCls = result.javaClass
        val expandedField = fieldOf(resultCls, "stackScrollerPaddingExpanded") ?: return
        val staticField = fieldOf(resultCls, "stackScrollerPadding") ?: return
        val expanded = expandedField.get(result) as? Int ?: return
        if (expanded <= 0) return
        val static = staticField.get(result) as? Int ?: return
        val value = bottom.toInt()
        val delta = value - expanded
        staticField.set(result, static + delta)
        expandedField.set(result, value)
        consumed()
        logThrottled(
            "clock-layout-c15-run",
            "bottom=$value expanded=$expanded delta=$delta static=${static + delta}",
        )
    }

    /** C15：默认分支返回自绘钟底边的绝对位置（原生同分支同样不减 top）。 */
    private fun c15NotifPadding(algorithm: Any, topArg: Any?, original: Float): Float {
        val bottom = ClockLayoutBridge.bottomPx()
        if (bottom <= 0f) return original
        if (boolField(algorithm, FIELD_BYPASS) || boolField(algorithm, FIELD_SPLIT)) return original
        val top = (topArg as? Float) ?: return original
        logThrottled(
            "clock-layout-c15-notif",
            "bottom=${bottom.toInt()} top=${top.toInt()} original=${original.toInt()}",
        )
        return bottom
    }

    private fun wallpaperTypeOf(controller: Any): Int {
        val lazy = fieldOf(controller.javaClass, FIELD_WALLPAPER_CONTROLLER)?.get(controller) ?: return -1
        val wallController = invokeNoArg(lazy, "get") ?: return -1
        return (invokeNoArg(wallController, "getWallpaperType") as? Int) ?: -1
    }

    private fun pluginClockHeight(controller: Any): Int? {
        val theme = fieldOf(controller.javaClass, FIELD_THEME)?.get(controller) ?: return null
        val view = invokeWithInt(theme, "getView", 1) as? View ?: return null
        val height = view.height
        return if (height > 0) height else null
    }

    private fun dimenPx(ctx: Context, name: String): Int? {
        val id = resIds.getOrPut(name) {
            ctx.resources.getIdentifier(name, "dimen", "com.android.systemui")
        }
        if (id == 0) return null
        return runCatching { ctx.resources.getDimensionPixelSize(id) }.getOrNull()
    }

    private fun boolField(owner: Any, name: String): Boolean =
        (fieldOf(owner.javaClass, name)?.get(owner) as? Boolean) ?: false

    private fun fieldOf(cls: Class<*>, name: String): Field? =
        fields.getOrPut("${cls.name}#$name") {
            runCatching { cls.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
        }

    private fun invokeNoArg(owner: Any, name: String): Any? =
        runCatching {
            val method: Method = owner.javaClass.methods.first { it.name == name && it.parameterCount == 0 }
            method.isAccessible = true
            method.invoke(owner)
        }.getOrNull()

    private fun invokeWithInt(owner: Any, name: String, value: Int): Any? =
        runCatching {
            val method: Method = owner.javaClass.methods.first {
                it.name == name && it.parameterCount == 1 &&
                    (it.parameterTypes[0] == Int::class.javaPrimitiveType || it.parameterTypes[0] == Int::class.java)
            }
            method.isAccessible = true
            method.invoke(owner, value)
        }.getOrNull()

    private fun logThrottled(key: String, msg: String, intervalMs: Long = THROTTLE_MS) {
        val now = android.os.SystemClock.uptimeMillis()
        val last = throttleAt[key]
        if (last != null && now - last < intervalMs) return
        throttleAt[key] = now
        if (throttleAt.size > 64) throttleAt.clear()
        Lg.i(TAG, "$key: $msg")
    }
}
