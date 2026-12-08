package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 息屏→桌面场景交叠真值（原版 `SceneMotion`）。
 *
 * - `blendDuration(tr=2)` 取 `max(a[2]=300, h[2]=250)` = 300ms；
 * - `prepare()` 对 `tr==2` 用 EASE（0.33,0,0.67,1），起手 150ms 停顿由
 *   `TransitionStartDelay` 负责，本窗口只算交叠段；
 * - 镜片轨仍按整条边跑（scale/center 1000ms），场景权重提前交完。
 */
class AodHomeSceneBlendTruthContractTest {

    private val out = SystemSceneMotion.Layers()

    @Test
    fun blendWindowEndsAtThreeHundredMillisecondsOnThousandMsEdge() {
        val edgeMs = 1000L
        SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, 0f, out, edgeMs = edgeMs)
        assertEquals("首帧息屏满显", 1f, out.aodAlpha, 1e-6f)
        assertEquals("首帧桌面不可见", 0f, out.homeAlpha, 1e-6f)

        SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, 0.3f, out, edgeMs = edgeMs)
        assertEquals("300ms 处息屏权重归零", 0f, out.aodAlpha, 1e-6f)
        assertEquals("300ms 处桌面权重满值", 1f, out.homeAlpha, 1e-6f)

        for (t in listOf(0.5f, 0.75f, 1f)) {
            SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, t, out, edgeMs = edgeMs)
            assertEquals("t=$t 交叠后保持归零", 0f, out.aodAlpha, 1e-6f)
            assertEquals("t=$t 交叠后桌面满显", 1f, out.homeAlpha, 1e-6f)
        }
    }

    @Test
    fun crossfadeUsesEaseAndSumsToOne() {
        val edgeMs = 1000L
        for (i in 0..30) {
            val t = i / 100f
            SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, t, out, edgeMs = edgeMs)
            assertEquals("t=$t 息屏与桌面权重和必须为 1", 1f, out.aodAlpha + out.homeAlpha, 1e-6f)
        }
        SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, 0.15f, out, edgeMs = edgeMs)
        assertEquals("EASE 中点半程", 0.5f, out.homeAlpha, 1e-3f)
        SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, 0.06f, out, edgeMs = edgeMs)
        assertTrue("前 20% 窗慢于线性", out.homeAlpha < 0.2f)
        SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, 0.24f, out, edgeMs = edgeMs)
        assertTrue("后 20% 窗快于线性", out.homeAlpha > 0.8f)
    }

    @Test
    fun blendWindowScalesWithEdgeLength() {
        SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, 0.15f, out, edgeMs = 2000L)
        assertEquals("2000ms 边 300ms 占 15%", 0f, out.aodAlpha, 1e-6f)
        SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, 0.075f, out, edgeMs = 2000L)
        assertEquals("2000ms 边半窗", 0.5f, out.aodAlpha, 1e-3f)

        SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, 0.25f, out, edgeMs = 600L)
        assertEquals("600ms 边 300ms 占一半", 0.5f, out.aodAlpha, 1e-3f)
        SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, 0.5f, out, edgeMs = 600L)
        assertEquals("600ms 边交叠已完", 0f, out.aodAlpha, 1e-6f)
    }

    @Test
    fun dimAndHomeScaleFollowSceneBlend() {
        for (i in 0..20) {
            val t = i / 20f
            SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, t, out)
            val expectDim = SystemSceneMotion.DIM_AOD +
                (SystemSceneMotion.DIM_HOME - SystemSceneMotion.DIM_AOD) * out.homeAlpha
            assertEquals("t=$t 压暗跟场景权重", expectDim, out.dim, 1e-5f)
            val expectScale = SystemSceneMotion.HOME_SCALE_IN +
                (1f - SystemSceneMotion.HOME_SCALE_IN) * out.homeAlpha
            assertEquals("t=$t 桌面缩放跟场景权重", expectScale, out.homeScale, 1e-5f)
        }
        SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, 1f, out)
        assertEquals(SystemSceneMotion.DIM_HOME, out.dim, 1e-6f)
        assertEquals(1f, out.homeScale, 1e-6f)
    }

    @Test
    fun dragStaysLinearToFinger() {
        SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, 0.25f, out, direct = true)
        assertEquals("拖动按位置交接", 0.75f, out.aodAlpha, 1e-6f)
        assertEquals(0.25f, out.homeAlpha, 1e-6f)
        SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, 0.6f, out, direct = true)
        assertEquals("拖动不受 300ms 窗截断", 0.4f, out.aodAlpha, 1e-6f)
    }

    @Test
    fun monotoneAcrossWholeEdge() {
        var lastAod = 2f
        var lastHome = -1f
        for (i in 0..100) {
            val t = i / 100f
            SystemSceneMotion.sample(TransitionEdge.AOD_TO_HOME, t, out)
            assertTrue("t=$t 息屏权重不得回弹", out.aodAlpha <= lastAod + 1e-6f)
            assertTrue("t=$t 桌面权重不得回弹", out.homeAlpha >= lastHome - 1e-6f)
            lastAod = out.aodAlpha
            lastHome = out.homeAlpha
        }
    }

    /**
     * 锁屏边不套本窗口：该边覆盖层走尾淡、息屏时钟由整边 EASE 提前清空，
     * 换成原版 LINEAR 950ms 会让息屏钟与锁屏钟在尾淡期重影。
     */
    @Test
    fun aodLockKeepsWholeEdgeEase() {
        SystemSceneMotion.sample(TransitionEdge.AOD_TO_LOCK, 0.5f, out)
        assertEquals("锁屏边 t=0.5 仍是半程", 0.5f, out.aodAlpha, 1e-4f)
        SystemSceneMotion.sample(TransitionEdge.AOD_TO_LOCK, 1f, out)
        assertEquals("锁屏边末帧归零", 0f, out.aodAlpha, 1e-6f)
    }
}
