package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.EffectTextureMath
import com.coloros16.liquidglass.engine.effect.EffectTextureSpec
import com.coloros16.liquidglass.engine.effect.TextureWrap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 原版玻璃合成公式：法线折射壁纸 + 高光 + 玻璃色 alpha 混合。
 */
class EffectGlassComposeTest {

    private fun spec(
        glassColor: String = "#00000000",
        thickness: Float = 3.6f,
        refractivity: Float = 1.18f,
        specular: Float = 8.2f,
        lightAngleDeg: Float = -22.293f,
        lightStrength: Float = 0.1f,
        lightColor: String = "#FFDEDEDE",
    ) = EffectTextureSpec(
        effectId = "test",
        texturePath = "test.webp",
        layoutScale = 1f,
        region = intArrayOf(0, 0, 0, 0),
        wrapX = TextureWrap.STRETCH,
        wrapY = TextureWrap.STRETCH,
        glassColor = glassColor,
        thickness = thickness,
        refractivity = refractivity,
        specular = specular,
        blurThickness = thickness,
        blurRefractivity = refractivity,
        blurSpecular = specular,
        lightAngleDeg = lightAngleDeg,
        lightStrength = lightStrength,
        lightColor = lightColor,
        blurStep = -1,
        blurRadius = -1,
        blurredStep = -1,
        blurredRadius = -1,
    )

    /** 平法线（R=G=128）不产生折射偏移，透明玻璃下应原样返回壁纸。 */
    @Test
    fun flatNormalKeepsWallpaper() {
        val wallpaper = IntArray(4) { 0xFF336699.toInt() }
        val grid = IntArray(4) { (0xFF shl 24) or (128 shl 16) or (128 shl 8) or 255 }
        EffectTextureMath.composeGrid(wallpaper, 2, 2, grid, spec(lightStrength = 0f), 2, 2, false)
        for (px in grid) assertEquals(0xFF336699.toInt(), px)
    }

    /** 玻璃色按 alpha 混入：不透明壁纸时 result = 壁纸×(1−ga) + 玻璃色×ga。 */
    @Test
    fun glassAlphaBlendsOverRefractedWallpaper() {
        val wallpaper = IntArray(4) { 0xFF000000.toInt() }
        val grid = IntArray(4) { (0xFF shl 24) or (128 shl 16) or (128 shl 8) or 255 }
        EffectTextureMath.composeGrid(wallpaper, 2, 2, grid, spec(glassColor = "#80FFFFFF", lightStrength = 0f), 2, 2, false)
        val px = grid[0]
        val r = px shr 16 and 0xFF
        assertTrue("白玻璃半透应抬到约 128，实测 $r", r in 120..136)
        assertEquals(255, px ushr 24)
    }

    /** 全反射（法线垂直于视向）按原版置黑：透明玻璃下输出黑，而不是采到壁纸。 */
    @Test
    fun totalInternalReflectionYieldsBlack() {
        val wallpaper = IntArray(4) { 0xFFFF0000.toInt() }
        val grid = IntArray(4) { (0xFF shl 24) or (128 shl 16) or (255 shl 8) or 128 }
        EffectTextureMath.composeGrid(wallpaper, 2, 2, grid, spec(lightStrength = 0f), 2, 2, false)
        for (px in grid) assertEquals(0xFF000000.toInt(), px)
    }

    /** 有法线倾斜时折射会采到不同像素：整屏渐变壁纸下输出应偏离原像素。 */
    @Test
    fun tiltedNormalRefractsNeighborPixels() {
        val w = 8
        val h = 8
        val wallpaper = IntArray(w * h) { i -> (0xFF shl 24) or ((i * 4) shl 16) }
        val grid = IntArray(w * h) { (0xFF shl 24) or (128 shl 16) or (64 shl 8) or 221 }
        EffectTextureMath.composeGrid(wallpaper, w, h, grid, spec(thickness = 40f, lightStrength = 0f), w, h, false)
        assertNotEquals(
            "折射后该像素应偏离原值",
            wallpaper[16] shr 16 and 0xFF,
            grid[16] shr 16 and 0xFF,
        )
    }
}
