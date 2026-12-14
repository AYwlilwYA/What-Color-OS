package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.*
import org.junit.Assert.*
import org.junit.Test

class SeedlingCompactMotionTest {
    private val p = SeedlingLayoutParams()
    private val motion = SeedlingCompactMotion

    @Test fun centerPunchIsStationaryAsSatelliteAppears() {
        for (d in listOf(1f, 2.625f, 3.5f)) for (sw in listOf(240, 320, 412, 600)) {
            val width = sw * d
            val hole = SeedlingCutoutGeometry.Hole(width / 2 - 7*d, 8*d, width / 2 + 7*d, 22*d, width)
            val cover = motion.coverSize(p, d)
            val w = SeedlingCutoutGeometry.compactMediaWidth(hole, p.mediaGapPx(d), p.mediaPadPx(d), cover/2, 20*d)
            for (count in 1..9) {
                val g = motion.group(width, w, hole, p, d, true, count)
                assertEquals(hole.left - p.mediaGapPx(d), g.left + p.mediaPadPx(d) + cover, .001f)
                assertEquals(hole.right + p.mediaGapPx(d), g.left + g.width - p.mediaPadPx(d) - 20*d, .001f)
                assertEquals(w, g.width, .001f)
                assertFalse(g.satelliteLeft)
                assertTrue(g.left + w + 37*d <= width)
            }
        }
    }

    @Test fun mirrorSideCameraAndKeepAccessoryInsideScreen() {
        for (left in listOf(22f, 324f)) {
            val hole = SeedlingCutoutGeometry.Hole(left, 10f, left + 14, 24f, 360f)
            val g = motion.group(360f, 92f, hole, p, 1f, true, 3)
            assertEquals(left > 180, g.satelliteLeft)
            if (g.satelliteLeft) {
                assertEquals(hole.right + 14, g.left + g.width, .001f)
                assertTrue(g.left >= 37f)
            } else {
                assertEquals(hole.left - 14, g.left, .001f)
                assertTrue(360 - g.left - g.width >= 37f)
            }
        }
    }

    @Test fun freeGroupCentersAndReservesBothBrackets() {
        for (n in 1..4) {
            val g = motion.group(320f, 450f, null, p, 1f, false, n)
            val span = g.width + if (n >= 2) 29f else 0f
            assertEquals(160f, g.left + span / 2, .001f)
            if (n >= 3) assertEquals(8f, g.left, .001f)
        }
    }

    @Test fun longTextTrimsOnlyAtFarEdge() {
        val hole = SeedlingCutoutGeometry.Hole(153f, 6f, 167f, 20f, 320f)
        val g = motion.group(320f, 260f, hole, p, 1f, false, 3)
        assertEquals(115f, g.left, .001f)
        assertEquals(283f, g.left + g.width, .001f)
    }

    @Test fun playbackUsesSpeedPauseSeekAndBounds() {
        val e = SeedlingExpanded(playing = true, positionMs = 200, positionAtElapsedMs = 1000,
            durationMs = 5000, playbackSpeed = 1.5f)
        assertEquals(200L, motion.position(e, 500))
        assertEquals(1700L, motion.position(e, 2000))
        assertEquals(200L, motion.position(e.copy(playing = false), 2000))
        assertEquals(5000L, motion.position(e, 9000))
        assertEquals(0L, motion.position(e.copy(playbackSpeed = -1f), 2000))
        assertEquals(0L, motion.position(e.copy(positionMs = -1L, positionAtElapsedMs = 0), 100000))
    }

    @Test fun demoSkipResetsThenPauseFreezesAndResumeContinues() {
        var a = requireNotNull(SeedlingDemoCards.create("media", 1000L))
        for (i in 1..5) {
            val now = 1000L + 50 * i
            val track = a.expanded.title
            a = requireNotNull(SeedlingDemoCards.act(a, "next", now))
            assertNotEquals(track, a.expanded.title)
            assertEquals(0L, motion.position(a.expanded, now))
        }
        a = requireNotNull(SeedlingDemoCards.act(a, "play_pause", 2250L))
        assertEquals(1000L, motion.position(a.expanded, 11250L))
        a = requireNotNull(SeedlingDemoCards.act(a, "play_pause", 11250L))
        assertEquals(1500L, motion.position(a.expanded, 11750L))
    }

    @Test fun flipExchangesFacesAtHalfTimeAndStops() {
        assertEquals(0f, motion.flipDegrees(-1), .001f)
        assertEquals(90f, motion.flipDegrees(motion.FLIP_MS / 2), .001f)
        assertEquals(180f, motion.flipDegrees(motion.FLIP_MS + 1), .001f)
        for (i in 0L until motion.FLIP_MS) assertTrue(motion.flipDegrees(i + 1) >= motion.flipDegrees(i))
    }
}
