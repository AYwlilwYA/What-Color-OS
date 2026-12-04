package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.FlipGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipGuardTest {

    @Test
    fun firstDecisionAppliesImmediately() {
        val g = FlipGuard(minHoldMs = 350)
        assertTrue(g.decide(true, 0))
        assertFalse(FlipGuard().decide(false, 0))
    }

    @Test
    fun singleOutlierDoesNotFlip() {
        val g = FlipGuard(minHoldMs = 350)
        g.decide(false, 0)
        assertFalse(g.decide(true, 750))
        assertFalse(g.decide(false, 1500))
    }

    @Test
    fun secondConsecutiveOutlierFlipsAfterHold() {
        val g = FlipGuard(minHoldMs = 350)
        g.decide(false, 0)
        assertFalse(g.decide(true, 750))
        assertTrue(g.decide(true, 1500))
    }

    @Test
    fun outlierBelowHoldDoesNotFlip() {
        val g = FlipGuard(minHoldMs = 350)
        g.decide(false, 0)
        assertFalse(g.decide(true, 750))
        assertFalse(g.decide(true, 900))
        assertTrue(g.decide(true, 1200))
    }

    @Test
    fun seedInitializesWithoutHistory() {
        val g = FlipGuard(minHoldMs = 350)
        assertFalse(g.decide(true, 0, seed = false))
        assertTrue(g.decide(true, 750))
    }

    @Test
    fun resetForgetsHistory() {
        val g = FlipGuard(minHoldMs = 350)
        g.decide(false, 0)
        g.reset()
        assertTrue(g.decide(true, 100))
    }
}
