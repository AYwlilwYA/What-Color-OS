package com.coloros16.liquidglass.engine

import kotlin.math.abs

class ListFoldMotion {
    companion object {
        const val MIN_SCALE = 0.012f
        const val FOLD_MS = 96L
        const val HOLD_MS = 62L
        const val OPEN_MS = 290L
        const val MAX_STAGGER_MS = 144L
        private const val STAGGER_MS = 14L

        private fun ease(t: Float): Float = t * t * (3f - 2f * t)

        private fun opening(age: Long): Float {
            val t = (age.toFloat() / OPEN_MS).coerceIn(0f, 1f)
            return MIN_SCALE + (1f - MIN_SCALE) * ease(t)
        }

        fun rowEligible(rowWidth: Int, rowHeight: Int, width: Int, height: Int): Boolean =
            width > 0 && height > 0 && rowWidth >= width * 0.55f && rowHeight in 2..(height * 0.45f).toInt()
    }

    private var start = -1L
    private var lastFast = -1L
    private var direction = 0
    private var reversedAt = -1L

    // 按单行高度和经过的时间判定快滑，反向时清除旧方向的错峰。
    fun scroll(now: Long, dy: Int, rowHeight: Int, frameMs: Long) {
        if (dy == 0 || rowHeight <= 0) return
        val next = if (dy > 0) 1 else -1
        if (direction != 0 && next != direction) {
            start = -1L
            reversedAt = now
        }
        direction = next
        val rowsPerFrame = abs(dy.toFloat()) * 16f / (rowHeight * frameMs.coerceIn(8L, 48L))
        if (rowsPerFrame < 0.32f) return
        if (start < 0L || now - lastFast > HOLD_MS + OPEN_MS) start = now
        lastFast = now
    }

    // 连续惯性滚动时限制整组收拢时间。
    private fun reopenAt() = maxOf(start + FOLD_MS, minOf(lastFast + HOLD_MS, start + 180L))

    // 行高保持固定，快滑时所有可见行收至中线，随后按可见次序恢复。
    fun scaleX(now: Long, enteredAt: Long, ordinal: Int, count: Int): Float {
        val entry = if (enteredAt >= 0L && enteredAt >= reversedAt) opening(now - enteredAt) else 1f
        if (start < 0L || now < start) return entry
        val rank = (if (direction > 0) ordinal else count - 1 - ordinal).coerceAtLeast(0)
        val delay = (rank * STAGGER_MS).coerceAtMost(MAX_STAGGER_MS)
        val age = now - start
        val scale = if (age < FOLD_MS) {
            1f - (1f - MIN_SCALE) * ease(age.toFloat() / FOLD_MS)
        } else {
            opening(now - reopenAt() - delay)
        }
        return minOf(scale, entry)
    }

    fun folding(now: Long): Boolean =
        start >= 0L && now < reopenAt() + OPEN_MS + MAX_STAGGER_MS
}
