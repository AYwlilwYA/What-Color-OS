package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.MoonLandingGate
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 月球落地点读取时机：每条边只读一次，边内逐帧不读，同边重播必须重读。
 */
class MoonLandingGateContractTest {

    private val edge = TransitionEdge.AOD_TO_LOCK

    @Test
    fun firstEdgeFires() {
        assertTrue(MoonLandingGate().due(edge, 0f))
    }

    @Test
    fun sameEdgeProgressingDoesNotFire() {
        val g = MoonLandingGate()
        assertTrue(g.due(edge, 0f))
        assertFalse(g.due(edge, 0.1f))
        assertFalse(g.due(edge, 0.9f))
        assertFalse(g.due(edge, 1f))
    }

    @Test
    fun sameEdgeReplayFires() {
        val g = MoonLandingGate()
        assertTrue(g.due(edge, 0f))
        assertFalse(g.due(edge, 1f))
        assertTrue(g.due(edge, 0f))
    }

    @Test
    fun edgeChangeFires() {
        val g = MoonLandingGate()
        assertTrue(g.due(TransitionEdge.AOD_TO_LOCK, 1f))
        assertTrue(g.due(TransitionEdge.LOCK_TO_HOME, 0f))
        assertTrue(g.due(TransitionEdge.AOD_TO_LOCK, 0f))
    }

    @Test
    fun nullEdgeThenSameEdgeFires() {
        val g = MoonLandingGate()
        assertTrue(g.due(edge, 0.5f))
        assertFalse(g.due(null, 0f))
        assertTrue(g.due(edge, 0.5f))
    }

    @Test
    fun resetFiresNextFrame() {
        val g = MoonLandingGate()
        assertTrue(g.due(edge, 0.5f))
        g.reset()
        assertTrue(g.due(edge, 0.5f))
    }

    @Test
    fun smallJitterDoesNotFire() {
        val g = MoonLandingGate()
        assertTrue(g.due(edge, 0.5f))
        assertFalse(g.due(edge, 0.4f))
    }

    @Test
    fun largeBackwardJumpFires() {
        val g = MoonLandingGate()
        assertTrue(g.due(edge, 0.9f))
        assertTrue(g.due(edge, 0.3f))
    }
}
