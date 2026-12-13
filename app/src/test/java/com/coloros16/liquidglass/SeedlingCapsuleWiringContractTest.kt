package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 胶囊内容几何接线契约：宽度与内容必须共用同一组摆放参数，禁止一处参数一处字面量。 */
class SeedlingCapsuleWiringContractTest {

    private fun read(vararg parts: String): String =
        File(listOf("src", "main", "kotlin", "com", "coloros16", "liquidglass", *parts).joinToString(File.separator))
            .readText()

    @Test
    fun capsuleContentUsesLayoutParamsNotLiterals() {
        val window = read("hook", "SeedlingIslandWindow.kt")
        val call = window
            .substringAfter("SeedlingCutoutGeometry.capsuleContent(")
            .take(300)
        assertTrue("贴孔间隙要取参数", call.contains("params.holeGapPx(d)"))
        assertTrue("端部内边距要取参数", call.contains("params.padEndPx(d)"))
        assertFalse("不许再用 8dp/14dp 字面量", call.contains("8f * d, 14f * d"))
    }

    @Test
    fun capsuleRenderMetricsUseLayoutParams() {
        val window = read("hook", "SeedlingIslandWindow.kt")
        assertTrue("胶囊字号要取参数", window.contains("capsuleTextSizePx(d)"))
        assertTrue("胶囊图标要取参数", window.contains("capsuleIconPx(d)"))
        assertTrue("胶囊尾元素宽要取参数", window.contains("capsuleTrailingPx(d)"))
        assertTrue("胶囊封面尺寸要取参数", window.contains("capsuleCoverMinPx(d)"))
        assertFalse("绘制侧不许再硬编码 12sp 字号", window.contains("capsuleTextPaint.textSize = 12f * d"))
        assertFalse("绘制侧不许再硬编码 16dp 图标", window.contains("16f * d, Color.WHITE"))
    }

    @Test
    fun capsuleWidthAndContentShareSameGapAndPad() {
        val widthSrc = read("engine", "SeedlingCapsuleWidth.kt")
        val content = read("hook", "SeedlingIslandWindow.kt")
            .substringAfter("SeedlingCutoutGeometry.capsuleContent(")
            .take(300)
        assertTrue("宽度侧取贴孔参数", widthSrc.contains("gapPx = params.holeGapPx(d)"))
        assertTrue("宽度侧取端部参数", widthSrc.contains("val pad = params.padEndPx(d)"))
        assertTrue("内容侧取贴孔参数", content.contains("params.holeGapPx(d)"))
        assertTrue("内容侧取端部参数", content.contains("params.padEndPx(d)"))
    }
}
