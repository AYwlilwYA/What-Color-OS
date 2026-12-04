package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import com.coloros16.liquidglass.engine.edit.WidgetCatalog
import com.coloros16.liquidglass.engine.edit.WidgetFace

/**
 * 预览侧小组件内容：只填应用进程拿得到的真值，其余按占位文案显示。
 *
 * 电池走系统属性 + 粘性电量广播（5 秒 TTL 惰性刷新）；步数 / 媒体 / 天气
 * 依赖通知监听、活动识别等系统权限，应用进程拿不到，统一给 WidgetFace 的占位文案。
 */
object WidgetFacePreview {

    private const val BATTERY_TTL_MS = 5000L

    private var batteryAt = 0L
    private var batteryPercent: Int? = null
    private var batteryCharging = false

    fun faceOf(context: Context, typeId: String): WidgetFace? = when (typeId) {
        WidgetCatalog.BATTERY -> {
            refreshBattery(context)
            WidgetFace.battery(batteryPercent, batteryCharging)
        }
        WidgetCatalog.MUSIC -> WidgetFace.music(null, null, false)
        WidgetCatalog.STEPS -> WidgetFace.steps(null)
        WidgetCatalog.WEATHER -> WidgetFace.weather(null)
        else -> null
    }

    fun invalidate() {
        batteryAt = 0L
    }

    private fun refreshBattery(context: Context) {
        val now = SystemClock.uptimeMillis()
        if (batteryAt != 0L && now - batteryAt < BATTERY_TTL_MS) return
        batteryAt = now
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        batteryPercent = manager
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }
        batteryCharging = try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            when (intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
                BatteryManager.BATTERY_STATUS_CHARGING,
                BatteryManager.BATTERY_STATUS_FULL,
                -> true
                else -> false
            }
        } catch (t: Throwable) {
            false
        }
    }
}
