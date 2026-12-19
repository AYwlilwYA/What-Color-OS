package com.coloros16.liquidglass.engine

internal object SeedlingIslandMotion {
    // 形状和内容用同一阻尼，收窄时限制过冲，防止大卡高度弹成负数。
    fun damping(requested: Float, shrinking: Boolean): Float =
        requested.coerceIn(if (shrinking) .89f else .74f, 1f)

    fun stackAlpha(morph: Float): Float {
        val t = ((morph - .5f) / .44f).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun switchScale(opacity: Float) = .945f + .055f * opacity.coerceIn(0f, 1f)

    fun glyphScale(opacity: Float) = .91f + .09f * opacity.coerceIn(0f, 1f)

    fun glyphShift(opacity: Float, height: Float, card: Boolean): Float =
        (1f - opacity.coerceIn(0f, 1f)) * height * if (card) .08f else -.12f

    fun restartAtCutout(initialized: Boolean, opacity: Float): Boolean =
        !initialized || opacity <= .01f

    data class Slice(val activity: SeedlingActivity, val offset: Float, val alpha: Float)

    // 切到第三张时保留仍在画面的卡，以宽度比例延续原位置。
    fun capture(
        previous: SeedlingActivity, incoming: SeedlingActivity, carried: List<Slice>,
        elapsedMs: Long, direction: Int,
    ): List<Slice> {
        val frame = SeedlingCardSwitch.sample(elapsedMs, 1f, direction)
        val values = if (carried.isEmpty()) {
            listOf(Slice(previous, frame.outgoingX, 1f - frame.incomingAlpha),
                Slice(incoming, frame.incomingX, frame.incomingAlpha))
        } else {
            mixed(carried, incoming, frame)
        }
        val kept = values.filter { it.alpha > .001f }.sortedByDescending { it.alpha }.take(3)
        val sum = kept.sumOf { it.alpha.toDouble() }.toFloat().coerceAtLeast(.001f)
        return kept.map { it.copy(alpha = it.alpha / sum) }
    }

    fun mixed(carried: List<Slice>, incoming: SeedlingActivity, frame: SeedlingCardSwitch.Frame): List<Slice> {
        val t = frame.incomingAlpha
        val out = ArrayList<Slice>(carried.size + 1)
        var found = false
        for (item in carried) {
            if (item.activity.id == incoming.id) {
                found = true
                out.add(Slice(incoming, item.offset * (1f - t), item.alpha + (1f - item.alpha) * t))
            } else {
                out.add(Slice(item.activity, item.offset + frame.outgoingX, item.alpha * (1f - t)))
            }
        }
        if (!found) out.add(Slice(incoming, frame.incomingX, t))
        return out
    }
}
