package com.coloros16.liquidglass.engine

/**
 * 息屏附加信息行文案：电量在前，编辑配置的附加信息在后。
 *
 * 纯 JVM、不持状态：开关与数据源由调用方决定，本类只负责裁剪与拼接。
 */
object AodInfoRow {

    /** 电量与附加信息之间的分隔符。 */
    const val SEPARATOR = " · "

    /** 拼一行附加信息；电量越界按 0..100 裁剪，空白附加信息视为没有。 */
    fun text(batteryPercent: Int?, extra: String?): String? {
        val pct = batteryPercent?.coerceIn(0, 100)
        val tail = extra?.takeIf { it.isNotBlank() }
        return when {
            pct != null && tail != null -> "$pct%$SEPARATOR$tail"
            pct != null -> "$pct%"
            else -> tail
        }
    }
}
