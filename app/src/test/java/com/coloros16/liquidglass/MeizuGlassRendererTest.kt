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

    @Test
    fun paramsMatchOfficialGlassState() {
        assertArrayEquals(
            floatArrayOf(0.04f, 0.04f, 0f, 0.03f, 0f),
            MeizuGlassRenderer.params(MeizuGlassRenderer.RAINBOW),
            0.0001f,
        )
        assertArrayEquals(
            floatArrayOf(0.05f, 0.05f, 0f, 0.03f, 0.007f),
            MeizuGlassRenderer.params(MeizuGlassRenderer.WAVE),
            0.0001f,
        )
        assertArrayEquals(
            floatArrayOf(0.04f, 0.04f, 0f, 0.03f, 0f),
            MeizuGlassRenderer.params(MeizuGlassRenderer.FOG),
            0.0001f,
        )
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
