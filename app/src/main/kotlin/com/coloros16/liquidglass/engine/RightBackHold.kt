package com.coloros16.liquidglass.engine

// 在一次触摸内跟踪内拉、停留、图标绘制和回缩。
internal class RightBackHold(val left: Boolean, private val edgeX: Float, private val density: Float) {
    companion object {
        const val HOLD_MS = 500L
        const val MIN_MS = 150
        const val MAX_MS = 2000
        const val STEP_MS = 50
        const val STEPS = (MAX_MS - MIN_MS) / STEP_MS

        fun normalize(ms: Int): Int =
            MIN_MS + (ms.coerceIn(MIN_MS, MAX_MS) - MIN_MS) / STEP_MS * STEP_MS

        const val GRID_STEPS = 6

        fun gridStep(elapsed: Long): Int = (elapsed.coerceIn(0L, 90L) * GRID_STEPS / 90L).toInt()

        fun gridScale(step: Int): Float {
            val t = step.coerceIn(0, GRID_STEPS).toFloat() / GRID_STEPS - 1f
            return 1f + .46f * t * t * (2.7f * t + 1.7f)
        }
        const val NONE = -1L
    }

    var due = NONE
        private set
    var y = 0f
        private set
    private var deepest = 0f
    private var retractedAt = Float.POSITIVE_INFINITY
    private var mustPull = false
    private var drawn = false
    private var ended = false
    private var nextId = 0L
    var cycle = 0L
        private set

    private fun distance(px: Float) = (if (left) px - edgeX else edgeX - px) / density

    private fun retreat(d: Float) = d < 28f || deepest - d >= 32f

    fun move(now: Long, px: Float, py: Float, arrow: Boolean, holdMs: Int = HOLD_MS.toInt()): Long {
        if (ended) return NONE
        val d = distance(px)
        if (!d.isFinite() || !py.isFinite() || density <= 0f) {
            cancel()
            return NONE
        }
        y = py
        if (due != NONE) {
            if (arrow && !retreat(d)) {
                deepest = maxOf(deepest, d)
                return due
            }
            drawn = false
            due = NONE
            mustPull = true
            retractedAt = d
        }
        if (mustPull) {
            retractedAt = minOf(retractedAt, d)
            if (d - retractedAt < 24f) return NONE
        }
        if (arrow && d >= 45f) {
            deepest = d
            mustPull = false
            cycle = ++nextId
            due = now + normalize(holdMs)
        }
        return due
    }

    fun ready(now: Long, id: Long): Boolean =
        !ended && !drawn && due != NONE && cycle == id && now >= due

    // 只有当前这一轮的图标绘制完成才允许在松手时接管。
    fun displayed(now: Long, id: Long): Boolean {
        if (!ready(now, id)) return false
        drawn = true
        return true
    }

    fun release(px: Float, arrow: Boolean): Boolean {
        val d = distance(px)
        val open = !ended && drawn && arrow && d.isFinite() && !retreat(d)
        cancel()
        return open
    }

    fun cancel() {
        due = NONE
        drawn = false
        ended = true
    }
}
