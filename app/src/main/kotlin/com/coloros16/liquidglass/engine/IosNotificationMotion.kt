package com.coloros16.liquidglass.engine

import kotlin.math.roundToInt

// 面板各层共用系统展开进度。
object IosNotificationMotion {
    data class Frame(
        val visible: Boolean,
        val offset: Float,
        val wallpaper: Float,
        val clock: Float,
        val buttons: Float,
        val notifications: Float,
        val interactive: Boolean,
        val glass: Float,
    )

    private val hidden = Frame(false, -1f, 0f, 0f, 0f, 0f, false, 0f)

    fun frame(fraction: Float, barState: Int, qs: Float, split: Boolean): Frame {
        if (!fraction.isFinite() || !qs.isFinite() || barState != 0 || split ||
            qs > 0.001f || fraction <= 0.001f) return hidden
        val t = fraction.coerceAtMost(1f)
        val buttons = smooth(t, .015f, .085f)
        return Frame(true, t - 1f, 0f, smooth(t, .76f, .98f),
            buttons, smooth(t, .08f, .25f), false, smooth(t, 0f, .07f))
    }

    // 首次下拉落位才淡入，之后只按面板实际收回距离淡出。
    class Settle {
        private var started = -1L
        var landed = false
            private set
        var animating = false
            private set

        fun resolve(input: Frame, tracking: Boolean, collapsing: Boolean, now: Long): Frame {
            if (!input.visible) {
                landed = false
                animating = false
                return input
            }
            val atRest = input.offset >= -.005f && !tracking && !collapsing
            if (!landed && atRest) {
                started = now
                landed = true
            }
            if (!landed) return input
            val elapsed = (now - started).coerceAtLeast(0L)
            animating = elapsed < 225L
            val fade = smooth(elapsed.toFloat(), 0f, 225f)
            val reveal = smooth(-input.offset, .10f, .68f)
            val wall = fade * (1f - reveal)
            return input.copy(wallpaper = wall, glass = input.glass * (1f - wall),
                interactive = atRest && !animating)
        }
    }

    // 渐变中段保留应用底图，首尾平滑交还实时窗口。
    fun underlay(wallpaper: Float): Float =
        smooth(wallpaper, 0f, .25f) * (1f - smooth(wallpaper, .8f, 1f))

    // 跟手时用触点约束下沿，松开后把差值连续归还系统进度。
    class Drag {
        private var correction = 0f
        private var released = -1L
        var settling = false
            private set

        fun follow(input: Frame, finger: Float?, held: Boolean, now: Long, landed: Boolean = false): Frame {
            if (landed) {
                correction = 0f
                settling = false
                released = -1L
                return input
            }
            if (held && finger != null && finger.isFinite()) {
                correction = finger.coerceIn(0f, 1f) - 1f - input.offset
                released = -1L
                settling = false
            } else if (correction != 0f) {
                if (released < 0L) released = now
                val mix = smooth((now - released).toFloat(), 0f, 105f)
                settling = mix < 1f
                if (!settling) correction = 0f
                return corrected(input, correction * (1f - mix))
            }
            return corrected(input, correction)
        }

        private fun corrected(input: Frame, adjustment: Float): Frame {
            if (adjustment == 0f) return input
            val t = (1f + input.offset + adjustment).coerceIn(0f, 1f)
            return frame(t, 0, 0f, false)
        }
    }

    // 在不覆盖通知的可用高度内为放大区间预留空间。
    fun clockSize(natural: Float, limit: Float, percent: Int): Float {
        if (limit <= 0f || !limit.isFinite() || !natural.isFinite()) return 0f
        val base = natural.coerceIn(0f, limit * .8f)
        val scale = percent.coerceIn(50, 400) / 100f
        if (scale <= 1f) return base * scale
        val t = scale - 1f
        return base + (limit - base) * (t * 4f / (3f * (1f + t)))
    }

    data class Layout(val buttonTop: Int, val mediaTop: Int, val mediaHeight: Int, val listEnd: Int)

    // 按钮、媒体和通知分别占用独立区域。
    fun layout(height: Int, density: Float, playing: Boolean): Layout {
        fun dp(n: Int) = (n * density).roundToInt()
        val button = height - dp(98)
        val media = if (playing && height >= dp(570)) dp(134) else 0
        val top = button - media - dp(16)
        return Layout(button, top, media, top - if (media > 0) dp(10) else 0)
    }

    // 只移动短列表的静止锚点，任何长度的列表都跟随手势。
    fun notificationOffset(height: Int, top: Float, bottom: Float, offset: Float, listEnd: Int): Float {
        if (height <= 0 || !offset.isFinite()) return 0f
        val dy = offset.coerceIn(-1f, 0f) * height
        if (!top.isFinite() || !bottom.isFinite() || top < 0 || bottom <= top) return dy
        val room = (listEnd - bottom).coerceAtLeast(0f)
        return dy + (height * .63f - top).coerceIn(0f, room)
    }

    fun clockLimit(height: Int, firstTop: Float): Float =
        if (height <= 0 || !firstTop.isFinite()) 0f else firstTop.coerceIn(0f, height * .45f)

    private fun smooth(t: Float, start: Float, end: Float): Float {
        val v = ((t - start) / (end - start)).coerceIn(0f, 1f)
        return v * v * (3f - 2f * v)
    }
}
