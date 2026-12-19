package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SceneStateMapper
import com.coloros16.liquidglass.engine.AodClockEntry
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.*
import org.junit.Test

class AodSignalContinuityTest {
    @Test fun changesFaceAtEqualWeight() {
        val edge = TransitionEdge.LOCK_TO_AOD
        assertEquals(0f, AodClockEntry.faceBlend(edge, 0f), 0f)
        assertEquals(.5f, AodClockEntry.faceBlend(edge, .5f), .001f)
        assertEquals(0f, AodClockEntry.faceBlend(edge, 1f), 0f)
        assertEquals(0f, AodClockEntry.faceBlend(TransitionEdge.AOD_TO_HOME, .5f), 0f)
    }

    @Test fun goneDuringSleepKeepsItsOriginalScene() {
        val edge = TransitionEdge.HOME_TO_AOD
        assertTrue(SceneStateMapper.retainOrigin(edge, "GONE", "DOZING", 280L))
        assertFalse(SceneStateMapper.retainOrigin(edge, "LOCKSCREEN", "AOD", 280L))
        assertFalse(SceneStateMapper.retainOrigin(edge, "GONE", "AOD", 1501L))
        assertFalse(SceneStateMapper.retainOrigin(edge, "GONE", "LOCKSCREEN", 280L))
    }

    @Test fun directUnlockCannotReplayTheLockClock() {
        val sleep = TransitionEdge.HOME_TO_AOD
        val unlock = TransitionEdge.AOD_TO_HOME
        assertTrue(SceneStateMapper.suppressDuplicate(sleep, TransitionEdge.HOME_TO_LOCK, 280L))
        assertTrue(SceneStateMapper.suppressDuplicate(unlock, TransitionEdge.LOCK_TO_HOME, 175L))
        assertFalse(SceneStateMapper.suppressDuplicate(sleep, TransitionEdge.LOCK_TO_HOME, 100L))
        assertFalse(SceneStateMapper.suppressDuplicate(unlock, TransitionEdge.LOCK_TO_HOME, 2000L))
    }
}
