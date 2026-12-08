package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 个性文字问候语的防烧屏漂移契约：hook 与预览必须吃同一份 AodDrift、同一权重。
 *
 * 问候语只出现在常亮息屏面，不随钟漂移就会烧屏；两侧任一漏接都算接线缺口。
 */
class AodGreetingDriftContractTest {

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

    private val hookLayer = "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt"
    private val preview = "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt"

    @Test
    fun hookGreetingConsumesDrift() {
        val draw = body(read(hookLayer), "drawGreeting")
        assertTrue("问候语必须叠防烧屏漂移", draw.contains("AodDrift.offsetY"))
        assertTrue(
            "漂移权重与挂机钟同源",
            draw.contains("AodClockEntry.weightOf(worldEdge, worldT, worldState)"),
        )
        assertTrue("按屏高归一化", draw.contains("drift * h"))
        assertTrue("落画日志带漂移量", draw.contains("dy="))
    }

    @Test
    fun previewGreetingConsumesDrift() {
        val text = read(preview)
        val at = text.indexOf("style.id == AodStyleCatalog.ID_TEXT")
        assertTrue("预览个性文字分支存在", at >= 0)
        val seg = text.substring(at, minOf(text.length, at + 900))
        assertTrue("预览问候语必须叠漂移", seg.contains("AodDrift.offsetY"))
        assertTrue("预览权重与 hook 同源", seg.contains("AodClockEntry.weightOf"))
        assertTrue("拖动/编辑期冻结漂移", seg.contains("driftFrozen()"))
        assertTrue("按屏高归一化", seg.contains("greetingDrift * h"))
    }
}
