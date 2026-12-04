package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.Easing
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SceneTimeline
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Test

class SceneTimelineTest {

    private fun u(edge: TransitionEdge?, t: Float, state: SceneState = SceneState.AOD): Float =
        SceneTimeline.uOf(edge, t, state, Easing.LINEAR)

    @Test
    fun staticStatesSitOnTheirAnchors() {
        assertEquals(0f, u(null, 0f, SceneState.AOD), 1e-6f)
        assertEquals(0.5f, u(null, 0f, SceneState.LOCK), 1e-6f)
        assertEquals(1f, u(null, 0f, SceneState.HOME), 1e-6f)
    }

    @Test
    fun aodToLockCoversFirstHalf() {
        assertEquals(0f, u(TransitionEdge.AOD_TO_LOCK, 0f), 1e-6f)
        assertEquals(0.25f, u(TransitionEdge.AOD_TO_LOCK, 0.5f), 1e-6f)
        assertEquals(0.5f, u(TransitionEdge.AOD_TO_LOCK, 1f), 1e-6f)
    }

    @Test
    fun lockToAodIsTheReverseHalf() {
        assertEquals(0.5f, u(TransitionEdge.LOCK_TO_AOD, 0f), 1e-6f)
        assertEquals(0.25f, u(TransitionEdge.LOCK_TO_AOD, 0.5f), 1e-6f)
        assertEquals(0f, u(TransitionEdge.LOCK_TO_AOD, 1f), 1e-6f)
    }

    @Test
    fun lockToHomeCoversSecondHalf() {
        assertEquals(0.5f, u(TransitionEdge.LOCK_TO_HOME, 0f), 1e-6f)
        assertEquals(0.75f, u(TransitionEdge.LOCK_TO_HOME, 0.5f), 1e-6f)
        assertEquals(1f, u(TransitionEdge.LOCK_TO_HOME, 1f), 1e-6f)
    }

    @Test
    fun homeToLockIsTheReverseHalf() {
        assertEquals(1f, u(TransitionEdge.HOME_TO_LOCK, 0f), 1e-6f)
        assertEquals(0.75f, u(TransitionEdge.HOME_TO_LOCK, 0.5f), 1e-6f)
        assertEquals(0.5f, u(TransitionEdge.HOME_TO_LOCK, 1f), 1e-6f)
    }

    @Test
    fun aodToHomeSpansWholeTimeline() {
        assertEquals(0f, u(TransitionEdge.AOD_TO_HOME, 0f), 1e-6f)
        assertEquals(0.5f, u(TransitionEdge.AOD_TO_HOME, 0.5f), 1e-6f)
        assertEquals(1f, u(TransitionEdge.AOD_TO_HOME, 1f), 1e-6f)
    }

    @Test
    fun homeToAodSpansWholeTimelineBackwards() {
        assertEquals(1f, u(TransitionEdge.HOME_TO_AOD, 0f), 1e-6f)
        assertEquals(0.5f, u(TransitionEdge.HOME_TO_AOD, 0.5f), 1e-6f)
        assertEquals(0f, u(TransitionEdge.HOME_TO_AOD, 1f), 1e-6f)
    }

    @Test
    fun joiningEdgesMeetAtLockAnchor() {
        assertEquals(
            u(TransitionEdge.AOD_TO_LOCK, 1f),
            u(TransitionEdge.LOCK_TO_HOME, 0f),
            1e-6f,
        )
        assertEquals(
            u(TransitionEdge.HOME_TO_LOCK, 1f),
            u(TransitionEdge.LOCK_TO_AOD, 0f),
            1e-6f,
        )
    }

    @Test
    fun timelineEdgeSwitchesAtLockAnchor() {
        assertEquals(TransitionEdge.AOD_TO_LOCK, SceneTimeline.edgeAt(0f))
        assertEquals(TransitionEdge.AOD_TO_LOCK, SceneTimeline.edgeAt(0.49f))
        assertEquals(TransitionEdge.LOCK_TO_HOME, SceneTimeline.edgeAt(0.5f))
        assertEquals(TransitionEdge.LOCK_TO_HOME, SceneTimeline.edgeAt(1f))
    }

    @Test
    fun timelineLocalTMapsBothSegments() {
        assertEquals(0f, SceneTimeline.localT(0f), 1e-6f)
        assertEquals(0.5f, SceneTimeline.localT(0.25f), 1e-6f)
        assertEquals(0f, SceneTimeline.localT(0.5f), 1e-6f)
        assertEquals(0.5f, SceneTimeline.localT(0.75f), 1e-6f)
        assertEquals(1f, SceneTimeline.localT(1f), 1e-6f)
    }

    @Test
    fun scrubPicksDirectedEdgeByMovement() {
        assertEquals(TransitionEdge.AOD_TO_LOCK, SceneTimeline.scrubEdgeAt(0.3f, towardAod = false))
        assertEquals(TransitionEdge.LOCK_TO_AOD, SceneTimeline.scrubEdgeAt(0.3f, towardAod = true))
        assertEquals(TransitionEdge.LOCK_TO_HOME, SceneTimeline.scrubEdgeAt(0.7f, towardAod = false))
        assertEquals(TransitionEdge.HOME_TO_LOCK, SceneTimeline.scrubEdgeAt(0.7f, towardAod = true))
        assertEquals(TransitionEdge.LOCK_TO_AOD, SceneTimeline.scrubEdgeAt(0.5f, towardAod = true))
        assertEquals(TransitionEdge.LOCK_TO_HOME, SceneTimeline.scrubEdgeAt(0.5f, towardAod = false))
    }

    @Test
    fun scrubLocalTIsComplementWhenReversing() {
        for (p in listOf(0f, 0.1f, 0.25f, 0.49f)) {
            assertEquals(p / 0.5f, SceneTimeline.scrubLocalT(p, towardAod = false), 1e-6f)
            assertEquals(1f - p / 0.5f, SceneTimeline.scrubLocalT(p, towardAod = true), 1e-6f)
        }
        for (p in listOf(0.75f, 1f)) {
            val t = (p - 0.5f) / 0.5f
            assertEquals(t, SceneTimeline.scrubLocalT(p, towardAod = false), 1e-6f)
            assertEquals(1f - t, SceneTimeline.scrubLocalT(p, towardAod = true), 1e-6f)
        }
        // 锁屏锚点两向都落在锁屏：朝息屏取 LOCK_TO_AOD 起点，朝锁屏取 LOCK_TO_HOME 起点。
        assertEquals(0f, SceneTimeline.scrubLocalT(0.5f, towardAod = true), 1e-6f)
        assertEquals(0f, SceneTimeline.scrubLocalT(0.5f, towardAod = false), 1e-6f)
    }

    @Test
    fun timelineLocalTIsClamped() {
        assertEquals(0f, SceneTimeline.localT(-1f), 1e-6f)
        assertEquals(1f, SceneTimeline.localT(2f), 1e-6f)
    }

    @Test
    fun progressIsClamped() {
        assertEquals(0f, u(TransitionEdge.AOD_TO_LOCK, -1f), 1e-6f)
        assertEquals(0.5f, u(TransitionEdge.AOD_TO_LOCK, 2f), 1e-6f)
    }
}
