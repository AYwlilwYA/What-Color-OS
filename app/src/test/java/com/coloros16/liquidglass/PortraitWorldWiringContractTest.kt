package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 人像绘影 hook 接线契约：用户照片整屏 cover、自身压暗、AOD 面左上时钟。
 *
 * 预览把人像当场景世界（无几何遮罩羽化），hook 必须同口径：
 * 世界层画成后返回 true，让几何遮罩与整屏压暗让位。
 */
class PortraitWorldWiringContractTest {

    private fun layer(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt",
    ).readText()

    private fun world(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodWorldLayer.kt",
    ).readText()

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

    @Test
    fun worldDispatchesPortraitBranch() {
        val d = body(layer(), "drawWorld")
        assertTrue("按 spec.portrait 分派", d.contains("if (spec.portrait) {"))
        assertTrue("调世界层画布", d.contains("AodWorldLayer.drawPortrait("))
        assertTrue("分支日志带 portrait", d.contains("portrait=\${spec.portrait}"))
    }

    @Test
    fun portraitDrawsBaseThenEffectThenOwnDim() {
        val p = body(world(), "drawPortrait")
        val base = p.indexOf("drawBackdrop(canvas, width, height, bmp, scale)")
        val cb = p.indexOf("onBackdrop()")
        val dim = p.indexOf("canvas.drawRect(0f, 0f, width, height, dimPaint)")
        assertTrue("底 → 回调 → 压暗", base in 0 until cb && cb < dim)
        assertTrue("画成返回 true 让遮罩让位", p.contains("return true"))
        assertTrue("无底图铺基色", p.contains("PORTRAIT_BASE_COLOR"))
    }

    @Test
    fun portraitValuesComeFromEngineTruth() {
        val p = body(world(), "portraitScale")
        for (token in listOf(
            "PortraitSource.frameAt(",
            "PortraitSource.TRANSITION_MS",
            "PortraitSource.LOCK_SCALE",
            "PortraitSource.REST_SCALE",
        )) {
            assertTrue("取引擎真值 $token", p.contains(token))
        }
        assertFalse("不得写死 425", p.contains("425"))
        assertFalse("不得写死 1.1", p.contains("1.1f"))
    }

    @Test
    fun portraitClockTopLeftOnlyAtSettledAod() {
        val c = body(layer(), "drawSelfClock")
        assertTrue(
            "只在不带边的 AOD 面走左上",
            c.contains("portraitStyle && worldEdge == null && worldState == SceneState.AOD"),
        )
        val center = body(layer(), "portraitClockCenter")
        assertTrue("测量走共用件", center.contains("ClockGlyphPainter.measureTime("))
        assertTrue("中心换算走引擎", center.contains("PortraitSource.clockCenterPx("))
        assertTrue("用真实密度", center.contains("context.resources.displayMetrics.density"))
        assertTrue("测量用专用画笔", center.contains("measurePaint, fontPx"))
        assertFalse("测量不得用绘制画笔", center.contains("measureTime(\n                clockPaint"))
    }

    @Test
    fun baseColorMatchesPreview() {
        assertTrue("hook 基色常量", world().contains("PORTRAIT_BASE_COLOR = 0xFF02040A.toInt()"))
        assertTrue("预览同色", preview().contains("0xFF02040A"))
    }

    @Test
    fun portraitFrameChannelThrottlesInsideEdgeAndKeepsEndpoint() {
        val ch = body(world(), "logPortraitFrame")
        assertTrue("绘制路径调用逐帧通道", body(world(), "drawPortrait").contains("logPortraitFrame("))
        assertTrue("边内 120ms 节流", ch.contains("FAST_THROTTLE_MS"))
        assertTrue("按边分账", ch.contains("\"portrait:\" + edge.name"))
        assertTrue("落位帧免节流", ch.contains("fastDoneEdge = edge"))
        assertTrue("端点只打一次", ch.contains("if (fastDoneEdge == edge) return"))
        assertTrue("无边走慢节流", ch.contains("logThrottled(\"world-portrait-ch\", msg)"))
        assertTrue("字段含缩放与压暗", ch.contains("scale=") && ch.contains("dim="))
    }
}
