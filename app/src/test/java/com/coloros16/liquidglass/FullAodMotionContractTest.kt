package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.FullAodMotion
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FullAodMotionContractTest {

    private val out = FloatArray(2)

    private fun a0(edge: TransitionEdge, t: Float): Float {
        FullAodMotion.sample(edge, t, out)
        return out[0]
    }

    @Test
    fun durationsFollowOwnLongestTrack() {
        assertEquals(250L, FullAodMotion.durationMs(TransitionEdge.AOD_TO_LOCK))
        assertEquals(1300L, FullAodMotion.durationMs(TransitionEdge.LOCK_TO_AOD))
        assertEquals(350L, FullAodMotion.durationMs(TransitionEdge.AOD_TO_HOME))
        assertEquals(800L, FullAodMotion.durationMs(TransitionEdge.HOME_TO_AOD))
    }

    @Test
    fun aodToHomeFadesInsideItsShorterTrack() {
        val doneAt = 250f / 350f
        assertTrue("轨道 250ms 内就退完", a0(TransitionEdge.AOD_TO_HOME, doneAt) <= 1e-4f)
        assertTrue("轨道结束前仍在可见", a0(TransitionEdge.AOD_TO_HOME, 0.4f) > 0f)
        assertEquals(0f, a0(TransitionEdge.AOD_TO_HOME, 1f), 1e-6f)
    }

    @Test
    fun lockHomeEdgesKeepSystemDuration() {
        assertEquals(
            SystemSceneMotion.durationOf(TransitionEdge.LOCK_TO_HOME),
            FullAodMotion.durationMs(TransitionEdge.LOCK_TO_HOME),
        )
        assertEquals(
            SystemSceneMotion.durationOf(TransitionEdge.HOME_TO_LOCK),
            FullAodMotion.durationMs(TransitionEdge.HOME_TO_LOCK),
        )
    }

    @Test
    fun leavingAodRunsFromOneToZero() {
        for (edge in listOf(TransitionEdge.AOD_TO_LOCK, TransitionEdge.AOD_TO_HOME)) {
            assertEquals(1f, a0(edge, 0f), 1e-6f)
            assertEquals(0f, a0(edge, 1f), 1e-6f)
            var last = 1f
            var t = 0f
            while (t <= 1f) {
                val v = a0(edge, t)
                assertTrue("非单调 edge=$edge t=$t v=$v", v <= last + 1e-6f)
                last = v
                assertTrue("越界 edge=$edge t=$t v=$v", v >= -1e-6f && v <= 1f + 1e-6f)
                t += 0.05f
            }
        }
    }

    @Test
    fun enteringAodRunsFromZeroToOne() {
        for (edge in listOf(TransitionEdge.LOCK_TO_AOD, TransitionEdge.HOME_TO_AOD)) {
            assertEquals(0f, a0(edge, 0f), 1e-6f)
            assertEquals(1f, a0(edge, 1f), 1e-6f)
        }
    }

    @Test
    fun leavingTwoLayersUseDifferentCurves() {
        FullAodMotion.sample(TransitionEdge.AOD_TO_LOCK, 0.5f, out)
        assertTrue("两层曲线必须不同", kotlin.math.abs(out[0] - out[1]) > 1e-3f)
        assertTrue("首层应更快退场", out[0] < out[1])
    }

    @Test
    fun returningFromLockSettlesSmoothlyWithoutOvershoot() {
        assertEquals("首帧从 0 起", 0f, a0(TransitionEdge.LOCK_TO_AOD, 0f), 1e-6f)
        assertEquals("末帧精确到 1", 1f, a0(TransitionEdge.LOCK_TO_AOD, 1f), 1e-6f)
        var peak = 0f
        var last = 0f
        var t = 0f
        while (t <= 1f) {
            val v = a0(TransitionEdge.LOCK_TO_AOD, t)
            assertTrue("整屏交叉淡不得过冲 t=$t v=$v", v <= 1f + 1e-6f)
            assertTrue("必须单调不减 t=$t v=$v last=$last", v >= last - 1e-6f)
            peak = maxOf(peak, v)
            last = v
            t += 0.01f
        }
        assertEquals("峰值封顶在 1", 1f, peak, 1e-6f)
        // 阳性对照：前 20% 就冲到顶 ⇒ 剩下 4/5 时长空等，「交接不顺畅」的真因
        assertTrue(
            "前 20% 进度只走一小段（实测 ${a0(TransitionEdge.LOCK_TO_AOD, 0.2f)}）",
            a0(TransitionEdge.LOCK_TO_AOD, 0.2f) < 0.4f,
        )
        assertTrue(
            "中段必须停在中间值附近（实测 ${a0(TransitionEdge.LOCK_TO_AOD, 0.5f)}）",
            a0(TransitionEdge.LOCK_TO_AOD, 0.5f) in 0.35f..0.65f,
        )
    }

    @Test
    fun lockHomeEdgesCarryNoAodTrack() {
        for (edge in listOf(TransitionEdge.LOCK_TO_HOME, TransitionEdge.HOME_TO_LOCK)) {
            assertEquals(0f, a0(edge, 0.5f), 1e-6f)
            assertEquals(0f, out[1], 1e-6f)
        }
    }

    @Test
    fun catalogRoutesFullscreenThroughOwnMotion() {
        val text = source("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodSceneCatalog.kt")
        assertTrue(
            "全景款时长必须走 FullAodMotion",
            text.contains("ID_FULLSCREEN) return FullAodMotion.durationMs(edge)"),
        )
    }

    @Test
    fun previewOverridesAodAlphaForFullForm() {
        val text = source("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt")
        assertTrue("sampleLayers 必须调用覆盖", text.contains("applyFullAodAlpha()"))
        assertTrue("只对全景形态生效", text.contains("style.form != AodForm.FULL"))
        assertTrue("必须写回 aodAlpha", text.contains("layers.aodAlpha = fullAodOut[0].coerceIn(0f, 1f)"))
    }

    @Test
    fun fullFormAlphaMustReachTheNonSceneDrawPath() {
        val text = source("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt")
        assertTrue(
            "全景款无场景契约，走非 SCENE 分支，必须在那里算覆盖",
            text.contains("applyFullAodAlpha()\n                logPreviewFrame(params.maskEnabled)"),
        )
        assertTrue(
            "离场态按息屏轨道淡出（全景走 FullAodMotion、其余走息屏层轨道）",
            text.contains("canvas, e.from, pw, ph, stateAlpha(e.from, e, true),"),
        )
        assertTrue(
            "入场态不跟着淡，避免与遮罩双重衰减",
            text.contains("canvas, e.to, pw, ph, stateAlpha(e.to, e, false),"),
        )
        assertTrue(
            "淡出规则收在引擎件，预览只做转发",
            text.contains("SeamProfilePolicy.aodSelfAlpha(full, edge, leaving, layers.aodAlpha)"),
        )
    }

    @Test
    fun fullFormLockToAodIsDirectFadeNotReveal() {
        val seam = com.coloros16.liquidglass.engine.SeamProfilePolicy
        assertTrue("全景锁屏→息屏必须走整屏直淡", seam.fullFadeEdge(true, TransitionEdge.LOCK_TO_AOD))
        for (edge in TransitionEdge.entries) {
            if (edge != TransitionEdge.LOCK_TO_AOD) {
                assertTrue("只有锁屏→息屏直淡，edge=$edge", !seam.fullFadeEdge(true, edge))
            }
            assertTrue("非全景不直淡，edge=$edge", !seam.fullFadeEdge(false, edge))
        }
    }

    @Test
    fun lockSelfAlphaOnlyFadesOnFullReturn() {
        val seam = com.coloros16.liquidglass.engine.SeamProfilePolicy
        val a = 0.35f
        assertEquals("全景回息屏：锁屏层按息屏轨道反向淡出", 0.65f,
            seam.lockSelfAlpha(true, TransitionEdge.LOCK_TO_AOD, true, a), 1e-6f)
        assertEquals("入场侧不淡", 1f,
            seam.lockSelfAlpha(true, TransitionEdge.LOCK_TO_AOD, false, a), 1e-6f)
        assertEquals("非全景不动锁屏层", 1f,
            seam.lockSelfAlpha(false, TransitionEdge.LOCK_TO_AOD, true, a), 1e-6f)
        for (edge in TransitionEdge.entries) {
            if (edge != TransitionEdge.LOCK_TO_AOD) {
                assertEquals("其余边锁屏层保持不透明，edge=$edge", 1f,
                    seam.lockSelfAlpha(true, edge, true, a), 1e-6f)
            }
        }
        assertEquals("过冲钳到 0", 0f,
            seam.lockSelfAlpha(true, TransitionEdge.LOCK_TO_AOD, true, 1.2f), 1e-6f)
    }

    /** ★整屏交叉淡不许露底：任一刻两层真实可见度之和必须为 1。 */
    @Test
    fun fullCrossFadeLayersSumToOne() {
        for (a in listOf(0f, 0.1f, 0.25f, 0.5f, 0.75f, 0.9f, 1f)) {
            val lk = com.coloros16.liquidglass.engine.SeamProfilePolicy.lockSelfAlpha(
                true, TransitionEdge.LOCK_TO_AOD, true, a,
            )
            val ad = com.coloros16.liquidglass.engine.SeamProfilePolicy.aodSelfAlpha(
                true, TransitionEdge.LOCK_TO_AOD, false, a,
            )
            assertEquals("a=$a 两层必须互补", 1f, lk + ad, 1e-6f)
        }
    }

    @Test
    fun directSamplingIsPositionLinear() {
        for (p in listOf(0f, 0.2f, 0.5f, 0.8f, 1f)) {
            FullAodMotion.sample(TransitionEdge.LOCK_TO_AOD, p, out, direct = true)
            assertEquals("回息屏直淡跟位置走 p=$p", p, out[0], 1e-6f)
            assertEquals("两层同值 p=$p", p, out[1], 1e-6f)
            FullAodMotion.sample(TransitionEdge.AOD_TO_LOCK, p, out, direct = true)
            assertEquals("离开息屏反向跟位置走 p=$p", 1f - p, out[0], 1e-6f)
        }
        FullAodMotion.sample(TransitionEdge.AOD_TO_HOME, 250f / 350f, out, direct = true)
        assertEquals("去桌面轨道在 250/350 处退完", 0f, out[0], 1e-6f)
    }

    @Test
    fun previewWiresFullFadeWithoutMask() {
        val text = source("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt")
        assertTrue(
            "全景回息屏必须关掉圆遮罩并让两层外轨都满不透明",
            text.contains(
                "if (SeamProfilePolicy.fullFadeEdge(style.form == AodForm.FULL, e)) {\n" +
                    "                    params.maskEnabled = false\n" +
                    "                    params.srcAlpha = 1f\n" +
                    "                    params.dstAlpha = 1f\n" +
                    "                }",
            ),
        )
        assertTrue(
            "锁屏层可见度也收在引擎件",
            text.contains("SeamProfilePolicy.lockSelfAlpha(full, edge, leaving, layers.aodAlpha)"),
        )
        assertTrue(
            "拖动按方向取有向边，锁屏→息屏才不会倒放成圆揭开",
            text.contains("val rawEdge = if (scrubP >= 0f) scrubEdge else edge") &&
                text.contains("val rawT = if (scrubP >= 0f) scrubT else t"),
        )
        assertTrue(
            "全景透明度拖动按位置线性",
            text.contains("FullAodMotion.sample(e, p, fullAodOut, direct = scrubbing)"),
        )
        assertTrue(
            "逐帧日志带上遮罩开关，供 E2 断言无圆",
            text.contains("logPreviewFrame(params.maskEnabled)"),
        )
        val controller = source("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodDisplayController.kt")
        assertTrue(
            "拖动起点必须先登记给预览，首帧方向才判得准",
            controller.contains("preview.beginScrub(scrubP)"),
        )
    }

    @Test
    fun aodSelfAlphaMatrix() {
        val alpha = 0.4f
        for (edge in TransitionEdge.entries) {
            for (leaving in listOf(true, false)) {
                assertEquals(
                    "全景形态整条边吃息屏轨道 edge=$edge leaving=$leaving",
                    alpha,
                    com.coloros16.liquidglass.engine.SeamProfilePolicy.aodSelfAlpha(true, edge, leaving, alpha),
                    1e-6f,
                )
                val seam = com.coloros16.liquidglass.engine.SeamProfilePolicy
                val want = if ((leaving && seam.revealEdge(edge)) || seam.baseHandoverEdge(edge)) alpha else 1f
                assertEquals(
                    "非全景在揭开边离场与底色交接边淡出 edge=$edge leaving=$leaving",
                    want,
                    seam.aodSelfAlpha(false, edge, leaving, alpha),
                    1e-6f,
                )
            }
        }
        assertEquals(
            "去桌面时底色按整屏淡出，不跟前景移出屏",
            alpha,
            com.coloros16.liquidglass.engine.SeamProfilePolicy.aodSelfAlpha(false, TransitionEdge.AOD_TO_HOME, true, alpha),
            1e-6f,
        )
        assertEquals(1f, com.coloros16.liquidglass.engine.SeamProfilePolicy.aodSelfAlpha(false, TransitionEdge.LOCK_TO_AOD, false, alpha), 1e-6f)
    }

    @Test
    fun onlyFullFormLeavesTheBackdropVisible() {
        for (style in com.coloros16.liquidglass.ui.aod.AodStyleCatalog.styles) {
            val want = style.form != com.coloros16.liquidglass.ui.aod.AodForm.FULL
            assertEquals("${style.id} 是否自绘不透明底", want, style.paintsOpaqueBase)
        }
    }

    @Test
    fun fullFormDimsBackdropToAliveFactor() {
        // alive 全景息屏 = 壁纸 × gray(102/255=0.400)；预览压暗后可见度必须贴着这个真值。
        val visible = 1f - SystemSceneMotion.DIM_AOD
        assertTrue("可见度 $visible 应贴近 alive 的 0.400", kotlin.math.abs(visible - 0.400f) <= 0.03f)
        val text = source("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt")
        assertTrue("全景形态不得自绘不透明整屏", text.contains("if (style.paintsOpaqueBase) {"))
    }

    @Test
    fun e2JudgeCarriesSameTruthAsEngine() {
        val script = java.io.File("../scripts/aod_full_motion_e2.py").readText()
        for (entry in listOf(
            "\"AOD_TO_LOCK\": (250.0",
            "\"LOCK_TO_AOD\": (1300.0",
            "\"AOD_TO_HOME\": (350.0",
            "\"HOME_TO_AOD\": (800.0",
        )) {
            assertTrue("E2 判据必须与引擎同真值：$entry", script.contains(entry))
        }
    }

    private fun source(path: String): String =
        java.io.File(path).readText().lines().joinToString(10.toChar().toString())
}
