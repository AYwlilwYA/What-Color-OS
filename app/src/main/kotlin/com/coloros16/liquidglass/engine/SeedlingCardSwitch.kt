package com.coloros16.liquidglass.engine

object SeedlingCardSwitch {
    const val DURATION_MS = 260L

    data class Frame(val outgoingX: Float, val incomingX: Float, val incomingAlpha: Float)

    data class Start(val outgoing: SeedlingActivity, val atMs: Long, val direction: Int)

    // 反向切回时镜像已走时间，连续快划时保持仍占主位的旧卡
    fun retarget(
        outgoing: SeedlingActivity?, previous: SeedlingActivity, targetId: String?,
        startedAt: Long, oldDirection: Int, now: Long, direction: Int,
    ): Start {
        val elapsed = (now - startedAt).coerceIn(0L, DURATION_MS)
        val dir = if (direction >= 0) 1 else -1
        if (outgoing != null && elapsed < DURATION_MS) {
            if (outgoing.id == targetId) return Start(previous, now - (DURATION_MS - elapsed), -oldDirection)
            if (elapsed < DURATION_MS / 2 && oldDirection == dir) return Start(outgoing, startedAt, dir)
        }
        return Start(previous, now, dir)
    }

    fun sample(elapsedMs: Long, width: Float, direction: Int): Frame {
        val t = elapsedMs.coerceIn(0L, DURATION_MS).toFloat() / DURATION_MS
        val ease = t * t * (3f - 2f * t)
        val travel = width * if (direction >= 0) 0.42f else -0.42f
        return Frame(-travel * ease, travel * (1f - ease), ease)
    }
}
