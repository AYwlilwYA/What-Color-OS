package com.coloros16.liquidglass.engine

/**
 * 文字黑白取色的阈值滞回。
 *
 * 单阈值判定在背景亮度恰好在阈值附近抖动时会逐帧翻转黑白（实测「黑白一直交替闪烁」）；
 * 这里让「保持当前色」比「切换颜色」更容易：已黑则要明显变暗才转白，已白则要明显变亮才转黑。
 */
object TextTintHysteresis {

    /** 滞回带宽（0..255 亮度尺度）：切换需越过阈值 ± 带宽。 */
    const val DEFAULT_BAND = 12

    private const val BLACK_RGB = 0x000000
    private const val WHITE_RGB = 0xFFFFFF

    /**
     * 是否用深色字（浅背景 → 黑字）。
     *
     * @param brightness 该点背景亮度 0..255
     * @param threshold 单阈值判定线
     * @param previous 上一次注入色（含 alpha）；0 = 无历史。非纯黑/纯白时按单阈值判定
     * @param band 滞回带宽
     */
    fun wantDarkText(
        brightness: Int,
        threshold: Int,
        previous: Int,
        band: Int = DEFAULT_BAND,
    ): Boolean {
        val alpha = (previous ushr 24) and 0xFF
        val rgb = previous and 0x00FFFFFF
        if (alpha > 0) {
            if (rgb == BLACK_RGB && brightness > threshold - band) return true
            if (rgb == WHITE_RGB && brightness < threshold + band) return false
        }
        return brightness > threshold
    }
}
