package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.EffectCatalog
import com.coloros16.liquidglass.ui.aod.MeizuGlassRenderer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MeizuGlassRendererTest {

    @Test
    fun kindMapsMeizuEffectsOnly() {
        assertEquals(MeizuGlassRenderer.RAINBOW, MeizuGlassRenderer.kindOf(EffectCatalog.LOCK_WP_RAINBOW))
        assertEquals(MeizuGlassRenderer.WAVE, MeizuGlassRenderer.kindOf(EffectCatalog.LOCK_WP_WAVE))
        assertEquals(MeizuGlassRenderer.FOG, MeizuGlassRenderer.kindOf(EffectCatalog.LOCK_WP_FOG))
        assertNull(MeizuGlassRenderer.kindOf(EffectCatalog.LOCK_WP_NONE))
        assertNull(MeizuGlassRenderer.kindOf(EffectCatalog.LOCK_WP_WATER))
        assertNull(MeizuGlassRenderer.kindOf(null))
    }

    /** 原版 `glassState(1)` 六槽原序：取景 1 / 线宽 / 线距 / 阈值 0 / 横向 0.03 / 纵向。 */
    @Test
    fun paramsMatchOfficialGlassState() {
        assertArrayEquals(
            floatArrayOf(1f, 0.04f, 0.04f, 0f, 0.03f, 0f),
            MeizuGlassRenderer.params(MeizuGlassRenderer.RAINBOW),
            0.0001f,
        )
        assertArrayEquals(
            floatArrayOf(1f, 0.05f, 0.05f, 0f, 0.03f, 0.007f),
            MeizuGlassRenderer.params(MeizuGlassRenderer.WAVE),
            0.0001f,
        )
        assertArrayEquals(
            floatArrayOf(1f, 0.04f, 0.04f, 0f, 0.03f, 0f),
            MeizuGlassRenderer.params(MeizuGlassRenderer.FOG),
            0.0001f,
        )
    }

    /** 原版 `glassState(0)`：取景 0.87、槽 3 = 1（阈值拉满整屏原样输出）。 */
    @Test
    fun aodParamsMatchOfficialGlassState() {
        assertArrayEquals(
            floatArrayOf(0.87f, 0.076f, 0.076f, 1f, 0f, 0f),
            MeizuGlassRenderer.params(MeizuGlassRenderer.RAINBOW, aod = true),
            0.0001f,
        )
        assertArrayEquals(
            floatArrayOf(0.87f, 0.072f, 0.072f, 1f, 0f, 0f),
            MeizuGlassRenderer.params(MeizuGlassRenderer.WAVE, aod = true),
            0.0001f,
        )
        assertArrayEquals(
            floatArrayOf(0.87f, 0.076f, 0.076f, 1f, 0f, 0f),
            MeizuGlassRenderer.params(MeizuGlassRenderer.FOG, aod = true),
            0.0001f,
        )
    }

    /** 六槽必须逐槽接到对应 uniform：取景槽不能固定写 1，否则 AOD 档缩放到不了 0.87。 */
    @Test
    fun uniformsFollowOfficialSlotOrder() {
        val src = File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/MeizuGlassRenderer.kt").readText()
        assertTrue("取景取槽 0", src.contains("setFloatUniform(\"uTiling\", p[0])"))
        assertTrue("线宽取槽 1", src.contains("setFloatUniform(\"uLineWidth\", p[1])"))
        assertTrue("线距取槽 2", src.contains("setFloatUniform(\"uLineOffset\", p[2])"))
        assertTrue("阈值取槽 3", src.contains("setFloatUniform(\"uMaskThreshold\", p[3])"))
        assertTrue("横向偏移取槽 4", src.contains("setFloatUniform(\"uOffsetX\", p[4] * strength)"))
        assertTrue("纵向偏移取槽 5", src.contains("setFloatUniform(\"uOffsetY\", p[5] * strength)"))
        assertFalse("取景槽不得再写死 1", src.contains("setFloatUniform(\"uTiling\", 1f)"))
    }

    /** 位移采样步长取生成纹理自身一像素；照抄原版素材尺寸会只走三分之一像素，位移过弱。 */
    @Test
    fun fogDudvIsOneTexelOfGeneratedTexture() {
        val src = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/MeizuGlassRenderer.kt",
        ).readText()
        assertTrue("步长按生成纹理尺寸算", src.contains("1f / gray.width"))
        assertFalse("不得沿用原版素材像素尺寸", src.contains("2250"))
    }
}
