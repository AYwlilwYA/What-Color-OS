package com.coloros16.liquidglass.hook.aod

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import com.coloros16.liquidglass.engine.LockUpdateSignal
import com.coloros16.liquidglass.log.Lg

/**
 * 息屏附加信息行的电量数据源：粘性广播取初值，之后只随系统电池事件更新。
 *
 * 全进程一份；[ensure] 幂等，重复调用不再注册，不做任何轮询。
 */
object AodBatteryState {

    private const val TAG = "LgAodInfo"

    @Volatile
    var percent: Int? = null
        private set

    @Volatile
    var charging: Boolean = false
        private set

    /** 电量变化回调（主线程）。 */
    internal val changes = LockUpdateSignal()

    private var receiver: BroadcastReceiver? = null

    /** 首次调用注册监听并读当前值；已有监听直接返回。 */
    fun ensure(context: Context) {
        if (receiver != null) return
        synchronized(this) {
            if (receiver != null) return
            val app = context.applicationContext ?: context
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    apply(intent)
                }
            }
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    app.registerReceiver(r, filter, Context.RECEIVER_EXPORTED)
                } else {
                    app.registerReceiver(r, filter)
                }
                receiver = r
            }.onFailure {
                Lg.i(TAG, "battery receiver unavailable ${it.javaClass.simpleName}")
            }
            runCatching { apply(app.registerReceiver(null, filter)) }
        }
    }

    private fun apply(intent: Intent?) {
        if (intent == null) return
        val oldLevel = percent
        val oldCharging = charging
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level >= 0 && scale > 0) percent = (level * 100 / scale).coerceIn(0, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        if (oldLevel != percent || oldCharging != charging) changes.publish()
    }
}
