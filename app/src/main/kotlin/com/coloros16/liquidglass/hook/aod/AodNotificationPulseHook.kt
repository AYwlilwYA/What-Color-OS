package com.coloros16.liquidglass.hook.aod

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.StatusBarNotification
import com.coloros16.liquidglass.config.EffectConfigStore
import com.coloros16.liquidglass.engine.AodPulseWindow
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.reflect.Proxy

/**
 * 新通知点亮息屏：通知到来时把息屏时钟拉起来显示一段，到点收回。
 *
 * 只在屏幕黑、息屏未显示时点亮；勿扰、常驻通知、组摘要一律不接管。
 * 用户已唤醒时到点只清窗口不压屏，避免把正在看的画面关掉。
 */
object AodNotificationPulseHook {

    private const val TAG = "LgAodPulse"
    private const val CLASS_AOD_RECORD = "com.oplus.systemui.aod.AodRecord"
    private const val CLASS_NOTIFICATION_MANAGER = "com.oplus.systemui.aod.common.NotificationManager"
    private const val CLASS_LISTENER = "com.oplus.systemui.aod.common.NotificationManager\$NotificationListener"
    private const val CLASS_AOD_DATA = "com.oplus.systemui.aod.aodclock.constant.AodData"
    private const val CLASS_AOD_MANAGER = "com.oplus.systemui.aod.common.AodManager"
    private const val CLASS_COMMON_UTILS = "com.oplus.systemui.aod.aodclock.util.CommonUtils"
    private const val CLASS_PLUGIN_CALL = "com.oplus.systemui.aod.plugin.AodPluginCallImpl"
    private const val CLASS_SERVICE = "com.oplus.systemui.aod.common.AodNotificationListenerService"
    private const val CLASS_SERVICE_OBSERVER = "com.oplus.systemui.aod.common.AodNotificationListenerService$1"
    private const val CLASS_SYSUI_LISTENER = "com.android.systemui.statusbar.NotificationListener"
    private const val FIELD_CLOCK_HANDLER = "mDisplayStateChangeHandler"
    private const val FIELD_AOD_IN_SHOW = "mAodIsInShow"
    private const val FIELD_AOD_OPTIONS = "mAodOptionsMgr"
    private const val FIELD_NEAR_STATE = "mCurrentNearState"
    private const val FIELD_UPSIDE_DOWN = "mIsOrientationUpsideDown"
    private const val MSG_SHOW_CLOCK = 1
    private const val MSG_HIDE_CLOCK = 0
    private const val WAKE_LOCK_MS = 2000L
    private const val ICON_DP = 24f

    private var installed = false
    private var api: XposedInterface? = null
    private var main: Handler? = null
    private var listener: Any? = null
    private var manager: Any? = null
    private var loaderRef: ClassLoader? = null
    private var aodRecord: Any? = null
    private var clockHandler: Handler? = null
    private val window = AodPulseWindow()
    private val logAt = HashMap<String, Long>()

    @Volatile private var pulsing = false

    /** 点亮窗口是否在场：息屏门控据此临时放行自绘层。 */
    fun isPulsing(): Boolean = pulsing

    private val endTask = Runnable { endPulse() }

    fun install(api: XposedInterface, classLoader: ClassLoader) {
        if (installed) return
        this.api = api
        loaderRef = classLoader
        main = Handler(Looper.getMainLooper())
        val hooks = mountRecord(api, classLoader) + mountPluginTeardown(api, classLoader) +
            mountServiceProbe(api, classLoader) + mountSystemListener(api, classLoader)
        installed = hooks > 0
        Lg.i(TAG, "pulse-install hook=$hooks installed=$installed")
    }

    /** SystemUI 通知总入口：不依赖 oplus 息屏管线，新通知必达。 */
    private fun mountSystemListener(api: XposedInterface, loader: ClassLoader): Int {
        val cls = runCatching { Class.forName(CLASS_SYSUI_LISTENER, false, loader) }.getOrNull() ?: run {
            Lg.i(TAG, "pulse-sysui-miss NotificationListener")
            return 0
        }
        val m = cls.declaredMethods.firstOrNull {
            it.name == "onNotificationPosted" && it.parameterCount == 2
        } ?: return 0
        return runCatching {
            api.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val sbn = chain.args.getOrNull(0) as? StatusBarNotification
                if (sbn != null) {
                    Lg.i(TAG, "pulse-sysui key=${sbn.key}")
                    onNotification(arrayOf(null, sbn))
                }
                chain.proceed()
            }
            1
        }.getOrDefault(0)
    }

    /** 息屏插件销毁时系统会清空整张监听表，销毁后补回自己的监听。 */
    private fun mountPluginTeardown(api: XposedInterface, loader: ClassLoader): Int {
        val cls = runCatching { Class.forName(CLASS_PLUGIN_CALL, false, loader) }.getOrNull() ?: run {
            Lg.i(TAG, "pulse-plugin-miss AodPluginCallImpl")
            return 0
        }
        val m = runCatching { cls.getMethod("removeNotificationListener") }.getOrNull() ?: return 0
        return runCatching {
            api.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed()
                runCatching { ensureListener("plugin-teardown") }
                result
            }
            1
        }.getOrDefault(0)
    }

    /** 息屏记录创建与每次进息屏时拿到实例，顺带取它的显示消息队列。 */
    private fun mountRecord(api: XposedInterface, loader: ClassLoader): Int {
        val cls = runCatching { Class.forName(CLASS_AOD_RECORD, false, loader) }.getOrNull() ?: run {
            Lg.i(TAG, "pulse-class-miss AodRecord")
            return 0
        }
        var n = 0
        for (m in cls.declaredMethods) {
            val name = m.name
            if (!name.startsWith("onDreamingStarted") && name != "createAndInitRootView") continue
            if (m.parameterCount != 0) continue
            runCatching {
                api.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                    val result = chain.proceed()
                    runCatching { bind(chain.getThisObject(), loader) }
                    result
                }
                n++
            }
        }
        return n
    }

    private fun bind(record: Any, loader: ClassLoader) {
        if (aodRecord === record && clockHandler != null) {
            ensureListener("aod-entry")
            return
        }
        aodRecord = record
        clockHandler = runCatching {
            record.javaClass.getField(FIELD_CLOCK_HANDLER).get(record) as? Handler
        }.getOrNull()
        registerListener(loader)
        ensureListener("aod-entry")
        Lg.i(TAG, "pulse-bind handler=${clockHandler != null} listener=${listener != null}")
    }

    /** 监听表被系统清空后补回自己的监听；已在表里则什么都不做。 */
    private fun ensureListener(reason: String) {
        val l = listener ?: return
        val ctx = Lg.processContext() ?: return
        val loader = loaderRef ?: return
        val mgrCls = runCatching { Class.forName(CLASS_NOTIFICATION_MANAGER, false, loader) }.getOrNull()
            ?: return
        val mgr = runCatching { mgrCls.getMethod("getInstance", Context::class.java).invoke(null, ctx) }
            .getOrNull() ?: return
        val list = runCatching { mgrCls.getField("mListeners").get(mgr) as? ArrayList<*> }.getOrNull()
            ?: return
        if (list.contains(l)) return
        val lsnCls = runCatching { Class.forName(CLASS_LISTENER, false, loader) }.getOrNull() ?: return
        runCatching { mgrCls.getMethod("addNotificationListener", lsnCls).invoke(mgr, l) }
            .onSuccess {
                manager = mgr
                Lg.i(TAG, "pulse-relink reason=$reason mgr=${System.identityHashCode(mgr)} list=${System.identityHashCode(list)} size=${list.size}")
            }
            .onFailure { logThrottled("pulse-relink-fail", "监听补挂失败 ${it.javaClass.simpleName}") }
    }

    /** 诊断：息屏通知服务与锁屏通知分发的实际投递情况。 */
    private fun mountServiceProbe(api: XposedInterface, loader: ClassLoader): Int {
        var n = 0
        runCatching {
            val cls = Class.forName(CLASS_SERVICE, false, loader)
            val m = cls.getMethod("onReceiveNotification", StatusBarNotification::class.java)
            api.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val sbn = chain.args.getOrNull(0) as? StatusBarNotification
                Lg.i(TAG, "pulse-svc-live key=${sbn?.key}")
                chain.proceed()
            }
            n++
        }.onFailure { Lg.i(TAG, "pulse-svc-miss ${it.javaClass.simpleName}") }
        runCatching {
            val cls = Class.forName(CLASS_SERVICE_OBSERVER, false, loader)
            val m = cls.declaredMethods.firstOrNull {
                it.name == "updateLockScreenNotifications" && it.parameterCount == 2
            } ?: return@runCatching
            api.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val list = chain.args.getOrNull(0) as? List<*>
                val type = chain.args.getOrNull(1) as? Int
                Lg.i(TAG, "pulse-svc-list type=$type size=${list?.size}")
                chain.proceed()
            }
            n++
        }.onFailure { Lg.i(TAG, "pulse-obs-miss ${it.javaClass.simpleName}") }
        return n
    }

    private fun registerListener(loader: ClassLoader) {
        if (listener != null) return
        val ctx = Lg.processContext() ?: return
        val mgrCls = runCatching { Class.forName(CLASS_NOTIFICATION_MANAGER, false, loader) }.getOrNull()
            ?: return logThrottled("pulse-mgr-miss", "通知管理器类取不到")
        val lsnCls = runCatching { Class.forName(CLASS_LISTENER, false, loader) }.getOrNull()
            ?: return logThrottled("pulse-lsn-miss", "通知监听接口取不到")
        val mgr = runCatching { mgrCls.getMethod("getInstance", Context::class.java).invoke(null, ctx) }
            .getOrNull() ?: return logThrottled("pulse-inst-miss", "通知管理器实例取不到")
        runCatching { mgrCls.getMethod("init").invoke(mgr) }
        val proxy = Proxy.newProxyInstance(loader, arrayOf(lsnCls)) { p, method, args ->
            when (method.name) {
                "equals" -> p === args?.getOrNull(0)
                "hashCode" -> System.identityHashCode(p)
                "toString" -> "LiquidGlassAodPulse"
                "onReceiveNotification" -> {
                    onNotification(args)
                    null
                }
                else -> null
            }
        }
        runCatching { mgrCls.getMethod("addNotificationListener", lsnCls).invoke(mgr, proxy) }
            .onSuccess {
                manager = mgr
                listener = proxy
                Lg.i(TAG, "pulse-listener on")
            }
            .onFailure { logThrottled("pulse-add-fail", "注册通知监听失败 ${it.javaClass.simpleName}") }
    }

    private fun onNotification(args: Array<Any?>?) {
        val sbn = args?.getOrNull(1) as? StatusBarNotification
            ?: return logThrottled("pulse-arg", "回调没有携带通知")
        val h = main
        if (h == null) handle(sbn) else h.post { handle(sbn) }
    }

    private fun handle(sbn: StatusBarNotification) {
        val settings = api?.let { runCatching { EffectConfigStore.read(it) }.getOrNull() }
            ?: return logThrottled("pulse-no-settings", "读不到设置")
        if (!settings.aodNewNotification) return logThrottled("pulse-off", "开关关")
        val skip = skipReason(sbn)
        if (skip != null) return logThrottled("pulse-skip-$skip", "不点亮 $skip")
        val now = SystemClock.uptimeMillis()
        val wasActive = window.active()
        if (!window.begin(now, dark = true, seconds = AodPulseWindow.DEFAULT_SECONDS)) {
            return logThrottled("pulse-notdark", "息屏已在显示")
        }
        if (!wasActive) {
            captureIcon(sbn)
            showClock()
            Lg.i(TAG, "pulse-show key=${sbn.key} remain=${window.remaining(now)}")
        } else {
            logThrottled("pulse-extend", "窗口内再通知，延长到 ${window.remaining(now)}ms")
        }
        scheduleEnd()
    }

    private fun skipReason(sbn: StatusBarNotification): String? {
        val ctx = Lg.processContext() ?: return "no-context"
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return "no-pm"
        if (pm.isInteractive) return "screen-on"
        if (sbn.isOngoing) return "ongoing"
        val n = sbn.notification ?: return "no-notification"
        if (n.flags and (Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_GROUP_SUMMARY) != 0) {
            return "service-or-summary"
        }
        if (Settings.Global.getInt(ctx.contentResolver, "zen_mode", 0) != 0) return "zen"
        if (aodShown(ctx)) return "aod-shown"
        if (!aodSwitchOn(ctx)) return "aod-off"
        if (!inAodTimeWindow(ctx)) return "time-window"
        if (nearOrInCall(ctx)) return "near-or-call"
        return null
    }

    /** 息屏内容是否已在显示：已显示时再点一次没有意义；我方门控判否时按未显示处理。 */
    private fun aodShown(ctx: Context): Boolean {
        if (!AodStageHook.displayVisibleNow()) {
            logThrottled("pulse-gate-hidden", "我方门控判否，按未显示处理")
            return false
        }
        return runCatching {
            val cls = Class.forName(CLASS_AOD_DATA, false, ctx.classLoader)
            val inst = cls.getMethod("getInstance", Context::class.java).invoke(null, ctx)
            val f = cls.getDeclaredField(FIELD_AOD_IN_SHOW).apply { isAccessible = true }
            f.getBoolean(inst)
        }.getOrDefault(false)
    }

    private fun aodOptions(ctx: Context): Any? = runCatching {
        val cls = Class.forName(CLASS_AOD_DATA, false, ctx.classLoader)
        val inst = cls.getMethod("getInstance", Context::class.java).invoke(null, ctx)
        cls.getField(FIELD_AOD_OPTIONS).get(inst)
    }.getOrNull()

    private fun aodSwitchOn(ctx: Context): Boolean = runCatching {
        val mgr = aodOptions(ctx) ?: return@runCatching true
        mgr.javaClass.getMethod("isCurrentAodSwitchEnable").invoke(mgr) as Boolean
    }.getOrDefault(true)

    /** 定时显示模式下只在设定时段内点亮。 */
    private fun inAodTimeWindow(ctx: Context): Boolean = runCatching {
        val mgr = aodOptions(ctx) ?: return@runCatching true
        val timeOpen = mgr.javaClass.getMethod("isCurrentAodEnableTimeOpen").invoke(mgr) as Boolean
        if (!timeOpen) return@runCatching true
        val util = Class.forName(CLASS_COMMON_UTILS, false, ctx.classLoader)
        util.getMethod("checkInDuration", Context::class.java).invoke(null, ctx) as Boolean
    }.getOrDefault(true)

    /** 遮挡、倒扣、通话中一律不点亮。 */
    private fun nearOrInCall(ctx: Context): Boolean = runCatching {
        val cls = Class.forName(CLASS_AOD_MANAGER, false, ctx.classLoader)
        val mgr = cls.getMethod("getInstance", Context::class.java).invoke(null, ctx)
        val near = cls.getField(FIELD_NEAR_STATE).getBoolean(mgr)
        val upside = runCatching { cls.getField(FIELD_UPSIDE_DOWN).getBoolean(mgr) }.getOrDefault(false)
        val call = runCatching { cls.getMethod("isInCall").invoke(mgr) as Boolean }.getOrDefault(false)
        near || upside || call
    }.getOrDefault(false)

    private fun showClock() {
        pulsing = true
        val record = aodRecord
        if (record != null) {
            runCatching {
                record.javaClass.getMethod("startShow", Boolean::class.javaPrimitiveType)
                    .invoke(record, true)
            }.onFailure { logThrottled("pulse-startshow-fail", "startShow 失败 ${it.javaClass.simpleName}") }
        }
        clockHandler?.let { h -> runCatching { h.obtainMessage(MSG_SHOW_CLOCK).sendToTarget() } }
            ?: logThrottled("pulse-no-handler", "息屏消息队列未就绪")
        acquireWakeLock()
    }

    /** 取通知小图标转位图，供自绘钟附加信息行画在文案左侧。 */
    private fun captureIcon(sbn: StatusBarNotification) {
        val ctx = Lg.processContext() ?: return
        runCatching {
            val icon = sbn.notification?.smallIcon ?: return
            val drawable = icon.loadDrawable(ctx) ?: return
            val size = (ctx.resources.displayMetrics.density * ICON_DP).toInt().coerceAtLeast(24)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(Canvas(bmp))
            AodInfoIconState.replace(bmp)
        }.onFailure { logThrottled("pulse-icon-fail", "通知图标转换失败 ${it.javaClass.simpleName}") }
    }

    /** 点亮期间持一小段唤醒锁，防止系统立即回黑。 */
    private fun acquireWakeLock() {
        val ctx = Lg.processContext() ?: return
        runCatching {
            val cls = Class.forName(CLASS_AOD_MANAGER, false, ctx.classLoader)
            val inst = cls.getMethod("getInstance", Context::class.java).invoke(null, ctx)
            cls.getMethod("acquireWakeLock", Long::class.javaPrimitiveType).invoke(inst, WAKE_LOCK_MS)
        }.onFailure { logThrottled("pulse-wakelock-fail", "唤醒锁失败 ${it.javaClass.simpleName}") }
    }

    private fun scheduleEnd() {
        val h = main ?: return
        h.removeCallbacks(endTask)
        h.postDelayed(endTask, window.remaining(SystemClock.uptimeMillis()))
    }

    private fun endPulse() {
        pulsing = false
        window.cancel()
        AodInfoIconState.replace(null)
        AodStageHook.notePulseEnded()
        val ctx = Lg.processContext()
        val interactive = (ctx?.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive == true
        if (interactive) {
            Lg.i(TAG, "pulse-end skip 用户已唤醒")
            return
        }
        clockHandler?.let { h -> runCatching { h.obtainMessage(MSG_HIDE_CLOCK).sendToTarget() } }
        Lg.i(TAG, "pulse-end hide")
    }

    private fun logThrottled(key: String, msg: String) {
        val now = SystemClock.uptimeMillis()
        val last = logAt[key]
        if (last != null && now - last < 2000L) return
        logAt[key] = now
        if (logAt.size > 32) logAt.clear()
        Lg.i(TAG, "$key: $msg")
    }
}
