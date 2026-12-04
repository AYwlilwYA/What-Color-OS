package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.DozingEntryGate
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 灭屏进息屏接管门：锁屏面灭屏期间整层让位给系统平滑熄屏动画。
 *
 * 放行条件只有「锁屏面」×「目标息屏」两件事同时成立；息屏面一上屏就必须放手。
 */
class DozingEntryGateTest {

    @Test
    fun lockToAodOnLockSurfaceDefers() {
        assertTrue(
            "锁屏面收到灭屏边必须让位（双动画错相会闪）",
            DozingEntryGate.defersToSystem(SceneState.LOCK, TransitionEdge.LOCK_TO_AOD, dozingOnLockHost = false),
        )
    }

    @Test
    fun dozingWindowAfterEdgeAlsoDefers() {
        assertTrue(
            "边已走完但系统还在压暗的窗口也要让位",
            DozingEntryGate.defersToSystem(SceneState.LOCK, null, dozingOnLockHost = true),
        )
    }

    @Test
    fun aodSurfaceNeverDefers() {
        assertFalse(
            "息屏根已上屏，静止链必须接手",
            DozingEntryGate.defersToSystem(SceneState.AOD, TransitionEdge.LOCK_TO_AOD, dozingOnLockHost = true),
        )
    }

    @Test
    fun otherEdgesKeepPlaying() {
        for (edge in listOf(
            TransitionEdge.AOD_TO_LOCK,
            TransitionEdge.LOCK_TO_HOME,
            TransitionEdge.HOME_TO_LOCK,
            TransitionEdge.AOD_TO_HOME,
            TransitionEdge.HOME_TO_AOD,
        )) {
            assertFalse(
                "$edge 不是灭屏进息屏，不许被门挡下",
                DozingEntryGate.defersToSystem(SceneState.LOCK, edge, dozingOnLockHost = false),
            )
        }
    }

    @Test
    fun homeSurfaceNeverDefers() {
        assertFalse(
            "桌面面无本进程舞台，与本门无关",
            DozingEntryGate.defersToSystem(SceneState.HOME, TransitionEdge.LOCK_TO_AOD, dozingOnLockHost = true),
        )
    }

    @Test
    fun hookConsultsGateBeforeEdgePlay() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val gateAt = hook.indexOf("DozingEntryGate.defersToSystem(pumpSurface, edge")
        assertTrue("帧泵必须问门", gateAt >= 0)
        val playAt = hook.indexOf("layer.bind(params, sceneLayers, playing = true)")
        assertTrue("门必须在出帧之前判", playAt > gateAt)
        val clearFn = hook.substringAfter("DozingEntryGate.defersToSystem(pumpSurface, edge").substringBefore("if (edge != null && !AodSurfaceGate")
        for (need in listOf(
            "bindSelfClock(null)",
            "syncLockClockHidden(layer, active = false)",
            "syncSystemAodContent(layer, active = false)",
            "releaseContentLayers(layer)",
        )) {
            assertTrue("让位分支必须还原 $need，否则时钟/内容留在树里", clearFn.contains(need))
        }
    }
}
