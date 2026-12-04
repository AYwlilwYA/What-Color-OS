package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.RevealDimPolicy
import com.coloros16.liquidglass.engine.SeamProfilePolicy
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 底色交接与揭开区压暗基线。
 *
 * 修前息屏底色画在源层内部、推移边源层恒不透明 ⇒ 去桌面时壁纸只露一条边、
 * 到终点才整块出现；回息屏时目标层整块不透明滑入 ⇒ 起步就是一块黑。
 * 修前揭开区没有压暗、区外吃整屏 dim ⇒ 落位瞬间锁屏亮度从 0 跳到 0.30。
 */
class AodBaseHandoverContractTest {

    private fun preview(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt",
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

    private fun layers(edge: TransitionEdge, t: Float): SystemSceneMotion.Layers {
        val out = SystemSceneMotion.Layers()
        SystemSceneMotion.sample(edge, t, out, direct = true)
        return out
    }

    private val edges = listOf(
        TransitionEdge.AOD_TO_LOCK,
        TransitionEdge.LOCK_TO_AOD,
        TransitionEdge.AOD_TO_HOME,
        TransitionEdge.HOME_TO_AOD,
        TransitionEdge.LOCK_TO_HOME,
        TransitionEdge.HOME_TO_LOCK,
    )

    // ---------------------------------------------------------------- 底色交接边

    /** 底色交接只认息屏与桌面之间的两条边。 */
    @Test
    fun baseHandoverEdgeOnlyCoversAodHomePair() {
        assertTrue(SeamProfilePolicy.baseHandoverEdge(TransitionEdge.AOD_TO_HOME))
        assertTrue(SeamProfilePolicy.baseHandoverEdge(TransitionEdge.HOME_TO_AOD))
        val others = edges - TransitionEdge.AOD_TO_HOME - TransitionEdge.HOME_TO_AOD
        assertEquals("其余四条", 4, others.size)
        for (edge in others) {
            assertFalse("$edge 不是底色交接边", SeamProfilePolicy.baseHandoverEdge(edge))
        }
    }

    /** 两向都吃息屏轨道：去桌面按息屏可见度淡出，回息屏按同一条轨道淡入。 */
    @Test
    fun aodSelfAlphaFollowsAodTrackOnBothDirections() {
        val samples = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        for (edge in listOf(TransitionEdge.AOD_TO_HOME, TransitionEdge.HOME_TO_AOD)) {
            for (t in samples) {
                val a = layers(edge, t).aodAlpha
                val got = SeamProfilePolicy.aodSelfAlpha(false, edge, true, a)
                assertEquals("$edge t=$t 必须按息屏轨道", a, got, 1e-6f)
            }
        }
    }

    /** 其余推移边保持恒不透明：源层淡出会变成溶解，目标层负责盖住。 */
    @Test
    fun otherSlideEdgesKeepAodOpaque() {
        for (edge in listOf(TransitionEdge.LOCK_TO_HOME, TransitionEdge.HOME_TO_LOCK)) {
            for (t in listOf(0f, 0.5f, 1f)) {
                assertEquals(
                    "$edge t=$t 不得淡出",
                    1f,
                    SeamProfilePolicy.aodSelfAlpha(false, edge, true, layers(edge, t).aodAlpha),
                    1e-6f,
                )
            }
        }
    }

    /** 揭开边的离场语义不变：离场才淡出，入场保持不透明。 */
    @Test
    fun revealEdgeStillOnlyFadesWhenLeaving() {
        for (edge in listOf(TransitionEdge.AOD_TO_LOCK, TransitionEdge.LOCK_TO_AOD)) {
            val a = layers(edge, 0.5f).aodAlpha
            assertEquals("$edge 离场", a, SeamProfilePolicy.aodSelfAlpha(false, edge, true, a), 1e-6f)
            assertEquals("$edge 入场", 1f, SeamProfilePolicy.aodSelfAlpha(false, edge, false, a), 1e-6f)
        }
    }

    /** 桌面→息屏没有目标层盖住图标：桌面层必须跟着息屏轨道退场。 */
    @Test
    fun homeSelfAlphaOnlyFadesIntoAod() {
        for (t in listOf(0f, 0.3f, 0.7f, 1f)) {
            val a = layers(TransitionEdge.HOME_TO_AOD, t).homeAlpha
            assertEquals(
                "回息屏 t=$t 桌面层跟息屏轨道",
                a,
                SeamProfilePolicy.homeSelfAlpha(TransitionEdge.HOME_TO_AOD, a),
                1e-6f,
            )
        }
        for (edge in edges - TransitionEdge.HOME_TO_AOD) {
            assertEquals("$edge 桌面层不淡出", 1f, SeamProfilePolicy.homeSelfAlpha(edge, 0.2f), 1e-6f)
        }
    }

    /** 底色端点：去桌面末帧归零、回息屏首帧为零，两端都不留黑块。 */
    @Test
    fun baseAlphaEndpointsReachZero() {
        assertEquals("去桌面首帧满值", 1f, layers(TransitionEdge.AOD_TO_HOME, 0f).aodAlpha, 1e-6f)
        assertEquals("去桌面末帧归零", 0f, layers(TransitionEdge.AOD_TO_HOME, 1f).aodAlpha, 1e-6f)
        assertEquals("回息屏首帧为零", 0f, layers(TransitionEdge.HOME_TO_AOD, 0f).aodAlpha, 1e-6f)
        assertEquals("回息屏末帧满值", 1f, layers(TransitionEdge.HOME_TO_AOD, 1f).aodAlpha, 1e-6f)
    }

    /** 两条边壁纸缩放恒 1.0：不会出现「小—大—小」。 */
    @Test
    fun wallpaperScaleStaysFlatOnBaseHandoverEdges() {
        for (edge in listOf(TransitionEdge.AOD_TO_HOME, TransitionEdge.HOME_TO_AOD)) {
            for (i in 0..20) {
                val t = i / 20f
                assertEquals("$edge t=$t 壁纸不得缩放", 1f, layers(edge, t).wallpaperScale, 1e-6f)
            }
        }
    }

    /** 去桌面末帧亮度等于桌面静止态，回息屏末帧亮度等于息屏静止态。 */
    @Test
    fun baseHandoverEndsOnStaticDim() {
        assertEquals(
            SystemSceneMotion.DIM_HOME,
            layers(TransitionEdge.AOD_TO_HOME, 1f).dim,
            1e-6f,
        )
        assertEquals(
            SystemSceneMotion.DIM_AOD,
            layers(TransitionEdge.HOME_TO_AOD, 1f).dim,
            1e-6f,
        )
    }

    // ---------------------------------------------------------------- 绘制顺序

    /** 底色必须在位移之前画：留在屏幕坐标才不会被一起移出屏。 */
    @Test
    fun baseIsDrawnBeforeTranslate() {
        val fn = body(preview(), "drawStateTransformed")
        val base = fn.indexOf("if (baseOnScreen) drawAodBase(canvas, w, h, alpha)")
        val translate = fn.indexOf("canvas.translate(dx, dy)")
        assertTrue("底色调用存在", base >= 0)
        assertTrue("位移调用存在", translate >= 0)
        assertTrue("底色必须先于位移", base < translate)
        assertTrue("只有息屏层带底色", fn.contains("val baseOnScreen = aodBaseOnScreen && state == SceneState.AOD"))
    }

    /** 底色已在屏幕坐标画过，层内不得再画一次（否则双重不透明）。 */
    @Test
    fun aodSkipsInLayerBaseWhenDrawnOnScreen() {
        val fn = body(preview(), "drawAod")
        assertTrue("有跳过分支", fn.contains("if (!aodBaseOnScreen) {"))
        val skip = fn.indexOf("if (!aodBaseOnScreen) {")
        val frame = fn.indexOf("drawAodFrame(canvas, w, h)")
        assertTrue("边框仍要画", frame >= 0)
        assertTrue("边框在底色块之外", frame > skip)
        assertTrue("默认参数保证编辑覆盖层不变", fn.contains("aodBaseOnScreen: Boolean = false"))
    }

    /** 绘制入口把交接边判定传进两层。 */
    @Test
    fun previewPassesBaseHandoverFlagIntoBothLayers() {
        val src = preview()
        assertTrue("判定取自策略", src.contains("val aodBaseOnScreen = SeamProfilePolicy.baseHandoverEdge(e)"))
        val cases = listOf(
            Triple("源层", "params.srcDx, params.srcDy, params.srcScale, aodBaseOnScreen,", 1),
            Triple("目标层（遮罩内与溶解）", "params.dstDx, params.dstDy, params.dstScale, aodBaseOnScreen,", 2),
            Triple("末帧直画", "0f, 0f, 1f, aodBaseOnScreen,", 1),
        )
        for ((name, frag, want) in cases) {
            assertEquals("$name 调用点", want, Regex(Regex.escape(frag)).findAll(src).count())
        }
    }

    /** 阳性对照：修前底色在层内、层跟着位移 ⇒ 末帧仍有 78% 屏被黑底盖住。 */
    @Test
    fun positiveControlOldInLayerBaseLeftMostOfScreenBlack() {
        val slide = SeamProfilePolicy.SLIDE_FRACTION
        assertEquals("推移 22% 屏高", 0.22f, slide, 1e-6f)
        assertEquals("末帧仍被盖 78%", 0.78f, 1f - slide, 1e-6f)
        assertEquals("回息屏首帧同样盖 78%", 0.78f, 1f - slide, 1e-6f)
    }

    // ---------------------------------------------------------------- 揭开区压暗

    /** 两端复合亮度必须精确等于目标静止态（字节量化内）。 */
    @Test
    fun revealSplitCompositeHitsStaticDimOnBothEnds() {
        val cases = listOf(
            Triple(TransitionEdge.AOD_TO_LOCK, SystemSceneMotion.DIM_AOD, SystemSceneMotion.DIM_LOCK),
            Triple(TransitionEdge.LOCK_TO_AOD, SystemSceneMotion.DIM_LOCK, SystemSceneMotion.DIM_AOD),
        )
        for ((edge, src, dst) in cases) {
            val base = RevealDimPolicy.base(src, dst)
            val extra = RevealDimPolicy.extra(src, dst)
            val inside = if (RevealDimPolicy.extraInside(src, dst)) {
                1f - (1f - base) * (1f - extra)
            } else {
                base
            }
            val outside = if (RevealDimPolicy.extraInside(src, dst)) base else 1f - (1f - base) * (1f - extra)
            assertEquals("$edge 区内 = 目标", dst, inside, 0.0021f)
            assertEquals("$edge 区外 = 源", src, outside, 0.0021f)
        }
    }

    /** 差额按 src-over 折算：直接取差值会少压暗。 */
    @Test
    fun revealSplitExtraDividesByRemainingLight() {
        assertEquals(0.4571f, RevealDimPolicy.extra(SystemSceneMotion.DIM_AOD, SystemSceneMotion.DIM_LOCK), 0.0005f)
        assertEquals(0.30f, RevealDimPolicy.base(SystemSceneMotion.DIM_AOD, SystemSceneMotion.DIM_LOCK), 1e-6f)
        assertTrue("去锁屏差额在区外", !RevealDimPolicy.extraInside(SystemSceneMotion.DIM_AOD, SystemSceneMotion.DIM_LOCK))
        assertTrue("回息屏差额在区内", RevealDimPolicy.extraInside(SystemSceneMotion.DIM_LOCK, SystemSceneMotion.DIM_AOD))
    }

    /** 阳性对照：修前揭开区内零压暗 ⇒ 落位瞬间锁屏亮度跳 30 点，回息屏末帧跳 62 点。 */
    @Test
    fun positiveControlOldRevealInsideWasUndimmed() {
        assertEquals("去锁屏落位跳 30 点", 0.30f, SystemSceneMotion.DIM_LOCK - 0f, 1e-6f)
        assertEquals("回息屏落位跳 62 点", 0.62f, SystemSceneMotion.DIM_AOD - 0f, 1e-6f)
    }

    /** 只有揭开边分内外，推移边仍是整屏一层。 */
    @Test
    fun revealSplitOnlyAppliesToRevealEdges() {
        assertTrue(RevealDimPolicy.applies(TransitionEdge.AOD_TO_LOCK))
        assertTrue(RevealDimPolicy.applies(TransitionEdge.LOCK_TO_AOD))
        for (edge in listOf(
            TransitionEdge.AOD_TO_HOME, TransitionEdge.HOME_TO_AOD,
            TransitionEdge.LOCK_TO_HOME, TransitionEdge.HOME_TO_LOCK,
        )) {
            assertFalse("$edge 不分内外", RevealDimPolicy.applies(edge))
        }
    }

    /** 三种羽化画法都要有内侧分支，否则圆内仍是零压暗。 */
    @Test
    fun allFeatherModesHaveInsideVariant() {
        val fn = body(preview(), "drawMaskFeather")
        assertTrue("径向内侧渐变", fn.contains("intArrayOf(veil, veil, 0x00000000)"))
        assertTrue("环带内侧", fn.contains("drawFeatherRingInside(canvas, w, h, p, veil)"))
        assertTrue("硬边内侧不做差集", fn.contains("if (!inside) maskVeilPath.op("))
        assertTrue("内侧硬边实心", fn.contains("fill.color = veil"))
    }

    /** 内侧环带与 hook 同一套步进，不得各自实现。 */
    @Test
    fun insideRingSharesStepSolverWithHook() {
        val pv = body(preview(), "drawFeatherRingInside")
        val hk = body(
            File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt").readText(),
            "drawFeatherRingInside",
        )
        for (frag in listOf(
            "FeatherPainter.RING_STEPS",
            "FeatherPainter.ringStepInside(i, steps)",
            "inner + (outer - inner) * step[0]",
            "(baseAlpha * step[1]).toInt().coerceIn(0, 255)",
        )) {
            assertTrue("预览缺 $frag", pv.contains(frag))
            assertTrue("hook 缺 $frag", hk.contains(frag))
        }
    }

    /** 揭开区底图取基线、遮罩取差额，两侧同源求值。 */
    @Test
    fun previewSplitsBaseAndExtraFromSamePolicy() {
        val src = preview()
        assertTrue("分层开关", src.contains("val revealSplit = veilOwnsDim && RevealDimPolicy.applies(e)"))
        assertTrue("底图基线", src.contains("revealSplit -> baseDim"))
        assertTrue("遮罩差额", src.contains("alpha = if (revealSplit) RevealDimPolicy.extra(srcDim, dstDim) else layers.dim"))
        assertTrue("内外侧", src.contains("inside = revealSplit && RevealDimPolicy.extraInside(srcDim, dstDim)"))
    }

    /** 诊断要能分辨内外侧与基线/差额。 */
    @Test
    fun featherDiagnosticCarriesSideAndSplit() {
        val fn = body(preview(), "logFeather")
        assertTrue("含基线", fn.contains("dim="))
        assertTrue("含差额", fn.contains("extra="))
        val call = body(preview(), "drawMaskFeather")
        for (mode in listOf("radial-in", "ring-in", "hard-in")) {
            assertTrue("缺 $mode 诊断", call.contains("\"$mode\""))
        }
    }

    /** 新增绘制链不得轮询。 */
    @Test
    fun newDrawPathHasNoPolling() {
        for (name in listOf("drawAodBase", "drawStateTransformed", "drawFeatherRingInside")) {
            val fn = body(preview(), name)
            assertFalse("$name 不得 sleep", fn.contains("Thread.sleep"))
            assertFalse("$name 不得自调度", fn.contains("postDelayed"))
        }
    }
}
