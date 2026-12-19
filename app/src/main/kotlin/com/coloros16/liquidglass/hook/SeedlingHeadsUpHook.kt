package com.coloros16.liquidglass.hook

import android.os.SystemClock
import android.service.notification.StatusBarNotification
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.util.concurrent.ConcurrentHashMap

/**
 * heads-up 决策接管：hook 系统「这条通知要不要弹横幅」的决策方法，取系统真值 +
 * 通知事实；岛已作为主岛呈现该通知时，把决策改成不弹，压掉原生横幅（岛即横幅）。
 *
 * 决策路径（C15/C16 两棵反编译树核对，类名与方法签名一致，无版本分支）：
 * - 新路径：HeadsUpCoordinator 直接调 VisualInterruptionDecisionProviderImpl
 *   makeAndLogHeadsUpDecision / makeUnloggedHeadsUpDecision，取 Decision.getShouldInterrupt。
 * - 旧路径：NotificationInterruptStateProviderImpl.checkHeadsUp 返回 boolean（兜底挂载）。
 *
 * 只读观察恒开；抑制受开关与「通知确实占据主岛」双重门控，任一不满足即原样放行。
 * 禁止轮询：全部逻辑挂在系统决策调用上（事件驱动）。
 */
object SeedlingHeadsUpHook {

    private const val TAG = "LiquidGlass"

    private const val CLASS_VISUAL =
        "com.android.systemui.statusbar.notification.interruption.VisualInterruptionDecisionProviderImpl"
    private const val CLASS_LEGACY =
        "com.android.systemui.statusbar.notification.interruption.NotificationInterruptStateProviderImpl"
    private const val CLASS_WRAPPER_DECISION =
        "com.android.systemui.statusbar.notification.interruption.NotificationInterruptStateProviderWrapper\$DecisionImpl"

    private const val THROTTLE_MS = 1000L

    private val throttleAt = ConcurrentHashMap<String, Long>()

    @Volatile
    private var mounted = false

    /** 已挂载的决策方法数（诊断用）。 */
    @Volatile
    var mountedPaths: Int = 0
        private set

    fun install(api: XposedInterface, classLoader: ClassLoader) {
        if (mounted) return
        var count = 0
        count += hookDecision(api, classLoader, CLASS_VISUAL, "makeAndLogHeadsUpDecision", decisionObject = true)
        count += hookDecision(api, classLoader, CLASS_VISUAL, "makeUnloggedHeadsUpDecision", decisionObject = true)
        count += hookDecision(api, classLoader, CLASS_LEGACY, "checkHeadsUp", decisionObject = false)
        mountedPaths = count
        if (count > 0) {
            mounted = true
            Lg.i(TAG, "seedling-headsup: mounted paths=$count")
        } else {
            Lg.w(TAG, "seedling-headsup: no decision method found, observe disabled")
        }
    }

    private fun hookDecision(
        api: XposedInterface,
        classLoader: ClassLoader,
        className: String,
        methodName: String,
        decisionObject: Boolean,
    ): Int {
        return try {
            val cls = Class.forName(className, false, classLoader)
            var hooked = 0
            for (m in cls.declaredMethods) {
                if (m.name != methodName) continue
                api.hook(m)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val entry = chain.getArg(0)
                        val result = chain.proceed()
                        try {
                            val sbn = sbnOf(entry)
                            val interrupt = if (decisionObject) decisionInterrupts(result) else result == true
                            if (sbn != null) {
                                onHeadsUp(sbn, methodName, decisionObject, result, interrupt)
                                    ?.let { return@intercept it }
                            }
                        } catch (t: Throwable) {
                            Lg.e(TAG, "seedling-headsup: decision handling failed", t)
                        }
                        result
                    }
                hooked++
            }
            if (hooked > 0) Lg.i(TAG, "seedling-headsup: hooked $className#$methodName x$hooked")
            hooked
        } catch (t: Throwable) {
            Lg.w(TAG, "seedling-headsup: $className#$methodName unavailable (${t.javaClass.simpleName})")
            0
        }
    }

    /** 系统决策一次横幅：登记岛呈现状态，必要时返回抑制值。null=原样放行。 */
    private fun onHeadsUp(
        sbn: StatusBarNotification,
        method: String,
        decisionObject: Boolean,
        original: Any?,
        interrupt: Boolean,
    ): Any? {
        val key = sbn.key ?: return null
        val pkg = sbn.packageName ?: ""
        val fed = SeedlingNotifSource.onHeadsUp(key)
        val main = SeedlingIslandWindow.isCurrentMain(SeedlingNotifSource.activityIdOf(key))
        val suppressWanted = interrupt && fed && main && SeedlingTakeoverHook.headsUpSuppress() &&
            SeedlingTakeoverHook.takeoverEnabled() && SeedlingSceneGate.visibleNow() && SeedlingIslandWindow.isIslandVisible()
        logThrottled(
            "seedling-headsup-$key",
            "seedling-headsup: decide=$method pkg=$pkg key=$key interrupt=$interrupt reason=${decisionReason(original)} fed=$fed main=$main suppress=$suppressWanted",
        )
        if (!suppressWanted) return null
        return if (decisionObject) suppressedDecision(original) else false
    }

    /** 造一个 shouldInterrupt=false 的决策对象；失败返回 null（原样放行，绝不误抑制）。 */
    private fun suppressedDecision(original: Any?): Any? {
        if (original == null) return null
        try {
            val ctor = original.javaClass.getDeclaredConstructor(
                java.lang.Boolean.TYPE,
                String::class.java,
            )
            ctor.isAccessible = true
            return ctor.newInstance(false, "lg-heads-up")
        } catch (_: Throwable) {
        }
        return try {
            val cls = Class.forName(CLASS_WRAPPER_DECISION, false, original.javaClass.classLoader)
            cls.getField("SHOULD_NOT_INTERRUPT").get(null)
        } catch (_: Throwable) {
            Lg.w(TAG, "seedling-headsup: suppress object build failed, pass through")
            null
        }
    }

    /** 决策入参（NotificationEntry / NotificationRecord）→ StatusBarNotification。 */
    private fun sbnOf(arg: Any?): StatusBarNotification? {
        if (arg == null) return null
        if (arg is StatusBarNotification) return arg
        try {
            return arg.javaClass.getMethod("getSbn").invoke(arg) as? StatusBarNotification
        } catch (_: Throwable) {
        }
        return try {
            arg.javaClass.getField("mSbn").get(arg) as? StatusBarNotification
        } catch (_: Throwable) {
            null
        }
    }

    /** 决策对象 → 系统给出的原因（诊断用）。 */
    private fun decisionReason(result: Any?): String {
        if (result == null) return "-"
        return try {
            result.javaClass.getMethod("getLogReason").invoke(result) as? String ?: "-"
        } catch (_: Throwable) {
            "-"
        }
    }

    /** 决策对象 → 是否要弹（getShouldInterrupt）。 */
    private fun decisionInterrupts(result: Any?): Boolean {
        if (result == null) return false
        if (result is Boolean) return result
        return try {
            result.javaClass.getMethod("getShouldInterrupt").invoke(result) == true
        } catch (_: Throwable) {
            false
        }
    }

    private fun logThrottled(key: String, msg: String) {
        val now = SystemClock.uptimeMillis()
        val last = throttleAt[key]
        if (last != null && now - last < THROTTLE_MS) return
        throttleAt[key] = now
        if (throttleAt.size > 256) throttleAt.clear()
        Lg.i(TAG, msg)
    }

    fun shutdown() {
        throttleAt.clear()
        mounted = false
        mountedPaths = 0
    }
}
