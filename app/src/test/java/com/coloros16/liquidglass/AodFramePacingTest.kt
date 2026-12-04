package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodFramePacing
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AodFramePacingTest {

    private val vsync120 = 8_333_333L
    private val vsync60 = 16_666_667L

    @Test
    fun firstFrameIsDue() {
        assertTrue(AodFramePacing.due(0L, 123_456_789L))
    }

    @Test
    fun secondVsyncAt120HzIsNotDue() {
        val t = 1_000_000_000L
        assertFalse(AodFramePacing.due(t, t + vsync120))
    }

    @Test
    fun everyOtherVsyncAt120HzIsDue() {
        val t = 1_000_000_000L
        assertTrue(AodFramePacing.due(t, t + vsync120 * 2))
    }

    @Test
    fun everyVsyncAt60HzIsDue() {
        val t = 1_000_000_000L
        assertTrue(AodFramePacing.due(t, t + vsync60))
    }

    @Test
    fun everyVsyncAt90HzIsDue() {
        val t = 1_000_000_000L
        assertTrue(AodFramePacing.due(t, t + 11_111_111L))
    }

    @Test
    fun gapBoundaryIsDue() {
        val t = 1_000_000_000L
        assertTrue(AodFramePacing.due(t, t + AodFramePacing.MIN_FRAME_GAP_NANOS))
        assertFalse(AodFramePacing.due(t, t + AodFramePacing.MIN_FRAME_GAP_NANOS - 1L))
    }

    @Test
    fun timeGoingBackwardsIsDue() {
        val t = 1_000_000_000L
        assertTrue(AodFramePacing.due(t, t - vsync120))
    }

    @Test
    fun sameInstantIsNotDue() {
        val t = 1_000_000_000L
        assertFalse(AodFramePacing.due(t, t))
    }

    @Test
    fun steady120HzYieldsEvenTwoVsyncCadence() {
        var last = 0L
        var t = 1_000_000_000L
        val pumped = ArrayList<Long>()
        repeat(10) {
            if (AodFramePacing.due(last, t)) {
                pumped.add(t)
                last = t
            }
            t += vsync120
        }
        assertTrue("pumped=$pumped", pumped.size == 5)
        for (i in 1 until pumped.size) {
            assertTrue(
                "gap=${pumped[i] - pumped[i - 1]}",
                pumped[i] - pumped[i - 1] == vsync120 * 2,
            )
        }
    }
}
