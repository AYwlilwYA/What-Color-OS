package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.RightBackHold
import org.junit.Assert.*
import org.junit.Test

class RightBackHoldTest {
    private val none = RightBackHold.NONE
    private fun both(test: RightBackHold.((Int) -> Float) -> Unit) {
        for (left in listOf(true, false)) {
            val edge = if (left) 0f else 1080f
            RightBackHold(left, edge, 3f).test { if (left) it * 3f else edge - it * 3f }
        }
    }

    @Test fun bothEdgesAllowDiagonalAndJitter() = both { x ->
        assertEquals(none, move(0, x(12), 700f, false))
        for ((i, distance) in listOf(47, 70, 109, 128, 121, 132, 122, 120).withIndex()) {
            assertEquals(580L, move(80L + i * 60L, x(distance), 740f + i * 32f, true))
        }
        assertFalse(ready(579, cycle))
        assertTrue(ready(580, cycle))
        assertTrue(displayed(2100, cycle))
        assertTrue(release(x(116), true))
        assertFalse(release(x(116), true))
    }

    @Test fun halfSecondAndGridAnimationAreBounded() {
        assertEquals(500L, RightBackHold.HOLD_MS)
        assertTrue(RightBackHold.gridScale(0) < .7f)
        assertEquals(1f, RightBackHold.gridScale(RightBackHold.gridStep(90)), .001f)
        assertEquals(RightBackHold.GRID_STEPS, RightBackHold.gridStep(5000))
    }

    @Test fun bothEdgesUseAllSelectableDelaysForEachPull() {
        assertEquals(37, RightBackHold.STEPS)
        for (ms in 150..2000 step 50) both { x ->
            val dueAt = 100L + ms
            assertEquals(dueAt, move(100, x(90), 800f, true, ms))
            val first = cycle
            assertFalse(ready(dueAt - 1, first))
            assertTrue(displayed(dueAt, first))
            assertEquals(none, move(dueAt + 10, x(34), 800f, true, ms))
            val second = dueAt + 50 + ms
            assertEquals(second, move(dueAt + 50, x(90), 800f, true, ms))
            assertFalse(ready(second, first))
            assertFalse(ready(second - 1, cycle))
            assertTrue(displayed(second, cycle))
            assertTrue(release(x(90), true))
        }
    }

    @Test fun hotChangeTakesEffectWhenRearmedWithoutMovingCurrentDeadline() = both { x ->
        assertEquals(2000L, move(0, x(95), 400f, true, 2000))
        assertEquals(2000L, move(50, x(96), 410f, true, 150))
        assertEquals(none, move(80, x(39), 410f, true, 150))
        assertEquals(250L, move(100, x(90), 410f, true, 150))
        assertFalse(displayed(249, cycle))
        assertTrue(displayed(250, cycle))
    }

    @Test fun malformedTimesAreBoundedAndAlignedWithSlider() {
        assertEquals(150, RightBackHold.normalize(Int.MIN_VALUE))
        assertEquals(150, RightBackHold.normalize(149))
        assertEquals(450, RightBackHold.normalize(499))
        assertEquals(500, RightBackHold.normalize(500))
        assertEquals(2000, RightBackHold.normalize(Int.MAX_VALUE))
    }

    @Test fun shallowPullAndWrongDirectionStayNative() = both { x ->
        for (distance in listOf(-5, 0, 12, 35, 44))
            assertEquals(none, move(10, x(distance), 700f, true))
        assertFalse(release(x(44), true))
    }

    @Test fun timerAloneNeverOpensPanel() = both { x ->
        move(0, x(85), 123f, true)
        assertTrue(ready(2010, cycle))
        assertFalse(release(x(85), true))
        assertFalse(displayed(2100, cycle))
    }

    @Test fun earlyReleaseKeepsBack() = both { x ->
        move(0, x(80), 800f, true)
        assertFalse(displayed(499, cycle))
        assertFalse(release(x(80), true))
    }

    @Test fun retreatRestoresArrowAndRequiresNewPullAndWait() = both { x ->
        move(0, x(128), 1000f, true)
        val first = cycle
        assertTrue(displayed(2030, first))
        assertEquals(none, move(2300, x(63), 1110f, false))
        assertEquals(none, move(5100, x(64), 1110f, true))
        assertEquals(none, move(6100, x(70), 1110f, true))
        assertEquals(6900L, move(6400, x(99), 1200f, true))
        assertFalse(ready(12000, first))
        assertFalse(displayed(12000, first))
        assertFalse(ready(6899, cycle))
        assertTrue(displayed(8420, cycle))
        assertTrue(release(x(99), true))
    }

    @Test fun waitingAtEdgeCannotRearm() = both { x ->
        move(0, x(150), 500f, true)
        assertTrue(displayed(2010, cycle))
        move(2050, x(4), 490f, false)
        assertEquals(none, move(6200, x(6), 490f, true))
        assertFalse(release(x(6), true))
    }

    @Test fun releaseCoordinatesCatchLastMomentRetreat() = both { x ->
        move(0, x(96), 500f, true)
        assertTrue(displayed(2010, cycle))
        assertFalse(release(x(3), true))
    }

    @Test fun stateChangeWhileStationaryRequiresAnotherPull() = both { x ->
        move(0, x(123), 800f, true)
        move(1300, x(100), 800f, false)
        assertEquals(none, move(4500, x(100), 810f, true))
        assertFalse(ready(4600, cycle))
    }

    @Test fun delayedArrowStartsWhenDrawn() = both { x ->
        assertEquals(none, move(80, x(72), 950f, false))
        assertEquals(610L, move(110, x(72), 950f, true))
        assertTrue(displayed(2125, cycle))
        assertTrue(release(x(72), true))
    }

    @Test fun cancellationIgnoresLateDrawing() = both { x ->
        move(110, x(72), 950f, true)
        cancel()
        assertFalse(displayed(2220, cycle))
        assertEquals(none, move(2450, x(75), 950f, true))
        assertFalse(release(x(75), true))
    }

    @Test fun invalidMotionNeverOpens() = both { x ->
        move(0, x(100), 800f, true)
        assertEquals(none, move(450, x(110), Float.NaN, true))
        assertFalse(displayed(2500, cycle))
    }

    @Test fun drawnGridMustStillBeActiveOnRelease() = both { x ->
        move(0, x(100), 800f, true)
        assertTrue(displayed(2100, cycle))
        assertFalse(release(x(100), false))
    }
}
