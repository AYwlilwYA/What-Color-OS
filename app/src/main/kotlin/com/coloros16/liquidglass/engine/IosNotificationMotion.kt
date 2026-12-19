package com.coloros16.liquidglass.engine

// 由系统面板展开进度计算每一层的位置和透明度。
object IosNotificationMotion {
    data class Frame(
        val visible: Boolean,
        val offset: Float,
        val wallpaper: Float,
        val clock: Float,
        val buttons: Float,
        val notifications: Float,
        val interactive: Boolean,
    )

    private val hidden = Frame(false, -1f, 0f, 0f, 0f, 0f, false)

    fun frame(fraction: Float, barState: Int, qs: Float, split: Boolean): Frame {
        if (!fraction.isFinite() || !qs.isFinite() || barState != 0 || split ||
            qs > 0.001f || fraction <= 0.001f) return hidden
        val t = fraction.coerceAtMost(1f)
        return Frame(true, t - 1f, smooth(t, 0.48f, 0.96f), smooth(t, 0.77f, 0.99f),
            smooth(t, 0.02f, 0.14f), smooth(t, 0.1f, 0.33f), t >= 0.995f)
    }

    // 少量通知下靠，长列表保留系统滚动空间。
    fun notificationOffset(height: Int, top: Float, bottom: Float, offset: Float): Float {
        if (height <= 0 || !top.isFinite() || !bottom.isFinite() || !offset.isFinite() ||
            top < 0 || bottom <= top) return 0f
        val room = (height * 0.835f - bottom).coerceAtLeast(0f)
        val base = (height * 0.63f - top).coerceIn(0f, room)
        return base + offset.coerceIn(-1f, 0f) * height
    }

    // 长列表展开时先露出快捷键，再把底部空间让给通知。
    fun buttonAlpha(frame: Frame, fits: Boolean): Float =
        if (fits) frame.buttons else frame.buttons * (1f - frame.notifications)

    // 为状态栏、日期和大钟预留完整空间，长列表使用原生标题。
    fun largeClock(height: Int, firstTop: Float, rows: Int): Boolean =
        height > 0 && firstTop.isFinite() && firstTop >= height * 0.32f && rows in 0..3

    private fun smooth(t: Float, start: Float, end: Float): Float {
        val v = ((t - start) / (end - start)).coerceIn(0f, 1f)
        return v * v * (3f - 2f * v)
    }
}
