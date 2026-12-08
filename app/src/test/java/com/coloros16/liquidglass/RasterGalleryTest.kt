package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.RasterGallery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 光栅图集契约：封面在首帧、进度跨 ±(n-1)、A/B 取相邻帧、余数保留符号。 */
class RasterGalleryTest {

    @Test
    fun `图集按封面在前剔除空槽`() {
        assertEquals(listOf("c", "a", "b"), RasterGallery.images("c", "a", "b"))
        assertEquals(listOf("a", "b"), RasterGallery.images(null, "a", "b"))
        assertEquals(listOf("c", "b"), RasterGallery.images("c", "", "b"))
        assertTrue(RasterGallery.images(null, null, null).isEmpty())
    }

    @Test
    fun `静止进度显示封面`() {
        val f = RasterGallery.frame(0f, 3)
        assertEquals(0, f.a)
        assertEquals(1, f.b)
        assertEquals(0f, f.progressA, 1e-6f)
        assertEquals(1f, f.progressM, 1e-6f)
        assertEquals(0f, f.direction, 1e-6f)
    }

    @Test
    fun `正向跨到第二帧`() {
        val f = RasterGallery.frame(1.3f, 3)
        assertEquals(1, f.a)
        assertEquals(2, f.b)
        assertEquals(0.3f, f.progressA, 1e-5f)
        assertEquals(0.3f, f.progressM, 1e-5f)
        assertEquals(0f, f.direction, 1e-6f)
    }

    @Test
    fun `负向同序镜像`() {
        val f = RasterGallery.frame(-0.3f, 3)
        assertEquals(0, f.a)
        assertEquals(1, f.b)
        assertEquals(0.3f, f.progressA, 1e-5f)
        assertEquals(0.7f, f.progressM, 1e-5f)
        assertEquals(1f, f.direction, 1e-6f)
    }

    @Test
    fun `进度夹到图集两端`() {
        val top = RasterGallery.frame(99f, 3)
        assertEquals(1, top.a)
        assertEquals(2, top.b)
        assertTrue(top.progressA > 0.99f)
        assertEquals(0f, top.direction, 1e-6f)

        val bottom = RasterGallery.frame(-99f, 3)
        assertEquals(1, bottom.a)
        assertEquals(2, bottom.b)
        assertTrue(bottom.progressA > 0.99f)
        assertEquals(1f, bottom.direction, 1e-6f)
    }

    @Test
    fun `两张图与旧口径等价`() {
        for (p in listOf(-0.75f, -0.25f, 0f, 0.25f, 0.75f, 1f)) {
            val f = RasterGallery.frame(p, 2)
            val clamped = p.coerceIn(-0.9999f, 0.9999f)
            assertEquals(kotlin.math.abs(clamped), f.progressA, 1e-5f)
            assertEquals(if (clamped <= 0f) clamped + 1f else clamped, f.progressM, 1e-5f)
            assertEquals(if (clamped < 0f) 1f else 0f, f.direction, 1e-6f)
        }
    }
}
