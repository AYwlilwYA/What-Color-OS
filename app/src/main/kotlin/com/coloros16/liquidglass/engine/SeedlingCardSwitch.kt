package com.coloros16.liquidglass.engine

object SeedlingCardSwitch {
    const val DURATION_MS = 260L

    data class Frame(val outgoingX: Float, val incomingX: Float, val incomingAlpha: Float)

    fun sample(elapsedMs: Long, width: Float, direction: Int): Frame {
        val t = elapsedMs.coerceIn(0L, DURATION_MS).toFloat() / DURATION_MS
        val ease = t * t * (3f - 2f * t)
        val travel = width * if (direction >= 0) 0.42f else -0.42f
        return Frame(-travel * ease, travel * (1f - ease), ease)
    }
}
