package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodClockEntry
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 固定毫秒窗必须按边起点墙钟走。
 *
 * 系统泵实测边长与标称差得很大（真机 AOD→桌面泵 ≈530ms / 标称 1000ms、锁屏→息屏泵
 * 743~950ms / 标称 650ms），按 t×标称折算会把 200ms 退场拉长到 300ms 以上、
 * 把 300ms 交叠压成 200ms 出头。时钟进场窗另有单独用例（吃息屏链墙钟）。
 */
class AodFixedWindowWallClockTest {

    private val layers = SystemSceneMotion.Layers()

    private fun mask(x: Float): Float = SystemSceneMotion.MASK.map(x)

    @Test
    fun aodToHomeBlendUsesEdgeElapsed() {
        // 标称 1000ms、实际泵 530ms：t=0.8 时真实只走了 ~424ms，交叠早该收完
        assertEquals(mask(0.5f), SystemSceneMotion.aodToHomeBlend(0.8f, 1000L, elapsedMs = 150L), 0.0001f)
        assertEquals(1f, SystemSceneMotion.aodToHomeBlend(0.3f, 1000L, elapsedMs = 300L), 0.0001f)
        assertEquals(0f, SystemSceneMotion.aodToHomeBlend(0.9f, 1000L, elapsedMs = 0L), 0.0001f)
    }

    @Test
    fun aodToHomeBlendFallsBackToNormalizedSpan() {
        // 无墙钟（预览自播）时仍按 300ms/标称 折算
        assertEquals(
            mask((0.8f / (300f / 1000f)).coerceAtMost(1f)),
            SystemSceneMotion.aodToHomeBlend(0.8f, 1000L),
            0.0001f,
        )
    }

    @Test
    fun aodToHomeBlendIgnoresWallClockWhileDragging() {
        assertEquals(0.4f, SystemSceneMotion.aodToHomeBlend(0.4f, 1000L, direct = true, elapsedMs = 900L), 0.0001f)
    }

    @Test
    fun sampleAodToHomeDrivesBothSidesByWallClock() {
        SystemSceneMotion.sample(
            TransitionEdge.AOD_TO_HOME, 0.8f, layers, edgeMs = 1000L, elapsedMs = 90L,
        )
        val blend = mask(0.3f)
        assertEquals("桌面层按墙钟 90/300 露头", blend, layers.homeAlpha, 0.0001f)
        assertEquals(1f - blend, layers.aodAlpha, 0.0001f)
        assertEquals(
            SystemSceneMotion.DIM_AOD + (SystemSceneMotion.DIM_HOME - SystemSceneMotion.DIM_AOD) * blend,
            layers.dim,
            0.0001f,
        )
    }

    @Test
    fun lockExitUsesEdgeWallClockNotNominalSpan() {
        // 标称 650ms、实际 950ms：旧算法 100ms 时 t≈0.105 ⇒ 只走到 0.34；墙钟应是 0.5
        SystemSceneMotion.sample(
            TransitionEdge.LOCK_TO_AOD, 0.105f, layers, edgeMs = 650L, elapsedMs = 100L,
        )
        assertEquals(1f - mask(0.5f), layers.lockAlpha, 0.0001f)

        SystemSceneMotion.sample(
            TransitionEdge.LOCK_TO_HOME, 0.105f, layers, edgeMs = 800L, elapsedMs = 100L,
        )
        assertEquals(1f - mask(0.5f), layers.lockAlpha, 0.0001f)

        SystemSceneMotion.sample(
            TransitionEdge.HOME_TO_LOCK, 0.105f, layers, edgeMs = 600L, elapsedMs = 100L,
        )
        assertEquals(1f - mask(0.5f), layers.homeAlpha, 0.0001f)
    }

    @Test
    fun lockExitWindowClampsAtTwoHundredMilliseconds() {
        SystemSceneMotion.sample(
            TransitionEdge.LOCK_TO_AOD, 0.4f, layers, edgeMs = 650L, elapsedMs = 200L,
        )
        assertEquals("退场窗满 200ms 即收完", 0f, layers.lockAlpha, 0.0001f)
        SystemSceneMotion.sample(
            TransitionEdge.LOCK_TO_AOD, 0.4f, layers, edgeMs = 650L, elapsedMs = 900L,
        )
        assertEquals("墙钟越过窗口也不回涨", 0f, layers.lockAlpha, 0.0001f)
    }

    @Test
    fun lockExitFallsBackToNormalizedSpanWhenElapsedUnknown() {
        SystemSceneMotion.sample(TransitionEdge.LOCK_TO_AOD, 0.105f, layers, edgeMs = 650L)
        val span = 200f / 650f
        assertEquals(1f - mask((0.105f / span).coerceAtMost(1f)), layers.lockAlpha, 0.0001f)
    }

    @Test
    fun clockWindowUsesChainElapsedNotEdgeElapsed() {
        // 两条边共享一条 1000ms 时钟：本边墙钟 50ms 不该把时钟拉回起点
        SystemSceneMotion.sample(
            TransitionEdge.LOCK_TO_AOD, 0.105f, layers,
            edgeMs = 650L, elapsedMs = 50L, clockElapsedMs = 900L,
        )
        assertEquals(
            AodClockEntry.scaleAt(AodClockEntry.progressOfElapsed(900L)),
            layers.aodClockScale,
            0.0001f,
        )
    }

    @Test
    fun dragKeepsWindowsFollowingFinger() {
        SystemSceneMotion.sample(
            TransitionEdge.LOCK_TO_AOD, 0.25f, layers, direct = true, elapsedMs = 900L,
        )
        val ratio = SystemSceneMotion.LOCK_EXIT_MS / SystemSceneMotion.LOCK_TO_AOD_MS.toFloat()
        assertEquals(
            "拖动按进度折算退场窗，不被墙钟拉满",
            1f - (0.25f / ratio),
            layers.lockAlpha,
            0.0001f,
        )
    }
}
