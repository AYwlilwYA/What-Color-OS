package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ClockSource
import com.coloros16.liquidglass.engine.MoonSceneHandoff
import com.coloros16.liquidglass.engine.SceneModeResolver
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SceneStateMapper
import com.coloros16.liquidglass.engine.ScreenMetrics
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionBridge
import com.coloros16.liquidglass.engine.TransitionClock
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneRelayContinuityTest {
    @Test fun lateWakeProgressCannotCancelAnUnlockButNewTransitionsCan() {
        val edge = TransitionEdge.LOCK_TO_HOME
        assertTrue(SceneStateMapper.lateWakeFrame(edge, "AOD", "LOCKSCREEN", "RUNNING", 37))
        assertTrue(SceneStateMapper.lateWakeFrame(edge, "DOZING", "LOCKSCREEN", "FINISHED", 115))
        assertFalse(SceneStateMapper.lateWakeFrame(edge, "AOD", "LOCKSCREEN", "STARTED", 37))
        assertFalse(SceneStateMapper.lateWakeFrame(edge, "AOD", "LOCKSCREEN", "CANCELED", 37))
        assertFalse(SceneStateMapper.lateWakeFrame(edge, "AOD", "LOCKSCREEN", "RUNNING", 801))
        assertFalse(SceneStateMapper.lateWakeFrame(edge, "LOCKSCREEN", "AOD", "RUNNING", 37))
        assertFalse(SceneStateMapper.lateWakeFrame(edge, "GONE", "LOCKSCREEN", "RUNNING", 37))
        assertFalse(SceneStateMapper.lateWakeFrame(TransitionEdge.AOD_TO_LOCK, "AOD", "LOCKSCREEN", "RUNNING", 37))
    }

    private val light = floatArrayOf(0f, 0f, -1f)

    @Test fun oneInteriorSampleResumesAtTheVisibleFrameOnEveryEdge() {
        for (edge in TransitionEdge.values()) {
            var now = 1000L
            val bridge = TransitionBridge(ScreenMetrics(1080f, 2376f, 3f), clock = TransitionClock { now })
            bridge.onSystemProgress(edge, 0.375f)
            assertTrue(bridge.ensurePlaying(edge, 800L))
            assertEquals(ClockSource.INTERNAL_TIMELINE, bridge.clock.state().source)
            assertEquals(0.375f, bridge.clock.state().t, 0f)
            assertEquals(0L, bridge.lastStartDelayMs)
            now += 100L
            assertTrue(bridge.advance())
            assertEquals(0.5f, bridge.clock.state().t, 0.0001f)
            now += 400L
            assertFalse(bridge.advance())
            assertEquals(1f, bridge.clock.state().t, 0f)
        }
    }

    @Test fun interruptedPumpDoesNotInsertSecondWakeDelay() {
        var now = 0L
        val bridge = TransitionBridge(ScreenMetrics(1080f, 2376f, 3f), clock = TransitionClock { now })
        bridge.onSystemProgress(TransitionEdge.LOCK_TO_AOD, 0.54f)
        assertTrue(bridge.ensurePlaying(TransitionEdge.AOD_TO_LOCK, 950L))
        now = 95L
        bridge.advance()
        assertEquals(0.1f, bridge.clock.state().t, 0.0001f)
    }

    @Test fun lateOverlayKeepsTheLastRenderedCameraUntilItCanFade() {
        val source = MoonSceneHandoff.Track()
        val overlay = MoonSceneHandoff.Track()
        source.update(TransitionEdge.AOD_TO_LOCK, 0.17f, 0.74f, 6, 2, light)
        val previous = source.frame.pose.pos.copyOf()
        val previousLight = source.frame.pose.light.copyOf()
        val previousFov = source.frame.fovDeg
        assertTrue(overlay.takeFrom(source))
        source.update(TransitionEdge.AOD_TO_LOCK, 0.66f, 0.1f, 6, 2, light)
        source.reset()
        assertTrue(overlay.update(TransitionEdge.LOCK_TO_HOME, 0.292f, 0f, 6, 2, light))
        assertArrayEquals(previous, overlay.frame.pose.pos, 0f)
        assertArrayEquals(previousLight, overlay.frame.pose.light, 0f)
        assertEquals(previousFov, overlay.frame.fovDeg, 0f)
        assertEquals(0.74f, overlay.alpha, 0f)
        assertTrue(overlay.update(TransitionEdge.LOCK_TO_HOME, 0.42f, 0f, 6, 2, light))
        assertTrue(overlay.alpha > 0f && overlay.alpha < 0.74f)
        assertFalse(previous.contentEquals(overlay.frame.pose.pos))
        assertFalse(overlay.update(TransitionEdge.LOCK_TO_HOME, 0.65f, 0f, 6, 2, light))
        assertEquals(0f, overlay.alpha, 0f)
    }

    @Test fun finishedHiddenAndEmptyCamerasCannotBeResurrected() {
        val source = MoonSceneHandoff.Track()
        val overlay = MoonSceneHandoff.Track()
        assertFalse(overlay.takeFrom(source))
        source.update(TransitionEdge.AOD_TO_LOCK, 0.6f, 0f, 6, 2, light)
        assertFalse(overlay.takeFrom(source))
        source.update(TransitionEdge.LOCK_TO_AOD, 1f, 1f, 6, 2, light)
        assertFalse(overlay.takeFrom(source))
    }

    @Test fun staleLockCannotReverseUnlockAndRepeatedSignalsDoNotPostponeCancellation() {
        val window = SceneModeResolver.UnlockWindow()
        val start = 10_000L
        val end = start + SystemSceneMotion.LOCK_TO_HOME_MS
        window.begin(start)
        assertEquals(SceneState.HOME, window.target(false, true, start + 40))
        window.begin(start + 100)
        assertEquals(1L, window.remaining(end - 1))
        assertEquals(SceneState.HOME, window.target(false, true, end - 1))
        assertEquals(SceneState.LOCK, window.target(false, true, end))
    }

    @Test fun sleepOrObservedUnlockLetsTheNextLockTakeEffectImmediately() {
        val window = SceneModeResolver.UnlockWindow()
        window.begin(1000L)
        assertEquals(SceneState.AOD, window.target(true, true, 1001L))
        assertEquals(SceneState.LOCK, window.target(false, true, 1002L))
        window.begin(1100L)
        assertEquals(SceneState.HOME, window.target(false, false, 1101L))
        assertEquals(SceneState.LOCK, window.target(false, true, 1102L))
    }
}
