package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.EdgeAction
import com.coloros16.liquidglass.engine.EdgeArbitrator
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeArbitratorTest {

    private val a = EdgeArbitrator()

    @Test
    fun idleAcceptsNewEdgeFromZero() {
        val d = a.decide(null, 0f, false, TransitionEdge.LOCK_TO_AOD, 1000L)
        assertEquals(EdgeAction.START, d.action)
        assertEquals(0f, d.startT, 1e-6f)
        assertTrue(d.accepted)
    }

    @Test
    fun sameEdgeRepeatedWithinDebounceIsDropped() {
        a.decide(null, 0f, false, TransitionEdge.LOCK_TO_HOME, 1000L)
        val d = a.decide(TransitionEdge.LOCK_TO_HOME, 0.1f, true, TransitionEdge.LOCK_TO_HOME, 1099L)
        assertEquals(EdgeAction.IGNORE, d.action)
        assertEquals("debounce", d.reason)
        assertFalse(d.accepted)
    }

    @Test
    fun sameEdgeOutsideDebounceWhilePlayingIsIgnoredNotRestarted() {
        a.decide(null, 0f, false, TransitionEdge.LOCK_TO_HOME, 1000L)
        val d = a.decide(TransitionEdge.LOCK_TO_HOME, 0.4f, true, TransitionEdge.LOCK_TO_HOME, 1300L)
        assertEquals(EdgeAction.IGNORE, d.action)
        assertEquals("same-edge", d.reason)
    }

    @Test
    fun reverseEdgeContinuesFromOneMinusT() {
        val d = a.decide(TransitionEdge.LOCK_TO_AOD, 0.4f, true, TransitionEdge.AOD_TO_LOCK, 1000L)
        assertEquals(EdgeAction.REVERSE, d.action)
        assertEquals(0.6f, d.startT, 1e-6f)
    }

    @Test
    fun reverseEdgeSettledAtOneStartsFromZero() {
        val d = a.decide(TransitionEdge.LOCK_TO_AOD, 1f, true, TransitionEdge.AOD_TO_LOCK, 1000L)
        assertEquals(EdgeAction.REVERSE, d.action)
        assertEquals(0f, d.startT, 1e-6f)
    }

    @Test
    fun sameDestinationOverwriteIsIgnoredWhilePlaying() {
        val d = a.decide(TransitionEdge.HOME_TO_AOD, 0.027f, true, TransitionEdge.LOCK_TO_AOD, 1000L)
        assertEquals(EdgeAction.IGNORE, d.action)
        assertEquals("same-dest", d.reason)
    }

    @Test
    fun sameDestinationCorrectionIsAllowedAfterSettle() {
        val d = a.decide(TransitionEdge.HOME_TO_AOD, 0.97f, true, TransitionEdge.LOCK_TO_AOD, 1000L)
        assertEquals(EdgeAction.START, d.action)
    }

    @Test
    fun relayEdgeTakesOverFromActiveDestination() {
        val d = a.decide(TransitionEdge.AOD_TO_LOCK, 0.3f, true, TransitionEdge.LOCK_TO_HOME, 1000L)
        assertEquals(EdgeAction.RELAY, d.action)
        assertEquals(0f, d.startT, 1e-6f)
    }

    @Test
    fun unrelatedEdgeCutsRunningEdge() {
        val d = a.decide(TransitionEdge.LOCK_TO_AOD, 0.3f, true, TransitionEdge.HOME_TO_LOCK, 1000L)
        assertEquals(EdgeAction.START, d.action)
        assertEquals("cut", d.reason)
    }

    @Test
    fun notPlayingActiveEdgeStartsFresh() {
        val d = a.decide(TransitionEdge.LOCK_TO_AOD, 0.3f, false, TransitionEdge.LOCK_TO_AOD, 1000L)
        assertEquals(EdgeAction.START, d.action)
        assertEquals(0f, d.startT, 1e-6f)
    }

    @Test
    fun reverseOfIsSymmetricForAllSixEdges() {
        for (edge in TransitionEdge.values()) {
            val reverse = EdgeArbitrator.reverseOf(edge)
            assertEquals("edge=$edge", edge, EdgeArbitrator.reverseOf(reverse))
        }
    }

    @Test
    fun resetClearsDebounceMemory() {
        a.decide(null, 0f, false, TransitionEdge.LOCK_TO_HOME, 1000L)
        a.reset()
        val d = a.decide(null, 0f, false, TransitionEdge.LOCK_TO_HOME, 1050L)
        assertEquals(EdgeAction.START, d.action)
    }
}
