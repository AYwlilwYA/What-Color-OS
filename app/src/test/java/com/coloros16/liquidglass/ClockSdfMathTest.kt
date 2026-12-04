package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ClockSdfMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/** 字形距离场数学：距离符号/数值、法线方向、编码往返。 */
class ClockSdfMathTest {

    private fun mask(width: Int, height: Int, inside: (Int, Int) -> Boolean): BooleanArray =
        BooleanArray(width * height) { i -> inside(i % width, i / width) }

    @Test
    fun centerDotGivesNegativeInsideAndPositiveOutside() {
        val w = 5
        val h = 5
        val sdf = ClockSdfMath.signedDistance(mask(w, h) { x, y -> x == 2 && y == 2 }, w, h)
        assertEquals("内部中心到最近外部像素 = 1px，取负", -1f, sdf[2 * w + 2], 1e-3f)
        assertEquals("正上方外部紧邻 = 1px", 1f, sdf[1 * w + 2], 1e-3f)
        assertEquals("斜角外部 = sqrt(2)", sqrt(2f), sdf[1 * w + 1], 1e-3f)
        assertEquals("远角外部 = sqrt(8)", sqrt(8f), sdf[4 * w + 4], 1e-3f)
    }

    @Test
    fun normalsPointAwayFromGlyph() {
        val w = 5
        val h = 5
        val sdf = ClockSdfMath.signedDistance(mask(w, h) { x, y -> x == 2 && y == 2 }, w, h)
        val n = ClockSdfMath.normals(sdf, w, h)
        val leftX = n[(2 * w + 0) * 2]
        val leftY = n[(2 * w + 0) * 2 + 1]
        assertTrue("左外侧法线朝左", leftX < -0.9f)
        assertTrue("左外侧法线纵向近零", kotlin.math.abs(leftY) < 0.1f)
        val topY = n[(0 * w + 2) * 2 + 1]
        assertTrue("上外侧法线朝上（屏幕 y 负）", topY < -0.9f)
    }

    @Test
    fun verticalBarNormalsAreHorizontal() {
        val w = 7
        val h = 7
        val sdf = ClockSdfMath.signedDistance(mask(w, h) { x, _ -> x == 3 }, w, h)
        val n = ClockSdfMath.normals(sdf, w, h)
        assertEquals("竖条左侧朝左", -1f, n[(3 * w + 0) * 2], 0.05f)
        assertEquals("竖条右侧朝右", 1f, n[(3 * w + 6) * 2], 0.05f)
    }

    @Test
    fun encodeRoundTripsDistanceAndAlpha() {
        val w = 5
        val h = 5
        val sdf = ClockSdfMath.signedDistance(mask(w, h) { x, y -> x == 2 && y == 2 }, w, h)
        val pad = 2f
        val px = ClockSdfMath.encodeArgb(sdf, w, h, pad)
        assertEquals("alpha 恒 255", 255, px[0] ushr 24)
        val center = px[2 * w + 2]
        val centerR = (center shr 16) and 0xFF
        assertEquals("内部 -1px 在 pad=2 时编码为 63", 63, centerR)
        val corner = px[4 * w + 4]
        val cornerR = (corner shr 16) and 0xFF
        assertEquals("外部超出 pad 压到 255", 255, cornerR)
        val decoded = (centerR / 255f - 0.5f) * 2f * pad
        assertTrue("解码回内部负距离", decoded <= 0f)
    }

    @Test
    fun emptyMaskHasNoNaN() {
        val w = 4
        val h = 4
        val sdf = ClockSdfMath.signedDistance(mask(w, h) { _, _ -> false }, w, h)
        for (v in sdf) assertFalse("空掩码不能出 NaN", v.isNaN())
        val px = ClockSdfMath.encodeArgb(sdf, w, h, 4f)
        for (p in px) assertEquals(255, p ushr 24)
    }

    @Test
    fun fullMaskHasNoNaN() {
        val w = 4
        val h = 4
        val sdf = ClockSdfMath.signedDistance(mask(w, h) { _, _ -> true }, w, h)
        for (v in sdf) assertFalse("全掩码不能出 NaN", v.isNaN())
        assertTrue("全掩码内部为负", sdf[0] <= 0f)
    }
}
