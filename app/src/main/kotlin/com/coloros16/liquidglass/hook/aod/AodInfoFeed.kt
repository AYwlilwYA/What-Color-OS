package com.coloros16.liquidglass.hook.aod

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.coloros16.liquidglass.engine.edit.ClockInfo
import com.coloros16.liquidglass.engine.edit.ClockInfoText
import com.coloros16.liquidglass.engine.edit.WeatherText
import com.coloros16.liquidglass.engine.LockUpdateSignal
import com.coloros16.liquidglass.log.Lg
import java.time.LocalDate

/**
 * 息屏附加信息行的真值来源：农历按当天换算，天气读系统天气库。
 *
 * 绘制线程只读缓存，首次订阅及天气库变化时后台读取。
 */
object AodInfoFeed {

    private const val TAG = "LgAod"

    private const val AUTHORITY = "com.coloros.weather.service.provider.data"

    private val cityUri: Uri = Uri.parse("content://$AUTHORITY/attent_city")

    private val weatherUri: Uri = Uri.parse("content://$AUTHORITY/weather_info")

    private val main = Handler(Looper.getMainLooper())
    private val changes = LockUpdateSignal()
    private var observed: Context? = null
    private var querying = false
    private var pending = false
    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            observed?.let(::refreshWeather)
        }
    }

    @Volatile
    private var dayKey: Long = Long.MIN_VALUE

    @Volatile
    private var lunarLine: String? = null

    @Volatile
    private var weatherLine: String? = null

    fun observe(context: Context, listener: () -> Unit) {
        if (!changes.add(listener)) return
        val app = context.applicationContext ?: context
        observed = app
        for (uri in listOf(cityUri, weatherUri)) runCatching {
            app.contentResolver.registerContentObserver(uri, true, observer)
        }.onFailure { Lg.i(TAG, "weather observer unavailable ${it.javaClass.simpleName}") }
        refreshWeather(app)
    }

    fun unobserve(listener: () -> Unit) {
        if (!changes.remove(listener)) return
        val app = observed
        observed = null
        pending = false
        runCatching { app?.contentResolver?.unregisterContentObserver(observer) }
    }

    /** 附加信息文案；没有数据返回 null。 */
    fun text(info: ClockInfo): String? = when (info) {
        ClockInfo.NONE -> null
        ClockInfo.LUNAR -> lunar()
        ClockInfo.WEATHER -> weatherLine
    }

    /** 最近一次天气文案；未取到返回 null。 */
    fun weather(): String? = weatherLine

    // 查询期间收到的更新合并为一次补读，仅在主线程发布。
    fun refreshWeather(context: Context) {
        val app = context.applicationContext ?: context
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { refreshWeather(app) }
            return
        }
        if (querying) {
            pending = true
            return
        }
        querying = true
        Thread({
            val result = runCatching { readWeather(app) }
            main.post {
                querying = false
                val again = pending
                pending = false
                result.onSuccess { line ->
                    if (line != weatherLine) {
                        weatherLine = line
                        changes.publish()
                    }
                }.onFailure { Lg.w(TAG, "aod-weather-fail ${it.javaClass.simpleName}") }
                if (again && observed != null) refreshWeather(app)
            }
        }, "lg-aod-weather").start()
    }

    private fun lunar(): String? {
        val today = LocalDate.now()
        val key = today.toEpochDay()
        if (key != dayKey) {
            dayKey = key
            lunarLine = ClockInfoText.text(ClockInfo.LUNAR, today, null)
        }
        return lunarLine
    }

    private fun readWeather(context: Context): String? {
        val cityId = currentCityId(context) ?: return null
        val cursor = context.contentResolver.query(weatherUri, null, null, null, null) ?: return null
        cursor.use { c ->
            val idIndex = c.getColumnIndex("city_id")
            val orderIndex = c.getColumnIndex("weather_index")
            val tempIndex = c.getColumnIndex("current_temp")
            val dayTempIndex = c.getColumnIndex("day_temp")
            val descIndex = c.getColumnIndex("current_weather")
            val dayDescIndex = c.getColumnIndex("day_weather")
            if (idIndex < 0 || orderIndex < 0) return null
            while (c.moveToNext()) {
                if (c.getLong(idIndex) != cityId || c.getInt(orderIndex) != 0) continue
                val temp = if (tempIndex >= 0) c.getString(tempIndex)?.trim()?.toIntOrNull() else null
                val fallbackTemp = if (dayTempIndex >= 0 && !c.isNull(dayTempIndex)) {
                    c.getInt(dayTempIndex)
                } else {
                    null
                }
                val desc = if (descIndex >= 0) c.getString(descIndex) else null
                val fallbackDesc = if (dayDescIndex >= 0) c.getString(dayDescIndex) else null
                val line = WeatherText.of(temp ?: fallbackTemp, desc?.takeIf { it.isNotBlank() } ?: fallbackDesc)
                Lg.i(TAG, "aod-weather-row city=$cityId temp=${temp ?: fallbackTemp} desc=${desc ?: fallbackDesc}")
                return line
            }
        }
        return null
    }

    private fun currentCityId(context: Context): Long? {
        val cursor = context.contentResolver.query(cityUri, null, null, null, null) ?: return null
        cursor.use { c ->
            val idIndex = c.getColumnIndex("_id")
            val currentIndex = c.getColumnIndex("current")
            if (idIndex < 0 || currentIndex < 0) return null
            while (c.moveToNext()) {
                if (c.getInt(currentIndex) == 1) return c.getLong(idIndex)
            }
        }
        return null
    }
}
