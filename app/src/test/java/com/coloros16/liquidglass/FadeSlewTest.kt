package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.FadeSlew
import org.junit.Assert.assertEquals
import org.junit.Test

class FadeSlewTest {

    @Test
    fun targetAboveDisplayedSnapsUp() {
        assertEquals(1f, FadeSlew.step(0.2f, 1f, 16f), 1e-6f)
        assertEquals(0.7f, FadeSlew.step(0.4f, 0.7f, 16f), 1e-6f)
    }

    @Test
    fun downwardMovesByFrameInterval() {
        assertEquals(1f - 16f / 84f, FadeSlew.step(1f, 0f, 16f), 1e-6f)
        assertEquals(1f - 8f / 84f, FadeSlew.step(1f, 0f, 8f), 1e-6f)
    }

    @Test
    fun zeroIntervalHolds() {
        assertEquals(0.6f, FadeSlew.step(0.6f, 0f, 0f), 1e-6f)
    }

    @Test
    fun longStallClampedToOneStep() {
        assertEquals(1f - FadeSlew.MAX_STEP_MS / 84f, FadeSlew.step(1f, 0f, 500f), 1e-6f)
    }

    @Test
    fun neverOvershootsTarget() {
        assertEquals(0f, FadeSlew.step(0.1f, 0f, 64f), 1e-6f)
    }

    @Test
    fun windowReachesZeroInCatchUpTime() {
        var v = 1f
        var elapsed = 0f
        while (v > 0f && elapsed < 200f) {
            v = FadeSlew.step(v, 0f, 16f)
            elapsed += 16f
        }
        assertEquals(0f, v, 1e-6f)
        assertEquals(84f, elapsed, 16f)
    }

    @Test
    fun zeroWindowGuarded() {
        assertEquals(0f, FadeSlew.step(1f, 0f, 16f, 0f), 1e-6f)
    }
}
