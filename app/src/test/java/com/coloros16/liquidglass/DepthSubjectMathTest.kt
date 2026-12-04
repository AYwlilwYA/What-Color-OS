package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.DepthSubjectMath
import com.coloros16.liquidglass.engine.effect.SubjectMask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 景深主体层数学：掩码缩放、羽化、按掩码抠层。 */
class DepthSubjectMathTest {

    @Test
    fun resampleKeepsCoverageAndSize() {
        val mask = SubjectMask(2, 2, byteArrayOf(0, 0, -1, -1))
        val big = mask.resampled(4, 4)
        assertEquals(4, big.width)
        assertEquals(4, big.height)
        assertEquals(0.5f, big.coverage(), 1e-6f)
        assertEquals(0, big.alphaAt(0, 0))
        assertEquals(255, big.alphaAt(3, 3))
    }

    @Test
    fun resampleSameSizeReturnsSameInstance() {
        val mask = SubjectMask(2, 2, ByteArray(4))
        assertSame(mask, mask.resampled(2, 2))
    }

    @Test
    fun coverageCountsSubjectPixels() {
        val mask = SubjectMask(2, 2, byteArrayOf(-1, 200.toByte(), 0, 0))
        assertEquals(0.5f, mask.coverage(), 1e-6f)
        assertEquals(0.25f, mask.coverage(210), 1e-6f)
    }

    @Test
    fun featherZeroRadiusIsIdentity() {
        val mask = SubjectMask(3, 3, ByteArray(9) { if (it % 2 == 0) -1 else 0 })
        assertSame(mask, DepthSubjectMath.feather(mask, 0))
    }

    @Test
    fun featherTurnsHardStepIntoRamp() {
        val w = 17
        val h = 5
        val alpha = ByteArray(w * h) { i ->
            if (i % w >= 8) -1 else 0
        }
        val mask = SubjectMask(w, h, alpha)
        val soft = DepthSubjectMath.feather(mask, 2)
        assertEquals("远端背景不被动", 0, soft.alphaAt(0, 2))
        assertEquals("远端主体不被动", 255, soft.alphaAt(16, 2))
        val boundary = soft.alphaAt(8, 2)
        assertTrue("边界必须落在过渡带 boundary=$boundary", boundary in 1..254)
        var prev = -1
        for (x in 0 until w) {
            val v = soft.alphaAt(x, 2)
            assertTrue("单调非降 x=$x v=$v", v >= prev)
            prev = v
        }
    }

    @Test
    fun extractKeepsRgbAndScalesAlpha() {
        val source = intArrayOf(
            0xFF102030.toInt(), 0xFF405060.toInt(),
            0xFF708090.toInt(), 0xFFA0B0C0.toInt(),
        )
        val mask = SubjectMask(2, 2, byteArrayOf(-1, 0, -1, 0))
        val out = DepthSubjectMath.extract(source, 2, 2, mask)
        assertEquals(255, out[0] ushr 24)
        assertEquals(0x102030, out[0] and 0x00FFFFFF)
        assertEquals("掩码 0 全透明", 0, out[1])
        assertEquals(0x708090, out[2] and 0x00FFFFFF)
        assertEquals(0, out[3])
    }

    @Test
    fun extractResamplesMaskToTargetSize() {
        val mask = SubjectMask(1, 1, byteArrayOf(-1))
        val out = DepthSubjectMath.extract(intArrayOf(1, 2, 3, 4), 2, 2, mask)
        for (px in out) assertEquals(255, px ushr 24)
    }

    @Test
    fun extractStrengthScalesAlpha() {
        val mask = SubjectMask(1, 1, byteArrayOf(-1))
        val out = DepthSubjectMath.extract(intArrayOf(0xFF112233.toInt()), 1, 1, mask, strength = 0.5f)
        assertEquals(128, out[0] ushr 24)
    }
}
