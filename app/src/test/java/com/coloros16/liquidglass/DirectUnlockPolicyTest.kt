package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.DirectUnlockPolicy
import com.coloros16.liquidglass.engine.DirectUnlockPolicy.Paint
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectUnlockPolicyTest {
    private fun wakeThenUnlock() = DirectUnlockPolicy().apply {
        note(TransitionEdge.AOD_TO_LOCK, 8449)
        note(TransitionEdge.LOCK_TO_HOME, 8752)
        note(TransitionEdge.LOCK_TO_HOME, 8818)
    }

    @Test fun oldWakeSamplesCannotRecreateTheWallpaperAfterUnlock() {
        val gate = wakeThenUnlock()
        for (state in listOf("STARTED", "RUNNING", "FINISHED")) {
            assertTrue(gate.staleWake("DOZING", "LOCKSCREEN", state, 0.970f, 8841))
            assertTrue(gate.staleWake("AOD", "LOCKSCREEN", state, 0.150f, 8841))
        }
        gate.note(null, 8997)
        assertEquals(Paint.HIDDEN, DirectUnlockPolicy.paint(gate.active(9147), false, false))
        assertTrue(gate.active(9552))
        assertFalse(gate.active(9553))
    }

    @Test fun directUnlockOnlyTransfersAnAlreadyVisibleClock() {
        val gate = wakeThenUnlock()
        assertEquals(Paint.CLOCK_ONLY, DirectUnlockPolicy.paint(gate.active(8900), true, true))
        assertEquals(Paint.HIDDEN, DirectUnlockPolicy.paint(gate.active(8900), true, false))
        assertEquals(Paint.HIDDEN, DirectUnlockPolicy.paint(gate.active(8900), false, true))
    }

    @Test fun delayedOrManualUnlockKeepsNormalVisibleSource() {
        val gate = DirectUnlockPolicy()
        gate.note(TransitionEdge.LOCK_TO_HOME, 100)
        assertEquals(Paint.NORMAL, DirectUnlockPolicy.paint(gate.active(101), true, true))
        gate.note(TransitionEdge.AOD_TO_LOCK, 1000)
        gate.note(TransitionEdge.LOCK_TO_HOME, 3200)
        assertFalse(gate.active(3200))
        assertEquals(Paint.NORMAL, DirectUnlockPolicy.paint(gate.active(3200), true, false))
        assertEquals(Paint.HIDDEN, DirectUnlockPolicy.paint(gate.active(3200), false, false))
    }

    @Test fun legitimateStartCancellationAndRelockPassThrough() {
        val gate = wakeThenUnlock()
        assertFalse(gate.staleWake("DOZING", "LOCKSCREEN", "STARTED", 0f, 8841))
        assertFalse(gate.staleWake("DOZING", "LOCKSCREEN", "CANCELED", 0.97f, 8841))
        assertFalse(gate.staleWake("DOZING", "LOCKSCREEN", "RUNNING", Float.NaN, 8841))
        assertFalse(gate.staleWake("GONE", "LOCKSCREEN", "RUNNING", 0.8f, 8841))
        assertFalse(gate.staleWake("LOCKSCREEN", "DOZING", "RUNNING", 0.3f, 8841))
        for (edge in listOf(TransitionEdge.HOME_TO_LOCK, TransitionEdge.LOCK_TO_AOD, TransitionEdge.HOME_TO_AOD)) {
            val interrupted = wakeThenUnlock()
            interrupted.note(edge, 8842)
            assertFalse(interrupted.active(8843))
        }
        gate.reset()
        assertFalse(gate.active(8843))
    }
}
