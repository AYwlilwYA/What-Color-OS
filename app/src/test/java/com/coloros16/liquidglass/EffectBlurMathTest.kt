package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.EffectBlurMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 原版玻璃背景高斯：σ=radius/3、权重归一、横竖两趟卷积。 */
class EffectBlurMathTest {

    @Test
    fun sigmaFollowsRadiusOverThree() {
        assertEquals(120f, EffectBlurMath.sigmaPx(6, 60, 1f), 1e-3f)
        assertEquals(36f, EffectBlurMath.sigmaPx(6, 60, 0.3f), 1e-3f)
        assertEquals(2f, EffectBlurMath.sigmaPx(1, 6, 1f), 1e-3f)
        assertEquals(0f, EffectBlurMath.sigmaPx(0, 60, 1f), 0f)
        assertEquals(0f, EffectBlurMath.sigmaPx(6, 0, 1f), 0f)
    }

    @Test
    fun weightsAreNormalizedAndDecreasing() {
        val w = EffectBlurMath.weights(2f)
        var sum = w[0]
        for (i in 1 until w.size) sum += 2f * w[i]
        assertEquals("w0+2Σwi 归一", 1f, sum, 1e-5f)
        for (i in 2 until w.size) assertTrue("权重单调递减 i=$i", w[i] <= w[i - 1])
        assertEquals("6σ 截尾", 7, w.size)
    }

    @Test
    fun uniformImageStaysUniform() {
        val w = 9
        val h = 9
        val pixels = IntArray(w * h) { 0xFF4488CC.toInt() }
        val out = EffectBlurMath.blurGrid(pixels, w, h, 3f)
        for (px in out) {
            assertEquals(0xFF, px ushr 24)
            assertTrue("R 偏差 ≤1", kotlin.math.abs((px shr 16 and 0xFF) - 0x44) <= 1)
            assertTrue("G 偏差 ≤1", kotlin.math.abs((px shr 8 and 0xFF) - 0x88) <= 1)
            assertTrue("B 偏差 ≤1", kotlin.math.abs((px and 0xFF) - 0xCC) <= 1)
        }
    }

    @Test
    fun impulseSpreadsButKeepsSum() {
        val w = 11
        val h = 11
        val pixels = IntArray(w * h) { 0xFF000000.toInt() }
        pixels[5 * w + 5] = 0xFFFFFFFF.toInt()
        val out = EffectBlurMath.blurGrid(pixels, w, h, 1.5f)
        val center = out[5 * w + 5] ushr 16 and 0xFF
        val neighbor = out[5 * w + 6] ushr 16 and 0xFF
        val corner = out[6 * w + 6] ushr 16 and 0xFF
        assertTrue("中心应被摊薄 center=$center", center in 1..254)
        assertTrue("邻居应被点亮 neighbor=$neighbor", neighbor > 0)
        assertTrue("对角也应被点亮 corner=$corner", corner > 0)
        var total = 0
        for (px in out) total += px ushr 16 and 0xFF
        assertEquals("能量守恒（可视化近似）", 255.0, total.toDouble(), 12.0)
    }

    @Test
    fun zeroSigmaIsIdentity() {
        val pixels = IntArray(4) { (0xFF shl 24) or (it * 40) }
        val out = EffectBlurMath.blurGrid(pixels, 2, 2, 0f)
        assertTrue(pixels.contentEquals(out))
        assertTrue(EffectBlurMath.weights(0f).contentEquals(floatArrayOf(1f)))
    }
}
