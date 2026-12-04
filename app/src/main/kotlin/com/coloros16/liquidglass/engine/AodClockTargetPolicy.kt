package com.coloros16.liquidglass.engine

/**
 * 息屏时钟落位目标的选择规则。
 *
 * 息屏面命中的是锁屏/息屏共用时钟宿主：系统在息屏态把它拉成整屏来承载息屏布局，
 * 对整屏容器写平移会把整个界面一起搬走，只能改透明度。
 */
object AodClockTargetPolicy {

    /** 达到该比例即视为整屏容器。 */
    const val FULL_SCREEN_RATIO = 0.9f

    /** 是否整屏容器：宽高都接近屏幕尺寸。 */
    fun isFullScreen(w: Int, h: Int, screenW: Int, screenH: Int): Boolean =
        screenW > 0 && screenH > 0 &&
            w >= screenW * FULL_SCREEN_RATIO && h >= screenH * FULL_SCREEN_RATIO
}
