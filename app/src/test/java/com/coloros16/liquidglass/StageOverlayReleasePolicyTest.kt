package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.StageOverlayReleasePolicy
import com.coloros16.liquidglass.engine.StageOverlayReleasePolicy.Action
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 覆盖舞台释放：窗口只服务挂载时那条边，边清空或换边都要撤。
 *
 * 边清空可能是同态子步骤的瞬时 null，所以延时复核；换边立即撤。
 */
class StageOverlayReleasePolicyTest {

    @Test
    fun noOverlayMeansNoAction() {
        assertEquals(Action.NONE, StageOverlayReleasePolicy.onEdge(null, null))
        assertEquals(Action.NONE, StageOverlayReleasePolicy.onEdge(TransitionEdge.LOCK_TO_HOME, null))
    }

    @Test
    fun sameEdgeKeepsOverlay() {
        assertEquals(Action.NONE, StageOverlayReleasePolicy.onEdge(TransitionEdge.LOCK_TO_HOME, TransitionEdge.LOCK_TO_HOME))
    }

    @Test
    fun clearedEdgeReleasesAfterGrace() {
        assertEquals(Action.AFTER_GRACE, StageOverlayReleasePolicy.onEdge(null, TransitionEdge.LOCK_TO_HOME))
    }

    @Test
    fun switchedEdgeReleasesNow() {
        assertEquals(Action.NOW, StageOverlayReleasePolicy.onEdge(TransitionEdge.HOME_TO_LOCK, TransitionEdge.LOCK_TO_HOME))
        assertEquals(Action.NOW, StageOverlayReleasePolicy.onEdge(TransitionEdge.LOCK_TO_AOD, TransitionEdge.LOCK_TO_HOME))
        assertEquals(Action.NOW, StageOverlayReleasePolicy.onEdge(TransitionEdge.AOD_TO_HOME, TransitionEdge.LOCK_TO_HOME))
    }

    @Test
    fun hookWiresReleaseOnBothEdgePaths() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        assertTrue(
            "边通知入口必须先过释放判定（清空与换边共用一条路）",
            hook.contains("releaseOverlayForEdge(edge)"),
        )
        val at = hook.indexOf("fun noteSystemEdge(edge: TransitionEdge?)")
        assertTrue("边通知入口必须存在", at > 0)
        val head = hook.substring(at, hook.indexOf("if (edge == null)", at))
        assertTrue("释放判定要在分支之前（清空与换边都走）", head.contains("releaseOverlayForEdge(edge)"))
        assertTrue("判定必须走策略，不在 hook 里散写 if", hook.contains("StageOverlayReleasePolicy.onEdge(current, mountedEdge)"))
        assertTrue("边清空要走延时复核", hook.contains("StageOverlayReleasePolicy.Action.AFTER_GRACE -> releaseOverlayAfterClear()"))
        assertTrue("换边立即撤", hook.contains("StageOverlayReleasePolicy.Action.NOW -> removeOverlayStage(\"edge-switch\")"))
        assertTrue("复核窗口要够跨过同态子步骤", hook.contains("OVERLAY_CLEAR_GRACE_MS = 400L"))
        assertTrue("复核必须单飞（新边挂载后旧复核作废）", hook.contains("overlayReleaseToken++"))
        assertTrue("复核要验代次", hook.contains("if (token != overlayReleaseToken) return@Runnable"))
        assertTrue("复核要重读当前边，不能凭旧判断撤",
            hook.contains("StageOverlayReleasePolicy.onEdge(AodHandoffHook.currentEdgeOrNull(), mountedEdge)"))
        assertTrue("复核时换边也要撤（延时期间又来新边）",
            Regex("Action\\.NOW -> removeOverlayStage\\(\"edge-switch\"\\)").containsMatchIn(hook))
        assertTrue("清空撤窗要有独立理由，便于判分器区分", hook.contains("removeOverlayStage(\"edge-clear\")"))
        assertTrue(
            "延时复核是一次性投递，不是轮询",
            !Regex("while \\(true\\)|Thread\\.sleep|postDelayed\\([^)]*,\\s*\\d+L\\)\\s*;\\s*postDelayed").containsMatchIn(hook),
        )
    }

    @Test
    fun releaseRunsOnMainThread() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val at = hook.indexOf("fun noteSystemEdge(edge: TransitionEdge?)")
        val head = hook.substring(at, hook.indexOf("releaseOverlayForEdge(edge)", at))
        assertTrue("视图/窗口操作在主线程（边通知来自工作线程）", head.contains("postToMainIfNeeded { noteSystemEdge(edge) }"))
        assertFalse("释放判定不许自己再投一次主线程", head.contains("postToMainIfNeeded { releaseOverlayForEdge"))
    }
}
