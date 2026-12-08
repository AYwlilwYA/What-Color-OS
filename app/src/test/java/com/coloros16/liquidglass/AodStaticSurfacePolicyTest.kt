package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodStaticSurfacePolicy
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 静止落位面判据：宿主类名之外还要看真实显示态。
 *
 * 真机语义：宿主仍是息屏根、设备已亮且没有息屏边在跑时，若继续按息屏面落位，
 * 自绘息屏钟与世界层会盖到锁屏上；反过来入息屏边落位到真正进 DOZE 之间也「已亮 + 无息屏边」，
 * 必须靠稳定窗挡住，否则息屏瞬间闪一帧锁屏。
 */
class AodStaticSurfacePolicyTest {

    private fun hook(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()

    @Test
    fun awakensFromAodHostFlipsToLock() {
        assertEquals(
            SceneState.LOCK,
            AodStaticSurfacePolicy.resolve(
                SceneState.AOD, null, edgeHitsAod = false, awakeStable = true, displayDozing = false,
            ),
        )
    }

    @Test
    fun aodHostKeepsAodWhileDozing() {
        assertEquals(
            SceneState.AOD,
            AodStaticSurfacePolicy.resolve(
                SceneState.AOD, null, edgeHitsAod = false, awakeStable = false, displayDozing = true,
            ),
        )
    }

    @Test
    fun aodEdgeNeverFlipsMidTransition() {
        assertEquals(
            SceneState.AOD,
            AodStaticSurfacePolicy.resolve(
                SceneState.AOD, null, edgeHitsAod = true, awakeStable = true, displayDozing = false,
            ),
        )
    }

    @Test
    fun heldSurfaceOutranksHost() {
        assertEquals(
            SceneState.AOD,
            AodStaticSurfacePolicy.resolve(
                SceneState.LOCK, SceneState.AOD, edgeHitsAod = false, awakeStable = true, displayDozing = false,
            ),
        )
        assertEquals(
            SceneState.LOCK,
            AodStaticSurfacePolicy.resolve(
                SceneState.LOCK, null, edgeHitsAod = false, awakeStable = true, displayDozing = false,
            ),
        )
    }

    @Test
    fun edgeHitsAodCoversBothDirections() {
        assertTrue(AodStaticSurfacePolicy.edgeHitsAod(TransitionEdge.HOME_TO_AOD))
        assertTrue(AodStaticSurfacePolicy.edgeHitsAod(TransitionEdge.AOD_TO_HOME))
        assertTrue(AodStaticSurfacePolicy.edgeHitsAod(TransitionEdge.AOD_TO_LOCK))
        assertFalse(AodStaticSurfacePolicy.edgeHitsAod(TransitionEdge.LOCK_TO_HOME))
        assertFalse(AodStaticSurfacePolicy.edgeHitsAod(TransitionEdge.HOME_TO_LOCK))
        assertFalse(AodStaticSurfacePolicy.edgeHitsAod(null))
    }

    /** 稳定窗与交互态探针必须在帧路径内做且不新增长驻任务。 */
    @Test
    fun stableWindowAndAwakeProbeAreFramePathOnly() {
        val src = hook()
        assertTrue("稳定窗常量", src.contains("AOD_TO_LOCK_STABLE_MS = 400L"))
        assertTrue("交互态 TTL 缓存", src.contains("AWAKE_PROBE_TTL_MS = 500L"))
        assertTrue("交互态走 PowerManager", src.contains("pm?.isInteractive"))
        assertTrue("落位面走引擎判据", src.contains("AodStaticSurfacePolicy.resolve("))
        assertTrue("息屏边判据复用引擎", src.contains("AodStaticSurfacePolicy.edgeHitsAod(edgeNow)"))
        assertFalse("不许为这套判据新起线程或定时器", src.contains("Timer("))
        assertFalse("不许为这套判据自调度延迟", src.contains("postDelayed(" + "0"))
    }
}
