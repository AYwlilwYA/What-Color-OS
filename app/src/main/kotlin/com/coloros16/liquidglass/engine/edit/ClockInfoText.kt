package com.coloros16.liquidglass.engine.edit

import com.coloros16.liquidglass.engine.LunarDate
import java.time.LocalDate

/**
 * 附加信息行文案：农历按日期换算，天气取调用方给的实时读数。
 *
 * 纯 JVM：日期与天气都由调用方注入，预览与 hook 共用同一份规则。
 */
object ClockInfoText {

    /** 附加信息文案；无内容返回 null，不显示占位文案。 */
    fun text(info: ClockInfo, date: LocalDate, weather: String?): String? = when (info) {
        ClockInfo.NONE -> null
        ClockInfo.LUNAR -> LunarDate.text(date)?.let { "农历 $it" }
        ClockInfo.WEATHER -> weather?.trim()?.takeIf { it.isNotEmpty() }
    }
}
