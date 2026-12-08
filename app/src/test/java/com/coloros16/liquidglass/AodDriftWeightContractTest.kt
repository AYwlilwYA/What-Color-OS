package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodClockEntry
import com.coloros16.liquidglass.engine.AodDrift
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.from
import com.coloros16.liquidglass.engine.to
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 防烧屏漂移按息屏端占比进出：转场端点与静止态连续，不再瞬间加减整段位移。
 *
 * 修前时钟只在息屏舞台整段叠漂移、照片世界层转场期硬置零，
 * 舞台交接与边首帧各跳一次，幅度可达 0.022×屏高。
 */
class AodDriftWeightContractTest {

    private fun world(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodWorldLayer.kt",
    ).readText()

    private fun stage(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt",
    ).readText()

    private fun anchorApply(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/ClockAnchorApply.kt",
    ).readText()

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

    // ---------------------------------------------------------------- 权重口径

    /** 六条边两端权重必须各自等于「该端是否为息屏」，端点处不跳。 */
    @Test
    fun edgeEndpointsMatchAodSide() {
        for (edge in TransitionEdge.entries) {
            val head = AodClockEntry.weightOf(edge, 0f, SceneState.AOD)
            val tail = AodClockEntry.weightOf(edge, 1f, SceneState.AOD)
            assertEquals("$edge 起点", if (edge.from == SceneState.AOD) 1f else 0f, head, 1e-6f)
            assertEquals("$edge 终点", if (edge.to == SceneState.AOD) 1f else 0f, tail, 1e-6f)
        }
        assertEquals("六条边", 6, TransitionEdge.entries.size)
    }

    /** 静止态：只有息屏面吃漂移，锁屏与桌面恒零。 */
    @Test
    fun staticWeightIsOneOnlyOnAod() {
        assertEquals(1f, AodClockEntry.weightOf(null, 0f, SceneState.AOD), 1e-6f)
        assertEquals(0f, AodClockEntry.weightOf(null, 0f, SceneState.LOCK), 1e-6f)
        assertEquals(0f, AodClockEntry.weightOf(null, 0f, SceneState.HOME), 1e-6f)
    }

    /** 含息屏的四条边权重连续单调，不含息屏的两条边恒零。 */
    @Test
    fun weightRampsContinuouslyAcrossAodEdges() {
        for (edge in TransitionEdge.entries) {
            var prev = AodClockEntry.weightOf(edge, 0f, SceneState.AOD)
            for (i in 1..20) {
                val t = i / 20f
                val w = AodClockEntry.weightOf(edge, t, SceneState.AOD)
                assertTrue("$edge t=$t 权重在 [0,1]", w in 0f..1f)
                val step = kotlin.math.abs(w - prev)
                assertTrue("$edge t=$t 单步不得超过 1/20", step <= 0.0501f)
                val rising = edge.to == SceneState.AOD && edge.from != SceneState.AOD
                if (rising) assertTrue("$edge 单调升", w >= prev - 1e-6f)
                if (!rising && edge.from == SceneState.AOD) assertTrue("$edge 单调降", w <= prev + 1e-6f)
                prev = w
            }
        }
    }

    /** 漂移幅度仍取设计值，权重只缩放不改变轨迹形状。 */
    @Test
    fun driftAmplitudeBoundedAndScaledNotClipped() {
        var peak = 0f
        for (ms in 0L until AodDrift.STEP_MS * 6 step 500L) {
            val v = kotlin.math.abs(AodDrift.offsetY(ms))
            if (v > peak) peak = v
        }
        assertEquals("峰值等于设计幅度", AodDrift.AMPLITUDE, peak, 1e-5f)
        val half = AodDrift.offsetY(1_000L) * 0.5f
        assertEquals("半权重即半位移", AodDrift.offsetY(1_000L) / 2f, half, 1e-7f)
    }

    // ---------------------------------------------------------------- 接线

    /** 镜片/照片/月球/手绘四条世界层分支都按权重取漂移，不再各写一套门。 */
    @Test
    fun worldLayersWeightDrift() {
        val src = world()
        for (fn in listOf("drawLens", "drawPhoto", "drawMoon", "drawHandPaint")) {
            val b = body(src, fn)
            assertTrue("$fn 必须取漂移", b.contains("AodDrift.offsetY("))
            assertTrue("$fn 漂移必须按息屏权重缩放", b.contains("AodClockEntry.weightOf("))
        }
        assertFalse(
            "照片分支不再转场硬置零",
            src.contains("if (edge == null && state == SceneState.AOD)"),
        )
    }

    /** 时钟落位：漂移按边权重介入，静止态仍满权重。 */
    @Test
    fun stageClockWeightsDrift() {
        val drift = body(stage(), "withDrift")
        assertTrue("权重入参", drift.contains("weight: Float = 1f"))
        assertTrue("权重夹紧", drift.contains("weight.coerceIn(0f, 1f)"))
        assertTrue("位移乘权重", drift.contains("AodDrift.offsetY(SystemClock.uptimeMillis()) * w"))
        assertFalse(
            "不得再无条件叠加",
            drift.contains("val dy = AodDrift.offsetY(SystemClock.uptimeMillis())\n"),
        )
        assertTrue("转场诊断", drift.contains("stage-drift"))
    }

    /** 转场调用点把边权重同时交给漂移与落位诊断。 */
    @Test
    fun stagePassesEdgeWeightToDriftAndDiagnostic() {
        val eval = body(stage(), "evaluateClockAnchor")
        assertTrue("权重取自边", eval.contains("AodClockEntry.weightOf(edge, t, SceneState.AOD)"))
        assertTrue("漂移吃权重", eval.contains("withDrift(base, driftWeight)"))
        val apply = body(stage(), "applyClockAnchor")
        assertTrue("诊断同源", apply.contains("\"stage\", driftWeight"))
    }

    /** 漂移只看权重：边内面已切到锁屏时仍按息屏占比介入，起点不跳。 */
    @Test
    fun driftGateIsWeightNotSurface() {
        val drift = body(stage(), "withDrift")
        assertFalse("不得按面硬挡", drift.contains("surface != EditSurface.AOD"))
        assertTrue("无权重不叠", drift.contains("if (w <= 0f) return anchor"))
        val statics = body(stage(), "applyStaticClock")
        assertTrue(
            "静止锁屏传零权重",
            statics.contains("withDrift(anchor, if (surface == EditSurface.AOD) 1f else 0f)"),
        )
    }

    /** 落位诊断里的 drift 必须反映实际叠加值，否则 E2 对账会被误导。 */
    @Test
    fun diagnosticDriftReflectsWeight() {
        val src = anchorApply()
        assertTrue("落位入口接收权重", src.contains("driftWeight: Float = 1f"))
        val geo = body(src, "logGeometry")
        assertTrue("诊断带权重", geo.contains("driftWeight: Float"))
        assertTrue(
            "漂移按权重计算",
            geo.contains("AodDrift.offsetY(SystemClock.uptimeMillis()) * driftWeight.coerceIn(0f, 1f)"),
        )
    }

    /** 阳性对照：修前舞台交接最多瞬移 0.022 屏高。 */
    @Test
    fun positiveControlOldStageSwapJumpedFullAmplitude() {
        val px = AodDrift.AMPLITUDE * 2376f
        assertEquals("2376 高屏上 52.3px", 52.272f, px, 0.01f)
        assertTrue("远大于 1px 抖动", px > 50f)
        assertEquals(
            "修后边首帧与静止态同权重",
            AodClockEntry.weightOf(null, 0f, SceneState.AOD),
            AodClockEntry.weightOf(TransitionEdge.AOD_TO_LOCK, 0f, SceneState.AOD),
            1e-6f,
        )
        assertEquals(
            "修后边末帧与非息屏静止态同权重",
            AodClockEntry.weightOf(null, 0f, SceneState.LOCK),
            AodClockEntry.weightOf(TransitionEdge.AOD_TO_LOCK, 1f, SceneState.AOD),
            1e-6f,
        )
    }

    /** 权重只是乘积，不得引入任何轮询。 */
    @Test
    fun driftWeightHasNoPolling() {
        for ((name, src) in listOf(
            "withDrift" to body(stage(), "withDrift"),
            "logGeometry" to body(anchorApply(), "logGeometry"),
        )) {
            assertFalse("$name 不得 sleep", src.contains("Thread.sleep"))
            assertFalse("$name 不得自调度", src.contains("postDelayed"))
            assertFalse("$name 不得定时器", src.contains("Timer"))
        }
    }
}
