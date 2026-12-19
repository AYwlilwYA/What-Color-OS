package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.RightBackHold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RightBackHoldTest {
    private val hold = RightBackHold(12f)
    private fun move(time: Long, x: Float = 940f, y: Float = 400f, arrow: Boolean = true) =
        hold.move(time, x, y, right = true, arrow = arrow)

    @Test fun arrowStartsClockInsteadOfTouchDown() {
        assertEquals(RightBackHold.NONE, move(0, arrow = false))
        val due = move(700)
        assertEquals(2700L, due)
        assertFalse(hold.ready(2699, due))
        assertTrue(hold.ready(2700, due))
    }

    @Test fun leftEdgeCannotArm() {
        assertEquals(RightBackHold.NONE, hold.move(0, 20f, 20f, false, true))
        assertFalse(hold.finish(2200, 2000, true))
    }

    @Test fun minorJitterDoesNotStarveTimeout() {
        assertEquals(2000L, move(0))
        assertEquals(2000L, move(1600, 943f, 404f))
        assertTrue(hold.finish(2000, 2000, true))
        assertTrue(hold.consumed)
    }

    @Test fun sustainedTravelRestartsClockAndStaleTaskCannotCommit() {
        val first = move(0)
        val second = move(1800, 870f)
        assertEquals(3800L, second)
        assertFalse(hold.finish(4000, first, true))
        assertTrue(hold.finish(4000, second, true))
    }

    @Test fun upOrCancelPreservesNormalReturn() {
        val due = move(100)
        hold.cancel()
        assertFalse(hold.finish(2100, due, true))
        assertFalse(hold.consumed)
    }

    @Test fun exitArrowAbandonsGesture() {
        val due = move(0)
        assertEquals(RightBackHold.NONE, move(1400, arrow = false))
        assertEquals(RightBackHold.NONE, move(1500))
        assertFalse(hold.ready(5000, due))
    }

    @Test fun failedSurfaceNeverSwallowsBackOrRetries() {
        val due = move(0)
        assertFalse(hold.finish(2000, due, false))
        assertFalse(hold.consumed)
        assertFalse(hold.finish(2001, due, true))
    }

    @Test fun showingIsOneShotAndStaysConsumedThroughRelease() {
        val due = move(0)
        assertTrue(hold.finish(2000, due, true))
        assertFalse(hold.finish(4000, due, true))
        assertEquals(RightBackHold.NONE, move(4000))
        hold.cancel()
        assertTrue(hold.consumed)
    }

    @Test fun malformedMotionAbandonsGesture() {
        val due = move(0)
        assertEquals(RightBackHold.NONE, move(100, Float.NaN))
        assertFalse(hold.ready(2100, due))
    }
}
