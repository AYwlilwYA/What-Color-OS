package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 照片渲染纹理缓存契约：模糊值只进 uniform，爬升期不得逐帧重建两档模糊纹理。
 */
class PhotoSceneRendererTextureCacheContractTest {

    private fun renderer(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/PhotoSceneRenderer.kt",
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
    fun blurRampKeepsTexturesAcrossSameClass() {
        val src = body(renderer(), "setSource")
        assertTrue("按是否启用模糊分档复用", src.contains("(blurPx >= 1f) == (sourceBlur >= 1f)"))
        assertFalse("不得按具体模糊值重建", src.contains("abs(blurPx - sourceBlur)"))
    }

    @Test
    fun blurTextureRadiiAreConstant() {
        val src = body(renderer(), "setSource")
        assertTrue("软档半径常量", src.contains("AodBitmap.blur(built, 1, 12, passes = 3)"))
        assertTrue("重档半径常量", src.contains("AodBitmap.blur(built, 8, 12, passes = 3)"))
        assertFalse("纹理构建不得吃 blurPx", src.contains("blur(built, blurPx"))
    }

    @Test
    fun blurValueOnlyFeedsUniforms() {
        val src = renderer()
        val draw = body(src, "draw")
        assertTrue("软混合 uniform", draw.contains("setFloatUniform(\"uBlurMix\""))
        assertTrue("重混合 uniform", draw.contains("setFloatUniform(\"uBlurHeavy\""))
        assertTrue(
            "shader 消费两档 uniform",
            src.contains("uniform float uBlurMix;") && src.contains("uniform float uBlurHeavy;"),
        )
    }
}
