package com.coloros16.liquidglass.engine

import kotlin.math.abs

internal object KeyguardShortcutMotion {
    const val PRESS_MS = 95L
    const val RELEASE_MS = 185L

    // 以圆底尺寸缩放，并为系统触摸区域保留最小宽高。
    fun scale(diameter: Float, circle: Float, host: Float, density: Float): Float {
        if (!diameter.isFinite() || diameter <= 0f || !host.isFinite() || host <= 0f) return 1f
        val content = if (circle.isFinite() && circle in host * .35f..host) circle else host
        val minimum = if (density.isFinite() && density > 0f) minOf(1f, 48f * density / host) else 0f
        return (diameter / content).coerceIn(minimum, 1.85f)
    }

    // 允许按压中途反向，避免抬手时反馈跳变。
    fun pressure(from: Float, down: Boolean, elapsedMs: Long): Float {
        val duration = if (down) PRESS_MS else RELEASE_MS
        val remaining = 1f - (elapsedMs.toFloat() / duration).coerceIn(0f, 1f)
        val end = if (down) 1f else 0f
        return end + (from - end) * remaining * remaining * remaining
    }

    // 系统已经改写的属性不再还原。
    fun owns(value: Float, applied: Float) = abs(value - applied) < .0005f

    // 拖动启动和放大动画交回原生图标。
    fun canCompose(scale: Float, radius: Float, width: Int, height: Int) =
        width > 0 && height > 0 && abs(scale - 1f) <= .02f && radius in 0f..(maxOf(width, height) * .75f)
}
