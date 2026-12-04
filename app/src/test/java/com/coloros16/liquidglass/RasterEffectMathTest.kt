package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.RasterEffectMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 光栅契约：零强度恒等、周期脊、光带移动、不透明、确定性。 */
class RasterEffectMathTest {

    private fun gradient(w: Int, h: Int): IntArray = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        val r = x * 255 / (w - 1)
        val g = y * 255 / (h - 1)
        (0xFF shl 24) or (r shl 16) or (g shl 8) or ((r + g) / 2)
    }

    @Test
    fun `零强度输出原图`() {
        val src = gradient(30, 20)
        val out = RasterEffectMath.composePixels(src, 30, 20, RasterEffectMath.paramsFor(0f), 0.5f)
        assertTrue(src.contentEquals(out))
    }

    @Test
    fun `输出不透明`() {
        val src = gradient(30, 20)
        val out = RasterEffectMath.composePixels(src, 30, 20, RasterEffectMath.paramsFor(1f), 0.5f)
        assertTrue(out.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun `高度场随周期起伏`() {
        val a = RasterEffectMath.height(0f, 30)
        val b = RasterEffectMath.height(7.5f / 30f, 30)
        assertTrue(a > b)
        assertEquals(a, RasterEffectMath.height(15f / 30f, 30), 1e-3f)
    }

    @Test
    fun `光带随进度移动`() {
        val src = gradient(40, 20)
        val p = RasterEffectMath.paramsFor(1f)
        val left = RasterEffectMath.composePixels(src, 40, 20, p, 0.2f)
        val right = RasterEffectMath.composePixels(src, 40, 20, p, 0.8f)
        assertTrue(!left.contentEquals(right))
    }

    @Test
    fun `强度越大变化越大`() {
        val src = gradient(40, 20)
        fun drift(s: Float): Long {
            val out = RasterEffectMath.composePixels(src, 40, 20, RasterEffectMath.paramsFor(s), 0.5f)
            var sum = 0L
            for (i in out.indices) {
                sum += kotlin.math.abs((out[i] and 0xFF) - (src[i] and 0xFF))
            }
            return sum
        }
        assertTrue(drift(1f) > drift(0.3f))
        assertTrue(drift(0.3f) > 0L)
    }


    @Test
    fun `双图按进度A沿x混合`() {
        val w = 40
        val h = 20
        val red = IntArray(w * h) { 0xFFFF0000.toInt() }
        val blue = IntArray(w * h) { 0xFF0000FF.toInt() }
        val p = RasterEffectMath.paramsFor(0f)
        val mid = (h / 2) * w + w / 2
        val at0 = RasterEffectMath.composePixels(red, w, h, p, 0.5f, 1f, blue, 0f, 0f)
        val at1 = RasterEffectMath.composePixels(red, w, h, p, 0.5f, 1f, blue, 1f, 0f)
        assertEquals(0xFF, (at0[mid] shr 16) and 0xFF)
        assertEquals(0x00, at0[mid] and 0xFF)
        assertEquals(0x00, (at1[mid] shr 16) and 0xFF)
        assertEquals(0xFF, at1[mid] and 0xFF)
    }

    @Test
    fun `方向翻转交换AB分界两侧`() {
        val w = 40
        val h = 20
        val red = IntArray(w * h) { 0xFFFF0000.toInt() }
        val blue = IntArray(w * h) { 0xFF0000FF.toInt() }
        val p = RasterEffectMath.paramsFor(0f)
        val normal = RasterEffectMath.composePixels(red, w, h, p, 0.5f, 1f, blue, 0.5f, 0f)
        val flipped = RasterEffectMath.composePixels(red, w, h, p, 0.5f, 1f, blue, 0.5f, 1f)
        val row = h / 2 * w
        val left = row + 2
        val right = row + w - 3
        // 不翻转：左侧 B（蓝）、右侧 A（红）；翻转后左右互换
        assertEquals(0x00, (normal[left] shr 16) and 0xFF)
        assertEquals(0xFF, (normal[right] shr 16) and 0xFF)
        assertEquals(0xFF, (flipped[left] shr 16) and 0xFF)
        assertEquals(0x00, (flipped[right] shr 16) and 0xFF)
    }

    @Test
    fun `派生第二图只做轻微色调偏移`() {
        val src = gradient(40, 20)
        val variant = RasterEffectMath.toneVariant(src, 40, 20)
        assertEquals(src.size, variant.size)
        var maxDiff = 0
        for (i in src.indices) {
            val dr = kotlin.math.abs(((variant[i] shr 16) and 0xFF) - ((src[i] shr 16) and 0xFF))
            maxDiff = maxOf(maxDiff, dr)
        }
        assertTrue("色调偏移保持轻微", maxDiff <= 24)
        assertTrue("不是恒等变换", !src.contentEquals(variant))
    }

    @Test
    fun `同输入同输出`() {
        val src = gradient(40, 20)
        val p = RasterEffectMath.paramsFor(0.8f)
        val a = RasterEffectMath.composePixels(src, 40, 20, p, 0.4f)
        val b = RasterEffectMath.composePixels(src, 40, 20, p, 0.4f)
        assertTrue(a.contentEquals(b))
    }

    @Test
    fun `纯色图低画质与全画质一致`() {
        val w = 40
        val h = 20
        val flat = IntArray(w * h) { (0xFF shl 24) or (120 shl 16) or (80 shl 8) or 40 }
        val p = RasterEffectMath.paramsFor(1f)
        val full = RasterEffectMath.composePixels(flat, w, h, p, 0.5f)
        val low = RasterEffectMath.composePixels(flat, w, h, p, 0.5f, lowQuality = true)
        assertTrue("纯色下色散无差异", full.contentEquals(low))
        assertTrue(low.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun `低画质跳过色散且全画质保留色散`() {
        val w = 240
        val h = 48
        val src = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            (0xFF shl 24) or (((x * 37 + y * 91) % 256) shl 16) or
                (((x * 13 + y * 57) % 256) shl 8) or ((x * 7 + y * 29) % 256)
        }
        val p = RasterEffectMath.paramsFor(1f).copy(dispersionFactor = 3f)
        val full = RasterEffectMath.composePixels(src, w, h, p, 0.5f)
        val low = RasterEffectMath.composePixels(src, w, h, p, 0.5f, lowQuality = true)
        assertTrue("低画质更快路径应有像素差异", !full.contentEquals(low))
    }

    @Test
    fun `列预计算后单图与双图终点一致`() {
        val w = 60
        val h = 24
        val a = gradient(w, h)
        val b = IntArray(w * h) { (0xFF shl 24) or (10 shl 16) or (200 shl 8) or 30 }
        val p = RasterEffectMath.paramsFor(0.6f)
        val same = RasterEffectMath.composePixels(a, w, h, p, 0.5f, sourceB = a)
        val plain = RasterEffectMath.composePixels(a, w, h, p, 0.5f)
        assertTrue("显式同一图与缺省同图等价", same.contentEquals(plain))
        val mixed = RasterEffectMath.composePixels(a, w, h, p, 0.5f, sourceB = b)
        assertTrue("真双图与单图不同", !mixed.contentEquals(plain))
    }
}
