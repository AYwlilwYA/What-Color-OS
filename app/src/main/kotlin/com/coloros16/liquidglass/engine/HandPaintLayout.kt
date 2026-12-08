package com.coloros16.liquidglass.engine

/**
 * 手绘款息屏版式：图案与时钟的官方排布，取自设备当前款布局与真机对照。
 *
 * 官方布局是「180dp 画布 + 紧贴其下的时钟组」的竖排，整组落在屏高偏上处；
 * 时钟字号 54dp、字型常规、时间/日期/电量用同一段黄绿→青绿渐变。
 */
object HandPaintLayout {

    /** 画布中心纵向位置（屏高归一化），真机对照厂商终帧量取。 */
    const val CANVAS_CENTER_Y = 0.2955f

    /** 时钟时间行中心纵向位置（屏高归一化）。 */
    const val CLOCK_CENTER_Y = 0.4655f

    /** 时钟字号（dp）：官方 `TimeView textSize="54"`。 */
    const val CLOCK_FONT_DP = 54f

    /**
     * 时钟缩放档：让 [com.coloros16.liquidglass.engine.edit.ClockLayout.fontPx] 出 54dp 字号。
     *
     * 换算基准是最短边 1080px（本机密度 3.0）：54 × 3 / (1080 × 0.26)。
     */
    const val CLOCK_SCALE = 0.577f

    /** 时钟字重：官方布局 `TimeView textWidget="330"`（可变字型 wght 轴）。 */
    const val CLOCK_WEIGHT = 330

    /** 日期/附加信息字重：官方 `AodTextView` 构造里 `setTextWidget(400)`。 */
    const val DATE_WEIGHT = 400

    /** 官方渐变字色起点（黄绿）。 */
    const val GRADIENT_START = 0xFFFAFF00.toInt()

    /** 官方渐变字色终点（青绿）。 */
    const val GRADIENT_END = 0xFF00FCBF.toInt()

    /** 日期/附加信息字号（dp）：官方 `DateView textSize="14"`。 */
    const val DATE_FONT_DP = 14f

    /** 日期字号相对时间字号的比例：14dp / 54dp。 */
    const val DATE_FONT_RATIO = DATE_FONT_DP / CLOCK_FONT_DP

    /** 日期行心相对时间行心的下移量（× 时间字号），厂商终帧量取。 */
    const val DATE_CENTER_DELTA = 0.772f

    /** 附加信息行心相对时间行心的下移量（× 时间字号），厂商终帧量取。 */
    const val INFO_CENTER_DELTA = 1.154f

    /** 时间行到日期行的间距（屏高归一化），厂商终帧量取。 */
    const val DATE_CENTER_Y = 0.5181f

    /** 附加信息行（电量/天气）中心纵向位置（屏高归一化）。 */
    const val INFO_CENTER_Y = 0.5442f
}
