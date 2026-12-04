package com.coloros16.liquidglass.engine.edit

/**
 * 天气文案拼装：温度与描述各自可缺，两者都没有时返回 null。
 */
object WeatherText {

    /** 形如 `12° 阴`；只有温度时 `12°`，只有描述时 `阴`。 */
    fun of(temperature: Int?, description: String?): String? {
        val degree = temperature?.let { "$it°" }
        val label = description?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            degree != null && label != null -> "$degree $label"
            degree != null -> degree
            else -> label
        }
    }
}
