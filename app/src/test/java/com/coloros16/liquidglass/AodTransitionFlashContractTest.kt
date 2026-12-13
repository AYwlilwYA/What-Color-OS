package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 三态过渡闪烁契约：换态首帧不得沿用上一条边，独立窗口首帧不得是 0 尺寸。
 *
 * 真机取证（C15）：熄屏/点亮瞬间桥还停在上一条边，泵按旧边末帧渲染 60~130ms，
 * 熄屏时还叠着旧的整屏淡出（world-exit-fade shown=0.57）⇒ 息屏闪一下/整屏黑一帧。
 */
class AodTransitionFlashContractTest {

    private fun handoff(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/hook/AodHandoffHook.kt").readText()

    private fun stage(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()

    private fun world(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodWorldLayer.kt").readText()

    private fun body(text: String, fn: String): String {
        val start = Regex("""^\s*(override |internal |private )*fun $fn\b""", RegexOption.MULTILINE)
            .find(text)?.range?.first ?: error("取不到 $fn")
        var depth = 0
        var i = text.indexOf('{', start)
        val from = i
        while (i < text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(from, i + 1)
                }
            }
            i++
        }
        error("$fn 括号不闭合")
    }

    /** 系统起播必须立刻把新边写进桥：只等后续 emit 会按上一条边末帧多画几十毫秒。 */
    @Test
    fun startHandsBridgeToNewEdge() {
        val src = handoff()
        val start = body(src, "recordStart")
        assertTrue("起播后交接桥", start.contains("handBridgeStart(edge)"))
        val hand = body(src, "handBridgeStart")
        assertTrue("用新边 t=0 占位", hand.contains("onSystemProgress(edge, 0f)"))
        assertTrue("同边不重写", hand.contains("prev == edge"))
        assertTrue("门控关闭不写桥", hand.contains("refreshGate()"))
        assertTrue("V2 自驱时不抢桥", hand.contains("TransitionSignalBus.gateOpen()"))
    }

    /** 独立窗口挂层早于系统布局：必须先给定尺寸，否则首帧 0 尺寸整片空白。 */
    @Test
    fun overlayHostSizedBeforeMount() {
        val src = stage()
        val host = body(src, "ensureOverlayHost")
        val add = host.indexOf("wm.addView(host, lp)")
        val measure = host.indexOf("host.measure(")
        val layout = host.indexOf("host.layout(0, 0")
        assertTrue("先加窗", add >= 0)
        assertTrue("加窗后立刻量尺寸", measure > add)
        assertTrue("量完立刻布局", layout > measure)
        val mount = body(src, "mountOverlayStage")
        assertTrue("挂层日志带窗口尺寸", mount.contains("size="))
    }

    /**
     * 重叠边留痕：桌面熄屏中途由 HOME_TO_AOD 改发 LOCK_TO_AOD（首帧 t 已在中段）时，
     * 即使旧边不是 SYSTEM_PUMP 在播也必须打一条，否则「跳变」无从取证。
     */
    @Test
    fun supersedeLoggedForSameTargetEvenWhenNotPlaying() {
        val fn = body(handoff(), "noteSupersede")
        assertTrue("同终态算重叠", fn.contains("val sameTarget = old.to == edge.to"))
        assertTrue("非播放但同终态仍要打", fn.contains("if (!st.playing && !sameTarget) return"))
        assertTrue("日志带新边进度", fn.contains("tNew=%.3f"))
    }

    /**
     * 一次熄屏系统会连发三条边（HOME_TO_AOD → HOME_TO_LOCK → LOCK_TO_AOD，约 280ms 内）。
     * 边日志按边名分键：共用一键时中间那条会被节流吞掉，事后无从对账。
     */
    @Test
    fun edgeChangeLoggedPerEdge() {
        val src = handoff()
        assertTrue("起播分支按边名分键", src.contains("logThrottled(\"aod-edge-\${edge.name}\", \"edge=\$edge from=\$lastFrom to=\$lastTo\${fallbackTag()}\")"))
        assertTrue("emit 分支按边名分键", src.contains("logThrottled(\"aod-edge-\${edge.name}\", \"edge=\$edge from=\$lastFrom to=\$lastTo src=emit\${fallbackTag()}\")"))
    }

    /** 息屏根被系统复位（setVisibility(0) 里 setAlpha(1)）后的重压必须单独留痕，否则偶发亮帧无从定位。 */
    @Test
    fun aodRootRepressLoggedSeparately() {
        val guard = body(stage(), "installAodRootGuard")
        assertTrue("重压分支带独立键", guard.contains("\"stage-aod-root-rehide\""))
        assertTrue("日志带 alpha", guard.contains("alpha=\${r.alpha}"))
        assertTrue("日志带可见性", guard.contains("vis=\${r.visibility}"))
        assertTrue("以「本层会画像素」为前提（不只自绘钟）", guard.contains("layer.paintsPixels"))
        assertFalse("不许退回只认自绘钟", guard.contains("layer.selfClockBound"))
    }

    /**
     * 系统宣告新边后可能中途静默（实测熄屏换边到 LOCK_TO_AOD 后 t 冻在 0.267 约 200ms 才续）：
     * 起播就挂一次补播哨兵，避免画面冻住再跳。
     */
    @Test
    fun startArmsSelfTimedWatch() {
        val src = handoff()
        assertTrue("起播顺手挂补播哨兵", body(src, "recordStart").contains("armSelfTimedWatch()"))
        assertTrue("换边（emit 路径）也挂", body(src, "recordEmit").contains("armSelfTimedWatch()"))
    }

    /**
     * 系统泵停写可能发生在边内任意时刻（不止起播后 120ms）：帧回调发现停写要能再补一次，
     * 且带冷却，避免每帧重挂。
     */
    @Test
    fun frameCallbackResumesOnStall() {
        val src = stage()
        assertTrue("帧路径判停写", src.contains("bridge.clock.pumpStalled()"))
        assertTrue("停写当场续播", src.contains("playEdge(layer, stalledEdge)"))
        assertTrue("每停写期只接管一次", src.contains("stallResumeEdge != stalledEdge"))
        assertTrue("系统恢复后复位", src.contains("stallResumeEdge = null"))
        assertTrue("留痕", src.contains("\"stage-stall-resume\""))
        assertTrue("停写期实际出帧数要记账", src.contains("stage-stall-summary: edge=\$stallResumeEdge frames=\$stallResumeFrames"))
        assertTrue("每帧累加", src.contains("if (stallResumeEdge != null) stallResumeFrames++"))
        val hand = handoff()
        val rescue = body(hand, "requestStallRescue")
        assertTrue("有冷却", rescue.contains("STALL_RESCUE_COOLDOWN_MS"))
        assertTrue("复用单次延迟哨兵", rescue.contains("armSelfTimedWatch()"))
    }

    /** 补播哨兵自己要不接管也要留痕，否则冻帧无从定位。 */
    @Test
    fun selftimeWatchLogsBothOutcomes() {
        val src = handoff()
        assertTrue("不接管留痕", src.contains("\"aod-selftime-skip\""))
        assertTrue("接管留痕", src.contains("\"aod-selftime-take\""))
    }

    /** 整屏淡出只服务退出息屏边；边一换必须从 1 重新计，不能让旧边的淡出跨到新边。 */
    @Test
    fun exitFadeRestartsOnEdgeChange() {
        val fn = body(world(), "slewExitFade")
        assertTrue("换边重置 alpha", fn.contains("fade.edge != edge"))
        assertTrue("重置到全亮", fn.contains("fade.alpha = 1f"))
    }

    /**
     * 边内逐帧间隔诊断：默认零输出，只在引擎全量日志开关打开时打，且必须带 dt。
     * 用来判「过渡卡顿是我方单帧成本高还是系统没给帧」，缺 dt 或常开会污染 logcat。
     */
    @Test
    fun edgeFrameIntervalDiagnosticGatedByEngineLog() {
        val src = stage()
        assertTrue("诊断只在引擎全量日志开关打开时输出", src.contains("if (EngineLog.fullLogEnabled())"))
        assertTrue("逐帧日志带 dt", src.contains("edge-frame edge=\$edge t="))
        assertTrue("dt 缺首帧用 -1 占位", src.contains("val dt = if (lastEdgeFrameAtMs == 0L) -1L"))
        assertTrue("离开边复位取时点", src.contains("lastEdgeFrameAtMs = 0L"))
    }

    /**
     * 自绘钟不许因「上下文瞬时不可用」整颗消失：字型只随配置变，沿用上一帧即可。
     * 系统钟视图晚进树时，落位也要能补一次（落位按边+面只跑一次，错过就永不落）。
     */
    @Test
    fun selfClockSurvivesTransientContextLossAndStaticMissRetriesOnce() {
        val src = stage()
        assertTrue("字型沿用上一帧", src.contains("lastTimeTypeface"))
        assertTrue("手绘档与普通档要区分缓存", src.contains("lastTimeTypefaceHandPaint"))
        assertTrue("真的没字型才交回系统钟", src.contains("stage-selfclock-nocontext"))
        assertFalse(
            "有缓存时不许再因取不到上下文直接返回 null",
            src.contains("val ctx = clockDrawContext() ?: run {"),
        )
        assertTrue("钟 miss 单次补偿", src.contains("retryStaticClockOnce(layer)"))
        assertTrue("补偿账本存在", src.contains("private val staticClockRetry = WeakHashMap"))
        assertTrue("找回来要清账", src.contains("staticClockRetry.remove(layer)"))
        assertTrue("补偿日志带 retried", src.contains("retried=\$retried"))
        val retry = body(src, "retryStaticClockOnce")
        assertTrue("单飞（只补一次）", retry.contains("staticClockRetry[layer] = true"))
        assertTrue("掉树的层不补", retry.contains("if (!layer.isAttachedToWindow) return@post"))
    }

    /**
     * 息屏→桌面整条边只能由自建覆盖窗承载：宿主面板在桌面相位不可见，
     * 不搬窗整条边零帧，用户只看到系统硬切（不能只算「边跑完了」就算接入）。
     */
    @Test
    fun aodToHomeMigratesToOverlayWhenHostInvisible() {
        val src = stage()
        val pump = body(src, "pump")
        assertTrue(
            "宿主不可见时判到直接桌面边",
            pump.contains("edgeNow == TransitionEdge.AOD_TO_HOME && !layer.isShown"),
        )
        assertTrue("同一条边只搬一次", pump.contains("overlayEdge != edgeNow"))
        assertTrue("边已走完不再补挂空窗", pump.contains("edgeLeft") && pump.contains("it.t < 1f"))
        assertTrue("摘层后改挂覆盖窗", pump.contains("mountOverlayAfterDetach(edgeNow, ownHost)"))
        val move = body(src, "mountOverlayAfterDetach")
        assertTrue("先取 context 再摘层", move.indexOf("stageContext()") < move.indexOf("onDetach(host)"))
        assertTrue("按息屏面放行（宿主类名只会判成锁屏）", move.contains("SceneState.AOD"))
        assertTrue("息屏系边挂覆盖窗要带放行面", src.contains("mountOverlayStage(edge, ctx, SceneState.AOD)"))
        val prep = body(src, "prepareLockStage")
        assertTrue(
            "边一建立就备好覆盖窗（等帧泵发现宿主不可见会先露桌面再被黑底盖一遍）",
            prep.contains("edge == TransitionEdge.AOD_TO_HOME && overlayEdge != edge") &&
                prep.contains("mountOverlayStageForAodExit(edge)"),
        )
        assertTrue(
            "息屏→桌面走同一条尾淡（按息屏进度提前淡完会露下层黑底）",
            src.contains("StageOverlayFadePolicy.alpha(edge, params.t, sceneLayers.homeAlpha)") &&
                !src.contains("aodExitAlpha"),
        )
        val removal = body(src, "scheduleOverlayRemoval")
        assertTrue("预建窗撤窗任务要认 token", removal.contains("if (token != overlayReleaseToken) return@Runnable"))
    }

    /**
     * 断帧（>100ms 无落屏帧）必须常开可统计：它才是「冻一下再跳」的真身，
     * 而全量日志开关默认关，不能把取证能力挂在它后面。
     */
    @Test
    fun edgeFrameGapCountedWithoutFullLog() {
        val src = stage()
        assertTrue("断帧阈值常量", src.contains("EDGE_FRAME_GAP_MS = 100L"))
        assertTrue("断帧单边封顶", src.contains("EDGE_GAP_LOG_MAX"))
        assertTrue("断帧日志带 dt 与 n", src.contains("\"stage-edge-gap edge=\$edge dt=\${dt}ms"))
        assertTrue("按边归零计数", src.contains("if (edgeGapEdge != edge)"))
        assertTrue("只统计未落位的边", src.contains("val edgeTicking = edge != null && params.t < 1f"))
        assertTrue("断帧日志不吃全量开关", !src.substring(
            src.indexOf("stage-edge-gap"), src.indexOf("if (EngineLog.fullLogEnabled()"),
        ).contains("fullLogEnabled"))
    }
}
