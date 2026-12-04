package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.SubjectMask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 掩码缩放契约：双线性（与原版 FILTER_BITMAP_FLAG 上采样同口径），端点不丢、中间出过渡值。 */
class SubjectMaskTest {

    @Test
    fun upscaleProducesIntermediateValues() {
        val mask = SubjectMask(2, 1, byteArrayOf(0, 255.toByte()))
        val big = mask.resampled(4, 1)
        assertEquals(0, big.alphaAt(0, 0))
        assertEquals(255, big.alphaAt(3, 0))
        assertTrue(big.alphaAt(1, 0) in 1..254)
        assertTrue(big.alphaAt(2, 0) in 1..254)
        assertTrue(big.alphaAt(1, 0) < big.alphaAt(2, 0))
    }

    @Test
    fun downscaleKeepsPartialCoverage() {
        val mask = SubjectMask(4, 4, ByteArray(16) { if (it % 4 < 3) 0 else 255.toByte() })
        val small = mask.resampled(2, 2)
        assertEquals(0.5f, small.coverage(), 1e-6f)
    }

    @Test
    fun sameSizeReturnsSameInstance() {
        val mask = SubjectMask(3, 2, ByteArray(6))
        assertTrue(mask.resampled(3, 2) === mask)
    }
}
