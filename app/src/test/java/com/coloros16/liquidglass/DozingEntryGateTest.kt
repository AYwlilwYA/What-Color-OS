package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.DozingEntryGate
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 灭屏进息屏接管门：未接管显示状态时整层让位给系统平滑熄屏动画；
 * 接管之后由本层自己演，否则系统那条路会关屏出黑。
 */
class DozingEntryGateTest {

    @Test
    fun lockToAodOnLockSurfaceDefers() {
        assertTrue(
            "未接管显示状态时锁屏面收到灭屏边必须让位（双动画错相会闪）",
            DozingEntryGate.defersToSystem(
                SceneState.LOCK, TransitionEdge.LOCK_TO_AOD,
                dozingOnLockHost = false, continuous = false,
            ),
        )
    }

    @Test
    fun dozingWindowAfterEdgeAlsoDefers() {
        assertTrue(
            "边已走完但系统还在压暗的窗口也要让位",
            DozingEntryGate.defersToSystem(
                SceneState.LOCK, null, dozingOnLockHost = true, continuous = false,
            ),
        )
    }

    @Test
    fun continuousTakeoverPlaysTheEdgeItself() {
        assertFalse(
            "接管显示状态后本层自己演灭屏边，黑屏段才消得掉",
            DozingEntryGate.defersToSystem(
                SceneState.LOCK, TransitionEdge.LOCK_TO_AOD,
                dozingOnLockHost = false, continuous = true,
            ),
        )
        assertFalse(
            "边末那段窗口同样自己画，直到息屏根上屏",
            DozingEntryGate.defersToSystem(
                SceneState.LOCK, null, dozingOnLockHost = true, continuous = true,
            ),
        )
    }

    @Test
    fun aodSurfaceNeverDefers() {
        assertFalse(
            "息屏根已上屏，静止链必须接手",
            DozingEntryGate.defersToSystem(
                SceneState.AOD, TransitionEdge.LOCK_TO_AOD,
                dozingOnLockHost = true, continuous = false,
            ),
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
            for (continuous in listOf(false, true)) {
                assertFalse(
                    "$edge 不是灭屏进息屏，不许被门挡下 continuous=$continuous",
                    DozingEntryGate.defersToSystem(
                        SceneState.LOCK, edge,
                        dozingOnLockHost = false, continuous = continuous,
                    ),
                )
            }
        }
    }

    @Test
    fun homeSurfaceNeverDefers() {
        assertFalse(
            "桌面面无本进程舞台，与本门无关",
            DozingEntryGate.defersToSystem(
                SceneState.HOME, TransitionEdge.LOCK_TO_AOD,
                dozingOnLockHost = true, continuous = false,
            ),
        )
    }

    @Test
    fun hookConsultsGateBeforeEdgePlay() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val gateAt = hook.indexOf("DozingEntryGate.defersToSystem(")
        assertTrue("帧泵必须问门", gateAt >= 0)
        val playAt = hook.indexOf("layer.bind(params, sceneLayers, playing = true)")
        assertTrue("门必须在出帧之前判", playAt > gateAt)
        val clearFn = hook.substringAfter("DozingEntryGate.defersToSystem(")
            .substringBefore("if (edge != null && !AodSurfaceGate")
        for (need in listOf(
            "bindSelfClock(null)",
            "syncLockClockHidden(layer, active = false)",
            "syncSystemAodContent(layer, active = false)",
            "releaseContentLayers(layer)",
        )) {
            assertTrue("让位分支必须还原 $need，否则时钟/内容留在树里", clearFn.contains(need))
        }
    }

    /** 门必须拿到「模块是否接管显示状态」这一票，否则接管后仍会整层让位。 */
    @Test
    fun hookPassesContinuousTakeoverIntoGate() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val call = hook.substringAfter("DozingEntryGate.defersToSystem(")
            .substringBefore(") {")
        assertTrue("门调用要带接管票", call.contains("AodContinuousHook.active()"))
    }

    /** 接管件的三个 hook 点与安装入口都必须在位，否则舞台放开后没人挡黑屏。 */
    @Test
    fun continuousHookWiredIntoSystemUiEntry() {
        val entry = File("src/main/kotlin/com/coloros16/liquidglass/entry/XposedEntry.kt").readText()
        assertTrue("安装入口登记", entry.contains("AodContinuousHook.install(this, classLoader)"))
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodContinuousHook.kt").readText()
        for (need in listOf(
            "requestScreenStateWhileDreamingStart",
            "initViewBeforeDreaming",
            "offForAOD",
        )) {
            assertTrue("接管件缺 hook 点 $need", hook.contains(need))
        }
    }

    /** C16 把黑幕搬进独立控制器类：两处时机点必须也有落点，否则那一代只剩延长窗口、黑幕照盖。 */
    @Test
    fun continuousHookCarriesC16MaskHost() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodContinuousHook.kt").readText()
        assertTrue("C16 黑幕宿主类名", hook.contains("com.oplus.systemui.aod.anim.OplusAODMaskAnimController"))
        assertTrue("C16 初始化时机点", hook.contains("checkAodBlackLayoutBeforeAnim"))
        assertTrue("C16 收尾时机点", hook.contains("hideAodBlackView"))
        assertTrue("C16 亮幕总闸（initMaskView/showAodMask 都经它把容器点亮）", hook.contains("showAodBlackLayout"))
        assertTrue("C16 黑幕字段", hook.contains("FIELD_MASK_16 = \"mAODMask\""))
        assertTrue(
            "C16 路径必须只在 C15 方法缺失时才探（两代同名方法不重叠）",
            hook.contains("if (maskHooks > 0)") && hook.contains("maskHost = \"controller\""),
        )
    }
}
