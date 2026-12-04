package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.StageOverlayFadePolicy
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 覆盖舞台淡出：内容段整窗不透明、末尾短淡出；解锁边随桌面入场进度让开。
 */
class StageOverlayFadePolicyTest {

    private val eps = 1e-4f

    @Test
    fun tailStaysOpaqueUntilStart() {
        assertEquals(1f, StageOverlayFadePolicy.tail(0f), eps)
        assertEquals(1f, StageOverlayFadePolicy.tail(0.5f), eps)
        assertEquals(1f, StageOverlayFadePolicy.tail(StageOverlayFadePolicy.TAIL_START), eps)
        assertEquals(1f, StageOverlayFadePolicy.tail(-0.5f), eps)
    }

    @Test
    fun tailFallsLinearlyToZero() {
        val mid = (StageOverlayFadePolicy.TAIL_START + StageOverlayFadePolicy.TAIL_END) / 2f
        assertEquals(0.5f, StageOverlayFadePolicy.tail(mid), eps)
        assertEquals(0f, StageOverlayFadePolicy.tail(StageOverlayFadePolicy.TAIL_END), eps)
        assertEquals(0f, StageOverlayFadePolicy.tail(1f), eps)
        assertEquals(0f, StageOverlayFadePolicy.tail(1.5f), eps)
    }

    @Test
    fun unlockEdgeYieldsToHomeContent() {
        val edge = TransitionEdge.LOCK_TO_HOME
        assertEquals(1f, StageOverlayFadePolicy.alpha(edge, 0.2f, 0f), eps)
        assertEquals(0.75f, StageOverlayFadePolicy.alpha(edge, 0.2f, 0.25f), eps)
        assertEquals(0.1f, StageOverlayFadePolicy.alpha(edge, 0.2f, 0.9f), eps)
        assertEquals(0f, StageOverlayFadePolicy.alpha(edge, 0.2f, 1f), eps)
    }

    @Test
    fun unlockEdgeKeepsTailAsUpperBound() {
        val edge = TransitionEdge.LOCK_TO_HOME
        val mid = (StageOverlayFadePolicy.TAIL_START + StageOverlayFadePolicy.TAIL_END) / 2f
        assertEquals(0.5f, StageOverlayFadePolicy.alpha(edge, mid, 0.1f), eps)
        assertEquals(0.1f, StageOverlayFadePolicy.alpha(edge, mid, 0.9f), eps)
        assertEquals(0f, StageOverlayFadePolicy.alpha(edge, 1f, 0f), eps)
    }

    @Test
    fun homeAlphaOutOfRangeIsClamped() {
        val edge = TransitionEdge.LOCK_TO_HOME
        assertEquals(1f, StageOverlayFadePolicy.alpha(edge, 0.2f, -0.5f), eps)
        assertEquals(0f, StageOverlayFadePolicy.alpha(edge, 0.2f, 1.5f), eps)
    }

    @Test
    fun otherEdgesIgnoreHomeAlpha() {
        val edges = listOf(
            TransitionEdge.AOD_TO_LOCK,
            TransitionEdge.LOCK_TO_AOD,
            TransitionEdge.AOD_TO_HOME,
            TransitionEdge.HOME_TO_LOCK,
            TransitionEdge.HOME_TO_AOD,
        )
        val mid = (StageOverlayFadePolicy.TAIL_START + StageOverlayFadePolicy.TAIL_END) / 2f
        for (edge in edges) {
            assertEquals("$edge 不参与桌面入场", 0.5f, StageOverlayFadePolicy.alpha(edge, mid, 0.9f), eps)
            assertEquals("$edge 整段不透明", 1f, StageOverlayFadePolicy.alpha(edge, 0.2f, 0.9f), eps)
        }
    }

    @Test
    fun alphaNeverIncreasesAlongEdge() {
        val edge = TransitionEdge.LOCK_TO_HOME
        var prev = 1.1f
        var t = 0f
        while (t <= 1.0001f) {
            val a = StageOverlayFadePolicy.alpha(edge, t, 0.4f)
            assertTrue("t=$t alpha 回弹：$prev -> $a", a <= prev + eps)
            assertTrue("t=$t alpha 越界：$a", a >= -eps && a <= 1f + eps)
            prev = a
            t += 0.02f
        }
    }

    @Test
    fun overlayNeverHidesMoreThanDesktopRevealed() {
        val edge = TransitionEdge.LOCK_TO_HOME
        var ha = 0f
        while (ha <= 1.0001f) {
            var t = 0f
            while (t <= 1.0001f) {
                val a = StageOverlayFadePolicy.alpha(edge, t, ha)
                assertTrue("ha=$ha t=$t 覆盖层比桌面入场更不透明：$a", 1f - a >= ha - eps)
                t += 0.05f
            }
            ha += 0.05f
        }
    }
}
