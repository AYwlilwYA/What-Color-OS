package com.coloros16.liquidglass.engine.edit

import java.time.LocalDateTime

/** 时钟文案唯一格式化口径：时间（12/24 小时制）与日期（含周几）。 */
object ClockText {

    private val WEEKDAYS = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    /** 时间文案；[is24Hour] 取系统设置。 */
    fun time(now: LocalDateTime, is24Hour: Boolean): String =
        if (is24Hour) {
            String.format("%02d:%02d", now.hour, now.minute)
        } else {
            val hour = now.hour % 12
            String.format("%d:%02d", if (hour == 0) 12 else hour, now.minute)
        }

    /** 日期文案，形如 `11月16日 周日`。 */
    fun date(now: LocalDateTime): String =
        "${now.monthValue}月${now.dayOfMonth}日 ${WEEKDAYS[now.dayOfWeek.value - 1]}"

    /** 分钟序号：同分钟内的多帧共用同一批文案。 */
    fun minuteOf(now: LocalDateTime): Long =
        now.toEpochSecond(java.time.ZoneOffset.UTC) / 60L
}
