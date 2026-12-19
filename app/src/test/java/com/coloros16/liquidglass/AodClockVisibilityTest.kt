package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodClockVisibility
import com.coloros16.liquidglass.engine.AodClockEntry
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SailLensMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.SystemSceneMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 隐藏息屏时钟的可见度系数：只在息屏端生效，转场期按息屏权重连续淡出。
 */
class AodClockVisibilityTest {

    @Test
    fun singleClockSurvivesLensHandoffWhileSeparateAodClockFadesOut() {
        val fade = SailLensMotion.Fade()
        for (edge in listOf(TransitionEdge.AOD_TO_LOCK, TransitionEdge.LOCK_TO_AOD)) {
            for (frame in 0..100) {
                val t = frame / 100f
                val weight = AodClockEntry.weightOf(edge, t, SceneState.AOD)
                SailLensMotion.fade(edge, t, fade)
                val single = AodClockVisibility.lensFactor(fade.aodClockAlpha, weight)
                assertTrue(single > 0f)
                assertEquals(fade.aodClockAlpha, AodClockVisibility.lensFactor(fade.aodClockAlpha, 1f), 1e-6f)
                if (weight == 0f) {
                    assertEquals(1f, single, 1e-6f)
                    assertEquals(1f, AodClockVisibility.factor(true, weight), 1e-6f)
                }
            }
        }
    }

    @Test
    fun shownClockKeepsFullAlpha() {
        for (w in listOf(0f, 0.3f, 0.5f, 1f)) {
            assertEquals("显示档必须恒 1（w=$w）", 1f, AodClockVisibility.factor(false, w), 1e-6f)
        }
    }

    @Test
    fun hiddenClockVanishesAtAod() {
        assertEquals("静止息屏必须完全隐藏", 0f, AodClockVisibility.factor(true, 1f), 1e-6f)
    }

    @Test
    fun hiddenClockStaysOnLockAndHome() {
        assertEquals("锁屏/桌面端不受影响", 1f, AodClockVisibility.factor(true, 0f), 1e-6f)
    }

    /** 转场期与进场同一条曲线，避免线性权重把时钟拽快。 */
    @Test
    fun hiddenClockFollowsAodClockCurve() {
        for (w in listOf(0.1f, 0.25f, 0.5f, 0.75f, 0.9f)) {
            val expected = 1f - SystemSceneMotion.AOD_CLOCK.map(w)
            assertEquals("w=$w 应取进场曲线的补", expected, AodClockVisibility.factor(true, w), 1e-6f)
        }
    }

    @Test
    fun factorIsMonotonicAndBounded() {
        var prev = 1f
        var w = 0f
        while (w <= 1.0001f) {
            val f = AodClockVisibility.factor(true, w)
            assertTrue("系数必须在 0..1（w=$w f=$f）", f >= 0f && f <= 1f)
            assertTrue("随息屏权重单调不增（w=$w f=$f prev=$prev）", f <= prev + 1e-6f)
            prev = f
            w += 0.05f
        }
        assertEquals("越界权重按端点夹", 0f, AodClockVisibility.factor(true, 2f), 1e-6f)
        assertEquals(1f, AodClockVisibility.factor(true, -1f), 1e-6f)
    }
}
