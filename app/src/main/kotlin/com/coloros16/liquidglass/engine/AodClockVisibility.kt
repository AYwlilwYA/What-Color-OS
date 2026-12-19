package com.coloros16.liquidglass.engine

/**
 * 息屏时钟可见度：用户隐藏息屏时钟时，只压息屏那一侧的时钟，内容和效果照常绘制。
 *
 * [factor] 返回叠加到时钟 alpha 上的系数：显示恒 1；隐藏时按息屏权重反向淡出，
 * 与进场同一条曲线，避免转场中途线性权重把时钟拽快。
 */
object AodClockVisibility {

    // 单钟跨态移动时只对息屏端的权重应用淡出
    fun lensFactor(alpha: Float, aodWeight: Float): Float =
        1f - (1f - alpha) * aodWeight.coerceIn(0f, 1f)

    /**
     * 求时钟 alpha 系数（0..1）。
     *
     * [aodWeight] 为当前姿态里息屏端的占比（0=纯锁屏/桌面，1=纯息屏）。
     */
    fun factor(hidden: Boolean, aodWeight: Float): Float {
        if (!hidden) return 1f
        val w = SystemSceneMotion.AOD_CLOCK.map(aodWeight.coerceIn(0f, 1f)).coerceIn(0f, 1f)
        return 1f - w
    }
}
