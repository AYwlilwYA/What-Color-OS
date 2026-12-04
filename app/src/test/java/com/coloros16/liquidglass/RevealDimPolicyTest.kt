package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.FeatherPainter
import com.coloros16.liquidglass.engine.RevealDimPolicy
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SeamProfilePolicy
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 揭开边压暗分层：遮罩只交接区域，区内取目标态、区外取源态。
 *
 * 修前遮罩内侧透明，落位瞬间由静止态补上整屏压暗 ⇒ 锁屏 30 点、息屏 62 点的亮度跳变。
 */
class RevealDimPolicyTest {

    private fun layer(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt",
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

    /** 两次 src-over 的合成不透明度。 */
    private fun composite(first: Float, second: Float): Float =
        first + second * (1f - first)

    // ---------------------------------------------------------------- 策略合成

    /** 区外铺「基线 + 额外」后必须精确回到源态，不能多也不能少。 */
    @Test
    fun outsideSideReachesSourceDimExactly() {
        for ((src, dst) in listOf(
            SystemSceneMotion.DIM_AOD to SystemSceneMotion.DIM_LOCK,
            SystemSceneMotion.DIM_LOCK to SystemSceneMotion.DIM_AOD,
            SystemSceneMotion.DIM_HOME to SystemSceneMotion.DIM_AOD,
            SystemSceneMotion.DIM_AOD to SystemSceneMotion.DIM_HOME,
        )) {
            val base = RevealDimPolicy.base(src, dst)
            val extra = RevealDimPolicy.extra(src, dst)
            val deep = maxOf(src, dst)
            val shallow = minOf(src, dst)
            assertEquals("基线取较浅侧 src=$src dst=$dst", shallow, base, 1e-6f)
            assertEquals("深侧合成 src=$src dst=$dst", deep, composite(base, extra), 1e-6f)
        }
    }

    /** 浅侧只吃基线，不得再叠额外压暗。 */
    @Test
    fun shallowSideStaysAtBase() {
        val base = RevealDimPolicy.base(SystemSceneMotion.DIM_AOD, SystemSceneMotion.DIM_LOCK)
        assertEquals(SystemSceneMotion.DIM_LOCK, base, 1e-6f)
        assertEquals("锁屏 0.30 即基线", 0.30f, base, 1e-6f)
    }

    /** 额外压暗落点：目标更深进圆内，源更深留圆外。 */
    @Test
    fun extraSideFollowsDeeperState() {
        assertTrue(
            "息屏→锁屏：源更深，差额留区外",
            !RevealDimPolicy.extraInside(SystemSceneMotion.DIM_AOD, SystemSceneMotion.DIM_LOCK),
        )
        assertTrue(
            "锁屏→息屏：目标更深，差额进区内",
            RevealDimPolicy.extraInside(SystemSceneMotion.DIM_LOCK, SystemSceneMotion.DIM_AOD),
        )
        assertTrue(
            "桌面→息屏：目标更深，差额进区内",
            RevealDimPolicy.extraInside(SystemSceneMotion.DIM_HOME, SystemSceneMotion.DIM_AOD),
        )
        assertTrue(
            "息屏→桌面：源更深，差额留区外",
            !RevealDimPolicy.extraInside(SystemSceneMotion.DIM_AOD, SystemSceneMotion.DIM_HOME),
        )
    }

    /** 两态同压暗时不需要额外层。 */
    @Test
    fun equalDimNeedsNoExtraLayer() {
        for (d in listOf(SystemSceneMotion.DIM_AOD, SystemSceneMotion.DIM_LOCK, SystemSceneMotion.DIM_HOME)) {
            assertEquals("base=$d", d, RevealDimPolicy.base(d, d), 1e-6f)
            assertEquals("extra=$d", 0f, RevealDimPolicy.extra(d, d), 1e-6f)
            assertFalse("同值不需要方向", RevealDimPolicy.extraInside(d, d))
        }
    }

    /** 只有两条揭开边适用；推移边仍是整屏一层。 */
    @Test
    fun policyOnlyAppliesToRevealEdges() {
        assertTrue(RevealDimPolicy.applies(TransitionEdge.AOD_TO_LOCK))
        assertTrue(RevealDimPolicy.applies(TransitionEdge.LOCK_TO_AOD))
        for (edge in TransitionEdge.entries) {
            if (SeamProfilePolicy.revealEdge(edge)) continue
            assertFalse("$edge 是推移边", RevealDimPolicy.applies(edge))
        }
        assertFalse("无边不适用", RevealDimPolicy.applies(null))
    }

    /** 策略与静止态同源：压暗值只能从 dimOf 取，不得再拍常量。 */
    @Test
    fun policyDimsComeFromStaticStates() {
        assertEquals(SystemSceneMotion.DIM_AOD, SystemSceneMotion.dimOf(SceneState.AOD), 1e-6f)
        assertEquals(SystemSceneMotion.DIM_LOCK, SystemSceneMotion.dimOf(SceneState.LOCK), 1e-6f)
        assertEquals(SystemSceneMotion.DIM_HOME, SystemSceneMotion.dimOf(SceneState.HOME), 1e-6f)
        assertEquals("三态覆盖", 3, SceneState.entries.size)
    }

    /** 手算：锁屏↔息屏两向的基线与差额。 */
    @Test
    fun handComputedBothDirections() {
        val lock = SystemSceneMotion.DIM_LOCK
        val aod = SystemSceneMotion.DIM_AOD
        val extra = (aod - lock) / (1f - lock)
        assertEquals(0.45714286f, extra, 1e-6f)
        assertEquals(aod, composite(lock, extra), 1e-5f)
    }

    // ---------------------------------------------------------------- 内侧羽化

    /** 内侧环带累计值必须逐层回到目标曲线：中心满值、外沿归零。 */
    @Test
    fun insideRingCumulativeMatchesTargetCurve() {
        val n = FeatherPainter.RING_STEPS
        for (k in 0 until n) {
            var remain = 1f
            for (i in k until n) remain *= 1f - FeatherPainter.ringStepInside(i, n)[1]
            val t = (k + 1f) / n
            assertEquals(
                "k=$k 累计",
                1f - FeatherPainter.targetAlphaAt(t),
                1f - remain,
                1e-5f,
            )
        }
    }

    /** 由外向内单调变亮，最外层自身必须为零（外沿之外不画）。 */
    @Test
    fun insideRingIsMonotonicAndOutermostTransparent() {
        val n = FeatherPainter.RING_STEPS
        assertEquals("最外层不画", 0f, FeatherPainter.ringStepInside(n - 1, n)[1], 1e-6f)
        var prev = Float.MAX_VALUE
        for (k in 0 until n) {
            val a = FeatherPainter.ringStepInside(k, n)[1]
            assertTrue("k=$k alpha=$a 必须在 [0,1]", a in 0f..1f)
            assertTrue("k=$k 由外向内递减", a <= prev)
            prev = a
        }
        assertTrue("最内层最大", FeatherPainter.ringStepInside(0, n)[1] > 0.5f)
        assertEquals("单层退化", 1f, FeatherPainter.ringStepInside(0, 1)[1], 1e-6f)
    }

    /** 半径因子与外侧环带共用同一套 t，避免两层错位。 */
    @Test
    fun insideAndOutsideShareRadiusFactor() {
        val n = FeatherPainter.RING_STEPS
        for (i in 0 until n) {
            assertEquals(
                "i=$i 半径因子",
                FeatherPainter.ringStep(i, n)[0],
                FeatherPainter.ringStepInside(i, n)[0],
                1e-6f,
            )
        }
    }

    // ---------------------------------------------------------------- hook 接线

    /** 揭开边分支必须走策略，边未知才退回旧画法。 */
    @Test
    fun layerRoutesVeilThroughPolicy() {
        val split = body(layer(), "drawRevealDim")
        assertTrue("读当前边", split.contains("val edge = worldEdge"))
        assertTrue("判适用", split.contains("RevealDimPolicy.applies(edge)"))
        assertTrue("源态压暗", split.contains("SystemSceneMotion.dimOf(edge.from)"))
        assertTrue("目标压暗", split.contains("SystemSceneMotion.dimOf(edge.to)"))
        assertTrue("基线", split.contains("RevealDimPolicy.base(src, dst)"))
        assertTrue("差额", split.contains("RevealDimPolicy.extra(src, dst)"))
        assertTrue("落点", split.contains("RevealDimPolicy.extraInside(src, dst)"))
        assertTrue("全区先铺基线", split.contains("drawDimAlpha(canvas, w, h, base)"))
        assertTrue("目标更深画区内", split.contains("drawMaskInside(canvas, w, h, p, extra)"))
        assertTrue("源更深画区外", split.contains("drawMaskOutside(canvas, w, h, p, extra)"))
        assertTrue("边未知退回 dim", split.contains("drawMaskOutside(canvas, w, h, p, dim)"))
    }

    /** 调用点必须交给分层入口，不得再直接画外侧 veil。 */
    /** 绘制路径：onDraw 开内容层，世界层与压暗在 drawContent 里画。 */
    private fun drawPath(text: String): String = body(text, "onDraw") + body(text, "drawContent")

    @Test
    fun onDrawUsesRevealDimEntry() {
        val draw = drawPath(layer())
        assertTrue("veil 分支走分层", draw.contains("drawRevealDim(canvas, w, h, p)"))
        assertFalse("不得直接画外侧", draw.contains("drawMaskVeil(canvas, w, h, p)"))
    }

    /** 区内画法必须与区外互补：中心满值、外沿透明。 */
    @Test
    fun insidePainterIsComplementOfOutside() {
        val inside = body(layer(), "drawMaskInside")
        assertTrue("径向由内向外衰减", inside.contains("intArrayOf(veil, veil, 0x00000000)"))
        assertTrue("环带转内侧反解", inside.contains("drawFeatherRingInside(canvas, w, h, p, veil)"))
        val ring = body(layer(), "drawFeatherRingInside")
        assertTrue("环带走内侧反解", ring.contains("FeatherPainter.ringStepInside(i, steps)"))
        val outside = body(layer(), "drawMaskOutside")
        assertTrue("外侧由内向外增强", outside.contains("intArrayOf(0x00000000, 0x00000000, veil)"))
    }

    /** 分层诊断：两侧目标、基线与差额、落点必须同一条打出来。 */
    @Test
    fun splitDiagnosticCarriesBothSides() {
        val log = body(layer(), "logMaskSplit")
        assertTrue("源", log.contains("src="))
        assertTrue("目标", log.contains("dst="))
        assertTrue("基线", log.contains("base="))
        assertTrue("差额", log.contains("extra="))
        assertTrue("落点", log.contains("side="))
        assertTrue("节流", log.contains("MASK_VEIL_LOG_MS"))
        val split = body(layer(), "drawRevealDim")
        assertTrue("调用诊断", split.contains("logMaskSplit(p, src, dst, base, extra, inside)"))
    }

    /** 阳性对照：修前圆内透明，落位补压暗 ⇒ 30/62 点跳变。 */
    @Test
    fun positiveControlOldInsideJumpedAtSettle() {
        assertEquals("锁屏落位跳 30 点", 0.30f, SystemSceneMotion.DIM_LOCK - 0f, 1e-6f)
        assertEquals("息屏落位跳 62 点", 0.62f, SystemSceneMotion.DIM_AOD - 0f, 1e-6f)
        val lockJump = SystemSceneMotion.DIM_LOCK - 0f
        val aodJump = SystemSceneMotion.DIM_AOD - 0f
        assertTrue("息屏跳变更大", aodJump > lockJump)
    }

    /** 分层不得引入轮询：全部分支只读入参。 */
    @Test
    fun revealDimHasNoPolling() {
        for (name in listOf("drawRevealDim", "drawMaskInside", "drawMaskOutside", "logMaskSplit")) {
            val src = body(layer(), name)
            assertFalse("$name 不得 sleep", src.contains("Thread.sleep"))
            assertFalse("$name 不得自调度", src.contains("postDelayed"))
            assertFalse("$name 不得定时器", src.contains("Timer"))
        }
    }

    /** 羽化几何仍走共用件，两层不得各算一套内外径。 */
    @Test
    fun insideUsesSharedGeometry() {
        val inside = body(layer(), "drawMaskInside")
        assertTrue(inside.contains("MaskGeometry.featherOuterPx("))
        assertTrue(inside.contains("MaskGeometry.featherInnerPx("))
        assertTrue(inside.contains("FeatherPainter.mode("))
        assertEquals(
            "形状换算只经 addShape",
            0,
            Regex("""addCircle\(""").findAll(inside).count(),
        )
        assertTrue("形状换算只经 addShape", inside.contains("addShape(maskPath"))
    }
}
