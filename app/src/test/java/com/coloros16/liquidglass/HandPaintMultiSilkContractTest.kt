package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.HandPaintGeometry
import com.coloros16.liquidglass.engine.HandPaintPoint
import com.coloros16.liquidglass.engine.HandPaintSilk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandPaintMultiSilkContractTest {

    private fun silk(id: Int, frames: Int, points: Int) = HandPaintSilk(
        id = id,
        enabled = true,
        mirror = true,
        rotates = 5,
        spirals = 1,
        brushLineWidth = 1f,
        centerX = 504f,
        centerY = 504f,
        points = List(points) { HandPaintPoint(it.toFloat(), it.toFloat(), 0f, 1f, 0f, 0.2f) },
        totalFrames = frames,
    )

    @Test
    fun windowsFollowDeclaredFrameCounts() {
        val windows = HandPaintGeometry.silkWindows(listOf(silk(0, 69, 100), silk(1, 51, 80), silk(2, 51, 80)))
        assertEquals(3, windows.size)
        assertEquals(0, windows[0].startFrame)
        assertEquals(69, windows[0].frames)
        assertEquals(69, windows[1].startFrame)
        assertEquals(51, windows[1].frames)
        assertEquals(120, windows[2].startFrame)
        assertEquals(51, windows[2].frames)
        assertEquals(171, windows.sumOf { it.frames })
    }

    @Test
    fun singleSilkKeepsWholeTimeline() {
        val windows = HandPaintGeometry.silkWindows(listOf(silk(0, 117, 500)))
        assertEquals(1, windows.size)
        assertEquals(0, windows[0].startFrame)
        assertEquals(117, windows[0].frames)
        assertEquals(117, HandPaintGeometry.totalFrames(listOf(silk(0, 117, 500))))
    }

    @Test
    fun silkProgressIsSequentialNotConcurrent() {
        val silks = listOf(silk(0, 69, 100), silk(1, 51, 80))
        val windows = HandPaintGeometry.silkWindows(silks)
        val total = HandPaintGeometry.totalFrames(silks)

        // 第一条刚播完时，第二条尚未开始
        val atFirstEnd = 69f / total
        assertEquals(1f, HandPaintGeometry.silkProgress(atFirstEnd, windows[0], total), 1e-4f)
        assertEquals(0f, HandPaintGeometry.silkProgress(atFirstEnd, windows[1], total), 1e-4f)

        // 终点两条都满
        assertEquals(1f, HandPaintGeometry.silkProgress(1f, windows[0], total), 1e-4f)
        assertEquals(1f, HandPaintGeometry.silkProgress(1f, windows[1], total), 1e-4f)
    }

    @Test
    fun silkProgressNeverGoesBackwards() {
        val silks = listOf(silk(0, 30, 50), silk(1, 20, 40))
        val windows = HandPaintGeometry.silkWindows(silks)
        val total = HandPaintGeometry.totalFrames(silks)
        var prev = -1f
        var i = 0
        while (i <= 100) {
            val p = i / 100f
            val drawn = silks.indices.sumOf {
                drawnCountOf(
                    HandPaintGeometry.silkProgress(p, windows[it], total),
                    silks[it].points.size,
                )
            }
            assertTrue("progress $p drew $drawn < $prev", drawn >= prev)
            prev = drawn.toFloat()
            i++
        }
    }

    @Test
    fun totalFramesFallsBackToPointsWhenMissing() {
        val noFrames = listOf(silk(0, 0, 120), silk(1, 0, 80))
        assertEquals(200, HandPaintGeometry.totalFrames(noFrames))
        val windows = HandPaintGeometry.silkWindows(noFrames)
        assertEquals(200, windows.sumOf { it.frames })
        assertEquals(0, windows[0].startFrame)
        assertEquals(120, windows[0].frames)
    }

    @Test
    fun emptyAndDegenerateInputsAreSafe() {
        assertEquals(0, HandPaintGeometry.totalFrames(emptyList()))
        assertTrue(HandPaintGeometry.silkWindows(emptyList()).isEmpty())
        val zero = listOf(silk(0, 0, 0), silk(1, 0, 0))
        val windows = HandPaintGeometry.silkWindows(zero)
        assertEquals(2, windows.size)
        assertTrue(windows.all { it.frames >= 1 })
    }

    @Test
    fun windowsAreContiguousAndCoverTotal() {
        val silks = listOf(silk(0, 69, 100), silk(1, 51, 80), silk(2, 51, 80))
        val windows = HandPaintGeometry.silkWindows(silks)
        var cursor = 0
        for (w in windows) {
            assertEquals(cursor, w.startFrame)
            cursor += w.frames
        }
        assertEquals(HandPaintGeometry.totalFrames(silks), cursor)
    }

    private fun drawnCountOf(progress: Float, total: Int): Int =
        (progress.coerceIn(0f, 1f) * total).toInt().coerceIn(0, total)
}
