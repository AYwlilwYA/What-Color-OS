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
    fun replayFollowsAodFaceNotEdgePresence() {
        val w = world()
        assertTrue("重放跟息屏面（含进息屏边）", w.contains("val aodFace = state == SceneState.AOD || (edge != null && edge.to == SceneState.AOD)"))
        assertTrue("离场才停播", w.contains("if (!aodFace) HandPaintTimeline.stop(handPaintPlay)"))
        assertTrue("进度只在息屏面按时间轴取", w.contains("val progress = if (aodFace) HandPaintTimeline.progressAt(handPaintPlay, now) else 1f"))
        assertTrue("静息判据仍以边为空为静止语义", w.contains("val still = edge == null && aodFace"))
    }

    /** 静止段参数逐帧不变，bindWorld 不会触发重绘；重放期必须每帧显式要一帧。 */
    @Test
    fun stillLoopForcesRedrawWhileReplayRuns() {
        val h = hook()
        assertTrue(
            "静止帧循环在重放期显式重绘",
            h.contains("if (AodWorldLayer.handPaintPlaying()) {") && h.contains("layer.postInvalidate()"),
        )
        assertFalse("不得改成定时轮询", h.contains("postDelayed(invalidateRun"))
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
            world().contains("if (!aodFace) HandPaintTimeline.stop(handPaintPlay)"),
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
        assertTrue("必须真的截断到预算", r.contains("minOf(to, from + budget)"))
        assertTrue("必须回报未补完的点数", r.contains("pending = rest") && r.contains("rest += to - end"))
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
        assertTrue("未补完必须续帧", w.contains("if (pend > 0 || (aodFace && HandPaintTimeline.needsFrame(handPaintPlay, now))) onFrameReady()"))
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

    /**
     * 静止态重放起播必须立刻武装帧回调：平时静止态只按防烧屏时刻唤醒，
     * 2~3 秒的重放等不到唤醒就会停在半幅（真机 08:06 实测停在 33%）。
     */
    @Test
    fun stillReplayWakesFramePumpOnStart() {
        val layer = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt").readText()
        assertTrue(
            "手绘分支必须请挂载方续帧（仅静止态）",
            layer.contains("if (worldState == SceneState.AOD && worldEdge == null) stillReplayWake?.invoke(this)"),
        )
        val h = hook()
        assertTrue("舞台必须注入续帧请求", h.contains("layer.stillReplayWake = ::wakeStillReplayFrames"))
        assertTrue("复用挂层时同样要注入", h.contains("existing.stillReplayWake = ::wakeStillReplayFrames"))
        assertTrue("武装必须走静止帧回调", h.contains("startDriftFrames(layer)"))
        assertTrue("重复请求要幂等", h.contains("if (driftFrames.containsKey(layer)) return"))
        assertFalse(
            "续帧请求不得变成定时轮询",
            h.contains("postDelayed(run, 16") || h.contains("while (true)"),
        )
    }

    /**
     * 官方 BrushLineWidth=1 是 1008 画布单位，画到 540 边长只剩 0.54px；
     * 下限取 1px 等于按 1.86 倍笔宽画，和官方画布单位口径不符。
     */
    @Test
    fun strokeWidthAllowsSubPixelToMatchVendorArt() {
        val r = renderer()
        assertTrue(
            "笔画宽度必须按画布单位等比缩放，不得钳到 1px",
            r.contains("(silk.brushLineWidth * fit[0]).coerceAtLeast(MIN_STROKE_PX)"),
        )
        assertTrue("下限只防零宽", r.contains("const val MIN_STROKE_PX = 0.1f"))
        assertFalse("不得再出现 1px 下限", r.contains("coerceAtLeast(1f)"))
    }

    @Test
    fun multiSilkReplayAdvancesAllSilks() {
        val w = world()
        assertTrue("世界层必须整组交给渲染器", w.contains("r.advance(style, silks, progress)"))
        assertTrue("时长按总帧数", w.contains("val totalFrames = silks.sumOf { it.totalFrames }"))
        assertTrue("收口按总点数", w.contains("r.drawn() >= totalPoints"))
    }
}
