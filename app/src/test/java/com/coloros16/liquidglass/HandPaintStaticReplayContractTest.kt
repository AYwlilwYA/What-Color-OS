package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodSpinGate
import com.coloros16.liquidglass.engine.HandPaintTimeline
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 息屏静止段的世界层绑定语义。
 *
 * 真机实测：泵在边走完后仍每帧按「已结束的边」重绑世界层，世界层因此永远走边内末帧，
 * 手绘的逐帧补点与镜片自转门都被关掉（进入息屏后约一帧就整幅出现）。
 */
class HandPaintStaticReplayContractTest {

    private fun hook(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()

    private fun world(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodWorldLayer.kt").readText()

    private fun renderer(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/HandPaintRenderer.kt").readText()

    @Test
    fun pumpBindsWorldWithNullEdgeWhenEdgeDoneAtAod() {
        val s = hook()
        assertTrue(
            "边走完的息屏段必须按静止语义绑世界层",
            s.contains("val worldEdge = if (edgeDone && pumpSurface == SceneState.AOD) null else edge"),
        )
        assertTrue(
            "绑定必须真的用 worldEdge",
            s.contains("applyWorld(layer, staticState(layer), worldEdge, params.t"),
        )
    }

    /** 阳性对照：直接带边绑世界层就是缺陷本身，改回来必须红。 */
    @Test
    fun negativeControlUnGuardedBindingKillsStillReplay() {
        assertFalse(
            "带已结束的边绑世界层就是缺陷本身",
            hook().contains("applyWorld(layer, staticState(layer), edge, params.t, sceneLayers.aodAlpha)"),
        )
    }

    @Test
    fun worldStillSemanticsRequireNullEdge() {
        assertTrue(
            "手绘静止播放以 edge==null 为前提",
            world().contains("val still = edge == null && state == SceneState.AOD"),
        )
    }

    /** 静止重放走 worldEdge（静止即 null），已结束的边不会送到门；门本身覆盖含息屏四边。 */
    @Test
    fun spinGateCoversAodEdgesAndStatic() {
        assertTrue(
            "进息屏边要转（650ms 加速）",
            AodSpinGate.active(true, true, SceneState.LOCK, TransitionEdge.LOCK_TO_AOD),
        )
        assertTrue("静止息屏自转门开", AodSpinGate.active(true, true, SceneState.AOD, null))
        assertTrue(
            "AOD 出发的展开边仍要转",
            AodSpinGate.active(true, true, SceneState.AOD, TransitionEdge.AOD_TO_LOCK),
        )
        assertFalse(
            "锁屏↔桌面不画镜片，不转",
            AodSpinGate.active(true, true, SceneState.LOCK, TransitionEdge.LOCK_TO_HOME),
        )
    }

    @Test
    fun replayDoesNotRestartItselfAfterFinish() {
        val play = HandPaintTimeline.Play()
        assertTrue(HandPaintTimeline.start(play, 1, 1_000L, 1000))
        val dur = play.durationMs
        assertTrue("基线下时长该为正", dur > 0L)
        assertFalse("同款已在播不重起", HandPaintTimeline.start(play, 1, 2_000L, 1000))
        assertFalse("播完不再要帧", HandPaintTimeline.needsFrame(play, 1_000L + dur + 1))
        assertFalse("播完仍属同款不重起", HandPaintTimeline.start(play, 1, 1_000L + dur + 2, 1000))
    }

    @Test
    fun leavingStillStopsPlaySoNextEntryReplays() {
        assertTrue(
            "离场必须停播，否则同款播完后无法重放",
            world().contains("if (!still) HandPaintTimeline.stop(handPaintPlay)"),
        )
    }

    @Test
    fun stopIsWhatAllowsTheNextReplay() {
        val play = HandPaintTimeline.Play()
        assertTrue(HandPaintTimeline.start(play, 1, 1_000L, 1000))
        val afterFinish = 1_000L + play.durationMs + 1
        assertFalse("阳性对照：不停播时同款永远不再起播", HandPaintTimeline.start(play, 1, afterFinish, 1000))
        HandPaintTimeline.stop(play)
        assertTrue("停播后再次进息屏应重新起播", HandPaintTimeline.start(play, 1, afterFinish, 1000))
        assertTrue("重播从零开始", HandPaintTimeline.progressAt(play, afterFinish) < 0.01f)
    }

    @Test
    fun rendererCapsOneFrameByCopyBudget() {
        val r = renderer()
        assertTrue(
            "单帧补画必须按对称副本折算上限",
            r.contains("val budget = HandPaintGeometry.pointsPerFrame(silk.spirals, silk.rotates, silk.mirror)"),
        )
        assertTrue("必须真的截断到预算", r.contains("minOf(range[1], range[0] + budget)"))
        assertTrue("必须回报未补完的点数", r.contains("pending = range[1] - end"))
    }

    /** 阳性对照：整段一次画完就是解锁转场卡数百毫秒的成因。 */
    @Test
    fun negativeControlWholeRemainderInOneFrame() {
        assertFalse(
            "一次画完剩余全部点即缺陷本身",
            renderer().contains("drawRange(target, range[0], range[1])\n        drawnCount = range[1]"),
        )
    }

    @Test
    fun worldKeepsRequestingFramesWhilePointsPending() {
        val w = world()
        assertTrue("未补完必须续帧", w.contains("if (pend > 0 || (still && HandPaintTimeline.needsFrame(handPaintPlay, now))) onFrameReady()"))
        assertTrue("挂载方要看见未补完", w.contains("if ((handPaintRenderer?.pending() ?: 0) > 0) return true"))
        assertTrue("日志要带未补完数", w.contains("pend=\$pend"))
    }

    /** 收口必须有正向证据：零新增既可能是画完，也可能是再也没画。 */
    @Test
    fun completionLeavesPositiveEvidence() {
        val w = world()
        assertTrue("补画收口必须有正向日志", w.contains("\"world-handpaint-done style=\$style"))
        assertTrue(
            "同一款同一轮只记一次",
            w.contains("(style != handPaintDoneStyle || handPaintPlay.originMs != handPaintDoneOrigin)"),
        )
    }

    /** 后台队列满时提交会被拒；不复位请求标记 = 本进程内手绘永久 pending。 */
    @Test
    fun rejectedParseSubmitMustBeRetried() {
        val w = world()
        assertTrue(
            "被拒后必须复位请求标记",
            Regex("""handPaintLoading\.set\(false\)\s*\n\s*//[^\n]*\n(\s*//[^\n]*\n)*\s*handPaintRequested = -1\s*\n\s*logThrottled\("world-handpaint-noworker"""")
                .containsMatchIn(w),
        )
        assertTrue(
            "阳性对照：只退出 loading 不复位 requested，下一帧会早退",
            w.contains("if (handPaintRequested == style) return"),
        )
    }
}
