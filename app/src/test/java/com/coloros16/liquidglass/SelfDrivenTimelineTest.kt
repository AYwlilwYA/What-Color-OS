package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SelfDrivenTimeline
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfDrivenTimelineTest {

    private fun timeline(): SelfDrivenTimeline = SelfDrivenTimeline { 0L }

    @Test
    fun startFromZeroAndFinishAtFullProgress() {
        val tl = timeline()
        assertTrue(tl.start(TransitionEdge.LOCK_TO_HOME, 1000L, now = 5000L))
        assertEquals(TransitionEdge.LOCK_TO_HOME, tl.activeEdge)
        assertTrue(tl.step(5500L))
        assertEquals(0.5f, tl.t, 1e-4f)
        assertFalse(tl.step(6000L))
        assertEquals(1f, tl.t, 1e-6f)
        assertNull(tl.activeEdge)
        assertEquals(SceneState.HOME, tl.currentState)
    }

    @Test
    fun reverseKeepsSameSpeedAndRemainingDistance() {
        val tl = timeline()
        assertTrue(tl.start(TransitionEdge.AOD_TO_LOCK, 1000L, startT = 0.6f, now = 0L))
        assertTrue(tl.step(200L))
        assertEquals(0.8f, tl.t, 1e-4f)
        assertFalse(tl.step(400L))
        assertEquals(1f, tl.t, 1e-6f)
        assertEquals(SceneState.LOCK, tl.currentState)
    }

    @Test
    fun startAtOneLandsImmediatelyWithoutPlaying() {
        val tl = timeline()
        assertFalse(tl.start(TransitionEdge.HOME_TO_AOD, 800L, startT = 1f, now = 0L))
        assertNull(tl.activeEdge)
        assertEquals(SceneState.AOD, tl.currentState)
        assertEquals(1f, tl.t, 1e-6f)
    }

    @Test
    fun stateCorrectionIsIgnoredWhilePlaying() {
        val tl = timeline()
        tl.setState(SceneState.LOCK)
        tl.start(TransitionEdge.LOCK_TO_AOD, 1000L, now = 0L)
        tl.setState(SceneState.HOME)
        assertEquals(SceneState.LOCK, tl.currentState)
        tl.step(1000L)
        assertEquals(SceneState.AOD, tl.currentState)
    }

    @Test
    fun finishLandsOnEdgeDestination() {
        val tl = timeline()
        tl.start(TransitionEdge.LOCK_TO_HOME, 1000L, now = 0L)
        tl.finish()
        assertEquals(1f, tl.t, 1e-6f)
        assertNull(tl.activeEdge)
        assertEquals(SceneState.HOME, tl.currentState)
    }

    @Test
    fun finishWithoutEdgeIsNoOp() {
        val tl = timeline()
        tl.setState(SceneState.LOCK)
        tl.finish()
        assertEquals(SceneState.LOCK, tl.currentState)
        assertEquals(0f, tl.t, 1e-6f)
    }

    @Test
    fun resetClearsProgressAndKeepsRequestedState() {
        val tl = timeline()
        tl.start(TransitionEdge.LOCK_TO_HOME, 1000L, now = 0L)
        tl.step(400L)
        tl.reset(SceneState.LOCK)
        assertNull(tl.activeEdge)
        assertFalse(tl.playing)
        assertEquals(0f, tl.t, 1e-6f)
        assertEquals(SceneState.LOCK, tl.currentState)
    }

    @Test
    fun stepWithoutEdgeDoesNotMove() {
        val tl = timeline()
        assertFalse(tl.step(999L))
        assertEquals(0f, tl.t, 1e-6f)
    }

    @Test
    fun durationIsClampedToPositive() {
        val tl = timeline()
        tl.start(TransitionEdge.LOCK_TO_HOME, 0L, now = 0L)
        assertTrue(tl.durationMs >= 1L)
        assertTrue(tl.step(0L))
        assertFalse(tl.step(1L))
    }
}
