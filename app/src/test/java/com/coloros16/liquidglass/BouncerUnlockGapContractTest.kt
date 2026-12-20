package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.BouncerEdgePolicy
import com.coloros16.liquidglass.engine.BouncerVeilPolicy
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Codex C15 验收四坑的修复契约：让位时序、V2 解锁边、全景主体、个性文字。 */
class BouncerUnlockGapContractTest {

    private fun read(path: String): String = File(path).readText()

    private fun body(text: String, name: String): String {
        val at = text.indexOf("fun $name(")
        if (at < 0) return ""
        var depth = 0
        var started = false
        val sb = StringBuilder()
        for (i in at until text.length) {
            val c = text[i]
            sb.append(c)
            if (c == '{') { depth++; started = true }
            if (c == '}') { depth--; if (started && depth == 0) break }
        }
        return sb.toString()
    }

    private val stageDir = "src/main/kotlin/com/coloros16/liquidglass/hook/aod"
    private val engineDir = "src/main/kotlin/com/coloros16/liquidglass/engine"

    @Test
    fun veilClearsOnlyWhenLeavingLock() {
        assertFalse("进入锁屏的边不得撤让位", BouncerVeilPolicy.clearOnEdge(TransitionEdge.AOD_TO_LOCK))
        assertFalse("回锁屏的边不得撤让位", BouncerVeilPolicy.clearOnEdge(TransitionEdge.HOME_TO_LOCK))
        assertFalse("无边不撤", BouncerVeilPolicy.clearOnEdge(null))
        assertTrue("解锁撤让位", BouncerVeilPolicy.clearOnEdge(TransitionEdge.LOCK_TO_HOME))
        assertTrue("熄屏离开锁屏也撤", BouncerVeilPolicy.clearOnEdge(TransitionEdge.LOCK_TO_AOD))

        assertFalse("锁屏静止时让位保持", BouncerVeilPolicy.clearOnStatic(SceneState.LOCK))
        assertTrue("息屏静止撤", BouncerVeilPolicy.clearOnStatic(SceneState.AOD))
        assertTrue("桌面静止撤", BouncerVeilPolicy.clearOnStatic(SceneState.HOME))
    }

    @Test
    fun bouncerAcceptsOnlyUnlockEdge() {
        assertTrue(BouncerEdgePolicy.acceptWhileBouncer(TransitionEdge.LOCK_TO_HOME))
        assertFalse(BouncerEdgePolicy.acceptWhileBouncer(TransitionEdge.AOD_TO_LOCK))
        assertFalse(BouncerEdgePolicy.acceptWhileBouncer(TransitionEdge.LOCK_TO_AOD))
        assertFalse(BouncerEdgePolicy.acceptWhileBouncer(null))
    }

    @Test
    fun stageHookPumpAndStaticUseVeilPolicy() {
        val hook = read("$stageDir/AodStageHook.kt")
        val pump = body(hook, "pump")
        assertTrue("泵必须按策略撤让位", pump.contains("BouncerVeilPolicy.clearOnEdge(edge)"))
        assertTrue(
            "V2 门开时旧桥是冻结边，不得用它清让位",
            pump.contains("!TransitionSignalBus.gateOpen() && BouncerVeilPolicy.clearOnEdge(edge)"),
        )
        assertFalse("完结旧边不得直接撤让位", pump.contains("if (edge != null) clearBouncerVeil"))
        val static = body(hook, "applyStatic")
        assertTrue("静止链必须按策略撤让位", static.contains("BouncerVeilPolicy.clearOnStatic(state)"))
        assertFalse("不得按「非锁定即撤」的裸判据", static.contains("if (state != SceneState.LOCK) clearBouncerVeil"))
    }

    @Test
    fun v2ControllerLetsUnlockEdgeThroughBouncer() {
        val controller = read("$stageDir/v2/AodStageV2Controller.kt")
        val onEdge = body(controller, "onEdge")
        assertTrue("必须按策略判定", onEdge.contains("BouncerEdgePolicy.acceptWhileBouncer(edge)"))
        assertTrue("解锁边必须放行并留痕", onEdge.contains("resume=bouncer"))
        assertTrue("放行同时清让位", onEdge.contains("AodStageHook.onBouncerChanged(false)"))
        assertTrue("其余边仍丢弃", onEdge.contains("drop=bouncer"))
        val policy = read("$engineDir/BouncerEdgePolicy.kt")
        assertTrue("策略只认解锁边", policy.contains("edge == TransitionEdge.LOCK_TO_HOME"))
    }

    @Test
    fun staticLockKeepsBokehSubjectOverlay() {
        val hook = read("$stageDir/AodStageHook.kt")
        val static = body(hook, "applyStatic")
        val bokehAt = static.indexOf("stage-static-bokeh")
        assertTrue("全景景深静止分支必须存在", bokehAt >= 0)
        val handbackAt = static.indexOf("stage-static-handback")
        assertTrue("景深分支必须在整层交回之前", handbackAt > bokehAt)
        assertTrue("分支按景深效果 id 判定", static.contains("special == EffectCatalog.LOCK_SP_BOKEH"))
        assertTrue("3D 景深同样留在叠层", static.contains("EffectCatalog.LOCK_SP_DEPTH_3D"))
        assertTrue("静止期仍要绑效果层", static.contains("applyEffect(layer, EffectOverlayPolicy.visibilityOf(state)"))
        assertTrue("静止期交回系统时钟", static.contains("layer.bindSelfClock(null)"))

        val layer = read("$stageDir/AodTransitionLayer.kt")
        val subject = body(layer, "drawSubject")
        assertFalse("主体不得再依赖自绘钟", subject.contains("selfClock ?: return"))
        assertTrue("无自绘钟时取效果层强度", subject.contains("selfClock?.alpha"))
    }

    @Test
    fun textStylePassesGreetingToWorldLayer() {
        val hook = read("$stageDir/AodStageHook.kt")
        val world = body(hook, "applyWorld")
        assertTrue("无世界契约也要带问候旗标", world.contains("greeting = id == AodStyleCatalog.ID_TEXT"))
        val layer = read("$stageDir/AodTransitionLayer.kt")
        val bind = body(layer, "bindWorld")
        assertTrue("绑定时接收问候旗标", bind.contains("greeting: Boolean = false"))
        assertTrue("同参判重含问候", bind.contains("this.greeting != greeting"))
        val draw = body(layer, "drawGreeting")
        assertTrue("真机绘制问候语", draw.contains("AodStageHook.greetingText") && draw.contains("greetingPainter.draw("))
        assertTrue("问候语只在息屏面", draw.contains("if (face != SceneState.AOD) return"))
        assertTrue("落画日志可取证", draw.contains("greeting-draw"))
    }
}
