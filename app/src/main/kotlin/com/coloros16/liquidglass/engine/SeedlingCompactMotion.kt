package com.coloros16.liquidglass.engine

/** Position the group around a physical punch hole. Only a free-floating group can recenter. */
object SeedlingCompactMotion {
    data class Group(val left: Float, val width: Float, val satelliteLeft: Boolean)

    fun group(
        screen: Float, desired: Float, hole: SeedlingCutoutGeometry.Hole?,
        params: SeedlingLayoutParams, density: Float, media: Boolean, count: Int,
    ): Group {
        val edge = if (count >= 3) params.bracketEdgePx(density) else 0f
        val extra = if (count >= 2) params.satelliteSizePx(density) + params.satelliteGapPx(density) else 0f
        val width = desired.coerceIn(1f, (screen - extra - edge * 2).coerceAtLeast(1f))
        if (hole == null || SeedlingCutoutGeometry.classify(hole) == SeedlingCutoutGeometry.CutoutKind.NONE) {
            return Group(SeedlingCutoutGeometry.compactGroupLeft(
                (screen - width) / 2f, screen, width, extra, edge,
            ), width, false)
        }
        val mirror = SeedlingCutoutGeometry.classify(hole) == SeedlingCutoutGeometry.CutoutKind.RIGHT
        val gap = if (media) params.mediaGapPx(density) else params.holeGapPx(density)
        val pad = if (media) params.mediaPadPx(density) else params.padEndPx(density)
        val lead = if (media) coverSize(params, density) else params.capsuleIconPx(density)
        // Trim the label end on narrow screens. Never shift the camera slot to center the satellite.
        val anchor = SeedlingCutoutGeometry.capsuleLeft(hole, screen, width, gap, pad, lead)
        val limit = (screen - extra - edge).coerceAtLeast(1f)
        val start = (if (mirror) screen - anchor - width else anchor).coerceIn(0f, limit - 1f)
        val fitted = minOf(width, limit - start)
        return Group(if (mirror) screen - start - fitted else start, fitted, mirror)
    }

    fun coverSize(p: SeedlingLayoutParams, d: Float): Float =
        (p.capsuleHeightPx(d) - 6f * d).coerceIn(p.capsuleCoverMinPx(d), p.capsuleCoverMaxPx(d))

    /** Both displays use the playback state's elapsedRealtime time base, including seek to zero. */
    fun position(e: SeedlingExpanded, now: Long): Long {
        val dt = if (e.playing && e.positionAtElapsedMs > 0) (now - e.positionAtElapsedMs).coerceAtLeast(0L) else 0L
        val position = (e.positionMs.coerceAtLeast(0L).toDouble() + dt * e.playbackSpeed.toDouble()).toLong()
        return position.coerceIn(0L, e.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
    }

    const val FLIP_MS = 420L
    fun flipDegrees(age: Long): Float {
        val u = (age.toFloat() / FLIP_MS).coerceIn(0f, 1f)
        return 180f * u * u * (3f - 2f * u)
    }
}
