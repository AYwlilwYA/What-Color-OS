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
    fun capsuleWidthAndContentShareSameGapAndPad() {
        val window = read("hook", "SeedlingIslandWindow.kt")
        val width = window
            .substringAfter("SeedlingCutoutGeometry.capsuleWidth(")
            .take(400)
        val content = window
            .substringAfter("SeedlingCutoutGeometry.capsuleContent(")
            .take(300)
        assertTrue(width.contains("params.holeGapPx(density)"))
        assertTrue(width.contains("params.padEndPx(density)"))
        assertTrue(content.contains("params.holeGapPx(d)"))
        assertTrue(content.contains("params.padEndPx(d)"))
    }
}
