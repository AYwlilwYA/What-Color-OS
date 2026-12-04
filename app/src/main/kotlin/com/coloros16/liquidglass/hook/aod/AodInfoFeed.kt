package com.coloros16.liquidglass.hook.aod

import android.content.Context
import android.net.Uri
import com.coloros16.liquidglass.engine.edit.ClockInfo
import com.coloros16.liquidglass.engine.edit.ClockInfoText
import com.coloros16.liquidglass.engine.edit.WeatherText
import com.coloros16.liquidglass.log.Lg
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 息屏附加信息行的真值来源：农历按当天换算，天气读系统天气库。
 *
 * 绘制线程只读缓存；天气查询在挂载时触发一次，单飞防重入，不做周期刷新。
 */
object AodInfoFeed {

    private const val TAG = "LgAod"

    private const val AUTHORITY = "com.coloros.weather.service.provider.data"

    private val cityUri: Uri = Uri.parse("content://$AUTHORITY/attent_city")

    private val weatherUri: Uri = Uri.parse("content://$AUTHORITY/weather_info")

    private val querying = AtomicBoolean(false)

    @Volatile
    private var dayKey: Long = Long.MIN_VALUE

    @Volatile
    private var lunarLine: String? = null

    @Volatile
    private var weatherLine: String? = null

    /** 天气变化回调（查询线程写入后回调）。 */
    @Volatile
    var onWeather: (() -> Unit)? = null

    /** 附加信息文案；没有数据返回 null。 */
    fun text(info: ClockInfo): String? = when (info) {
        ClockInfo.NONE -> null
        ClockInfo.LUNAR -> lunar()
        ClockInfo.WEATHER -> weatherLine
    }

    /** 最近一次天气文案；未取到返回 null。 */
    fun weather(): String? = weatherLine

    /** 触发一次天气读取；已有读取在跑时直接返回。 */
    fun refreshWeather(context: Context) {
        if (!querying.compareAndSet(false, true)) return
        val app = context.applicationContext ?: context
        Thread({
            val line = try {
                readWeather(app)
            } catch (t: Throwable) {
                Lg.w(TAG, "aod-weather-fail ${t.javaClass.simpleName}: ${t.message}")
                null
            } finally {
                querying.set(false)
            }
            weatherLine = line
            Lg.i(TAG, "aod-weather line=$line")
            if (line != null) onWeather?.invoke()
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
