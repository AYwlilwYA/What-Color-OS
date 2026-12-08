package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodClockEntry
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AodClockEntryTest {

    private val lockToAod = SystemSceneMotion.LOCK_TO_AOD_MS
    private val homeToAod = SystemSceneMotion.HOME_TO_AOD_MS

    @Test
    fun onlyEdgesEndingAtAodAreEntering() {
        assertTrue(AodClockEntry.entering(TransitionEdge.LOCK_TO_AOD))
        assertTrue(AodClockEntry.entering(TransitionEdge.HOME_TO_AOD))
        assertFalse(AodClockEntry.entering(TransitionEdge.AOD_TO_LOCK))
        assertFalse(AodClockEntry.entering(TransitionEdge.AOD_TO_HOME))
        assertFalse(AodClockEntry.entering(TransitionEdge.LOCK_TO_HOME))
        assertFalse(AodClockEntry.entering(TransitionEdge.HOME_TO_LOCK))
    }

    @Test
    fun progressSlowsDownWhenEdgeShorterThanClock() {
        assertEquals(0f, AodClockEntry.progress(0f, lockToAod), 0.0001f)
        assertEquals(0.25f, AodClockEntry.progress(0.5f, lockToAod), 0.0001f)
        assertEquals(0.5f, AodClockEntry.progress(1f, lockToAod), 0.0001f)
    }

    @Test
    fun progressClampsWhenEdgeLongerThanClock() {
        val longEdge = 2000L
        assertEquals(1f, AodClockEntry.progress(1f, longEdge), 0.0001f)
        assertEquals(1f, AodClockEntry.progress(0.75f, longEdge), 0.0001f)
        assertEquals(0.5f, AodClockEntry.progress(0.25f, longEdge), 0.0001f)
    }

    @Test
    fun progressHandlesNonPositiveEdgeDuration() {
        assertEquals(1f, AodClockEntry.progress(0.3f, 0L), 0.0001f)
        assertEquals(1f, AodClockEntry.progress(0.3f, -5L), 0.0001f)
    }

    @Test
    fun scaleRunsFromSystemStartToOne() {
        assertEquals(0.85f, AodClockEntry.scaleAt(0f), 0.0001f)
        assertEquals(1f, AodClockEntry.scaleAt(1f), 0.0001f)
    }

    @Test
    fun scaleIsMonotonicAndBounded() {
        var previous = 0f
        for (i in 0..40) {
            val s = AodClockEntry.scaleAt(i / 40f)
            assertTrue(s >= previous - 0.0001f)
            assertTrue(s in 0.85f..1f)
            previous = s
        }
    }

    @Test
    fun scaleClampsOutOfRangeProgress() {
        assertEquals(0.85f, AodClockEntry.scaleAt(-1f), 0.0001f)
        assertEquals(1f, AodClockEntry.scaleAt(3f), 0.0001f)
    }

    @Test
    fun tailIsClockDurationMinusEdgeDuration() {
        assertEquals(500L, AodClockEntry.tailMs(lockToAod))
        assertEquals(500L, AodClockEntry.tailMs(homeToAod))
        assertEquals(0L, AodClockEntry.tailMs(1000L))
        assertEquals(0L, AodClockEntry.tailMs(1500L))
    }

    @Test
    fun tailProgressStartsWhereEdgeEnded() {
        val atEdgeEnd = AodClockEntry.progress(1f, lockToAod)
        assertEquals(atEdgeEnd, AodClockEntry.tailProgress(0L, lockToAod), 0.0001f)
    }

    @Test
    fun tailProgressReachesOneExactlyAtTailEnd() {
        val tail = AodClockEntry.tailMs(lockToAod)
        assertEquals(1f, AodClockEntry.tailProgress(tail, lockToAod), 0.0001f)
        assertTrue(AodClockEntry.tailProgress(tail - 1L, lockToAod) < 1f)
    }

    @Test
    fun tailProgressClampsBeyondEnd() {
        assertEquals(1f, AodClockEntry.tailProgress(9999L, lockToAod), 0.0001f)
        assertEquals(
            AodClockEntry.progress(1f, lockToAod),
            AodClockEntry.tailProgress(-100L, lockToAod),
            0.0001f,
        )
    }

    @Test
    fun tailDoneOnlyAfterFullTail() {
        val tail = AodClockEntry.tailMs(lockToAod)
        assertFalse(AodClockEntry.tailDone(0L, lockToAod))
        assertFalse(AodClockEntry.tailDone(tail - 1L, lockToAod))
        assertTrue(AodClockEntry.tailDone(tail, lockToAod))
        assertTrue(AodClockEntry.tailDone(tail + 1L, lockToAod))
    }

    @Test
    fun noTailNeededWhenEdgeCoversClockDuration() {
        assertTrue(AodClockEntry.tailDone(0L, 1200L))
        assertEquals(1f, AodClockEntry.tailProgress(0L, 1200L), 0.0001f)
    }

    @Test
    fun edgeEndPlusTailEqualsFullClockScale() {
        val atEdgeEnd = AodClockEntry.scaleAt(AodClockEntry.progress(1f, lockToAod))
        assertTrue("边末不应已完成", atEdgeEnd < 1f)
        val atTailEnd = AodClockEntry.scaleAt(
            AodClockEntry.tailProgress(AodClockEntry.tailMs(lockToAod), lockToAod),
        )
        assertEquals(1f, atTailEnd, 0.0001f)
    }

    @Test
    fun tailScaleIsContinuousAcrossEdgeBoundary() {
        val before = AodClockEntry.scaleAt(AodClockEntry.progress(1f, lockToAod))
        val after = AodClockEntry.scaleAt(AodClockEntry.tailProgress(0L, lockToAod))
        assertEquals(before, after, 0.00001f)
    }

    @Test
    fun engineAndEntryAgreeOnScaleDuringEdge() {
        val layers = SystemSceneMotion.Layers()
        for (i in 0..10) {
            val t = i / 10f
            SystemSceneMotion.sample(TransitionEdge.LOCK_TO_AOD, t, layers)
            val expect = AodClockEntry.scaleAt(AodClockEntry.progress(t, lockToAod))
            assertEquals(expect, layers.aodClockScale, 0.0001f)
        }
    }

    @Test
    fun engineAndEntryAgreeOnHomeToAod() {
        val layers = SystemSceneMotion.Layers()
        for (i in 0..10) {
            val t = i / 10f
            SystemSceneMotion.sample(TransitionEdge.HOME_TO_AOD, t, layers)
            val expect = AodClockEntry.scaleAt(AodClockEntry.progress(t, homeToAod))
            assertEquals(expect, layers.aodClockScale, 0.0001f)
        }
    }

    /**
     * 系统泵实测边长与标称差近一倍（真机 HOME_TO_AOD 泵 930ms / 标称 500ms）时，
     * 时钟仍按墙钟走满 1000ms：边内进度只认 elapsed，不认 t×标称。
     */
    @Test
    fun progressOfElapsedIsWallClock() {
        assertEquals(0f, AodClockEntry.progressOfElapsed(0L), 0.0001f)
        assertEquals(0.5f, AodClockEntry.progressOfElapsed(500L), 0.0001f)
        assertEquals(0.93f, AodClockEntry.progressOfElapsed(930L), 0.0001f)
        assertEquals(1f, AodClockEntry.progressOfElapsed(1000L), 0.0001f)
        assertEquals(1f, AodClockEntry.progressOfElapsed(1500L), 0.0001f)
        assertEquals(0f, AodClockEntry.progressOfElapsed(-5L), 0.0001f)
    }

    @Test
    fun engineTakesElapsedOverNominalEdgeDuration() {
        val layers = SystemSceneMotion.Layers()
        SystemSceneMotion.sample(
            TransitionEdge.HOME_TO_AOD, 0.8f, layers, edgeMs = homeToAod, clockElapsedMs = 250L,
        )
        assertEquals(
            "墙钟 250ms 时 t 已到 0.8 也只认 0.25 进度",
            AodClockEntry.scaleAt(0.25f),
            layers.aodClockScale,
            0.0001f,
        )
        SystemSceneMotion.sample(
            TransitionEdge.LOCK_TO_AOD, 0.1f, layers, edgeMs = lockToAod, clockElapsedMs = 600L,
        )
        assertEquals(
            "墙钟 600ms 时 t 才 0.1 也要走 0.6 进度",
            AodClockEntry.scaleAt(0.6f),
            layers.aodClockScale,
            0.0001f,
        )
    }

    @Test
    fun engineFallsBackToNominalWhenElapsedUnknown() {
        val layers = SystemSceneMotion.Layers()
        SystemSceneMotion.sample(TransitionEdge.HOME_TO_AOD, 0.8f, layers, clockElapsedMs = -1L)
        assertEquals(
            AodClockEntry.scaleAt(AodClockEntry.progress(0.8f, homeToAod)),
            layers.aodClockScale,
            0.0001f,
        )
    }

    @Test
    fun dragIgnoresElapsedAndFollowsFinger() {
        val layers = SystemSceneMotion.Layers()
        SystemSceneMotion.sample(
            TransitionEdge.HOME_TO_AOD, 0.4f, layers, direct = true, clockElapsedMs = 900L,
        )
        assertEquals("拖动 1:1，不被墙钟拉走", AodClockEntry.scaleAt(0.4f), layers.aodClockScale, 0.0001f)
    }

    /**
     * 补尾接实测边末：真机 HOME_TO_AOD 泵 930ms + 起播滞后时，补尾只剩几十毫秒，
     * 整条时钟仍是 1000ms；标称 500ms 会让补尾多跑 500ms（实测 1345ms 的旧缺陷）。
     */
    @Test
    fun tailUsesMeasuredElapsedAtEdgeEnd() {
        val measured = 930L
        val tail = AodClockEntry.tailMs(measured)
        assertEquals(70L, tail)
        assertEquals(
            AodClockEntry.progressOfElapsed(measured),
            AodClockEntry.tailProgress(0L, measured),
            0.0001f,
        )
        assertEquals(1f, AodClockEntry.tailProgress(tail, measured), 0.0001f)
        assertTrue(AodClockEntry.tailDone(tail, measured))
        assertFalse(AodClockEntry.tailDone(tail - 1L, measured))
        assertEquals("整条时钟总时长仍为 ROM 的 1000ms", 1000L, measured + tail)
    }

    @Test
    fun tailVanishesWhenMeasuredEdgeAlreadyCoversClock() {
        assertEquals(0L, AodClockEntry.tailMs(1000L))
        assertTrue(AodClockEntry.tailDone(0L, 1000L))
        assertEquals(1f, AodClockEntry.tailProgress(0L, 1000L), 0.0001f)
    }
}