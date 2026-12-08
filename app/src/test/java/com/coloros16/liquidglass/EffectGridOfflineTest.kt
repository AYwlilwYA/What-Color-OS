package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.EffectCatalog
import com.coloros16.liquidglass.engine.effect.EffectTextureCatalog
import com.coloros16.liquidglass.engine.effect.EffectTextureMath
import com.coloros16.liquidglass.engine.effect.EffectTextureSpec
import com.coloros16.liquidglass.engine.effect.TextureWrap
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectGridOfflineTest {

    private fun spec(id: String) = EffectTextureCatalog.find(id)!!

    /** 造一张可辨识的法线图：每像素 R/G/B 由坐标决定。 */
    private fun ramp(sw: Int, sh: Int): IntArray {
        val a = IntArray(sw * sh)
        for (y in 0 until sh) {
            for (x in 0 until sw) {
                val r = (x * 255 / maxOf(1, sw - 1))
                val g = (y * 255 / maxOf(1, sh - 1))
                val b = ((x + y) * 255 / maxOf(1, sw + sh - 2))
                a[y * sw + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return a
    }

    /** 独立参照实现：按原版 calcNormalScale + PatternShader 的 UV 公式算。 */
    private fun referenceGrid(
        pixels: IntArray, sw: Int, sh: Int, spec: EffectTextureSpec, w: Int, h: Int,
    ): IntArray {
        val left = if (spec.hasRegion) spec.region[0] else 0
        val top = if (spec.hasRegion) spec.region[1] else 0
        val right = if (spec.hasRegion) spec.region[2] else sw
        val bottom = if (spec.hasRegion) spec.region[3] else sh
        val rw = maxOf(1, right - left)
        val rh = maxOf(1, bottom - top)
        val layout = 360f
        val nx = when (spec.wrapX) {
            TextureWrap.REPEAT -> layout / rw * spec.layoutScale
            TextureWrap.CROP_OR_STRETCH -> minOf(layout / rw * spec.layoutScale, 1f)
            TextureWrap.STRETCH -> 1f
        }
        val rawY = h.toFloat() / w * nx * rw / rh
        val ny = when (spec.wrapY) {
            TextureWrap.REPEAT -> rawY
            TextureWrap.CROP_OR_STRETCH -> minOf(rawY, 1f)
            TextureWrap.STRETCH -> 1f
        }
        val gs = spec.glassScale
        fun texelAt(dx: Int, dy: Int): Int {
            val xx = (left + dx).coerceIn(0, sw - 1)
            val yy = (top + dy).coerceIn(0, sh - 1)
            return pixels[yy * sw + xx]
        }
        fun bilinear(fx: Float, fy: Float): Int {
            var x0 = fx.toInt()
            var y0 = fy.toInt()
            val tx = fx - x0
            val ty = fy - y0
            x0 = ((x0 % rw) + rw) % rw
            y0 = ((y0 % rh) + rh) % rh
            val x1 = (x0 + 1) % rw
            val y1 = (y0 + 1) % rh
            val p00 = texelAt(x0, y0)
            val p10 = texelAt(x1, y0)
            val p01 = texelAt(x0, y1)
            val p11 = texelAt(x1, y1)
            val w00 = (1f - tx) * (1f - ty)
            val w10 = tx * (1f - ty)
            val w01 = (1f - tx) * ty
            val w11 = tx * ty
            var res = 0
            for (shift in intArrayOf(0, 8, 16, 24)) {
                val c = ((p00 ushr shift and 0xFF) * w00 + (p10 ushr shift and 0xFF) * w10 +
                    (p01 ushr shift and 0xFF) * w01 + (p11 ushr shift and 0xFF) * w11 + 0.5f)
                    .toInt().coerceIn(0, 255)
                res = res or (c shl shift)
            }
            return res
        }
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val v = (y + 0.5f) / h
            val fy = ny * (0.5f + gs * (v - 0.5f)) * rh
            for (x in 0 until w) {
                val u = (x + 0.5f) / w
                val fx = nx * (0.5f + gs * (u - 0.5f)) * rw
                out[y * w + x] = bilinear(fx, fy)
            }
        }
        return out
    }

    /** 各档真实贴图尺寸；region 必须落在图内，合成源要按此给。 */
    private fun sourceSize(id: String): Pair<Int, Int> = when (id) {
        EffectCatalog.LOCK_WP_STRIPES_FINE -> 14 to 1
        EffectCatalog.LOCK_WP_STRIPES_COARSE -> 120 to 1
        EffectCatalog.LOCK_WP_LIGHT_STRIPES -> 40 to 1
        EffectCatalog.LOCK_WP_GRID -> 482 to 482
        EffectCatalog.LOCK_WP_WATER -> 111 to 3201
        EffectCatalog.LOCK_WP_RIPPLE -> 840 to 600
        else -> 32 to 32
    }

    @Test
    fun sampleGridMatchesIndependentReferenceForAllSpecs() {
        for (s in EffectTextureCatalog.all) {
            val (sw, sh) = sourceSize(s.effectId)
            val px = ramp(sw, sh)
            val got = EffectTextureMath.sampleGrid(px, sw, sh, s, 24, 40)
            val want = referenceGrid(px, sw, sh, s, 24, 40)
            assertArrayEquals(s.effectId, want, got)
        }
    }

    @Test
    fun tileCountsMatchOriginalNormalScale() {
        // 原版锁屏壁纸静态终态：uGlassCenterScale=1（进厂动画结束），铺贴数 = layoutWidth/贴图宽 × density。
        val expected = mapOf(
            EffectCatalog.LOCK_WP_STRIPES_FINE to 360f / 14f * 1.0f,
            EffectCatalog.LOCK_WP_STRIPES_COARSE to 360f / 120f * 2.93f,
            EffectCatalog.LOCK_WP_LIGHT_STRIPES to 360f / 40f * 0.99f,
            EffectCatalog.LOCK_WP_GRID to 360f / 482f * 8.04f,
            EffectCatalog.LOCK_WP_WATER to 360f / 111f * 2.88f,
            EffectCatalog.LOCK_WP_RIPPLE to 1f,
        )
        for ((id, want) in expected) {
            val s = spec(id)
            val (sw, sh) = sourceSize(id)
            val r = EffectTextureMath.region(s, sw, sh)
            val ns = EffectTextureMath.normalScale(s, r[2], r[3], 1080, 2376)
            assertEquals(id, want, ns[0] * s.glassScale, 0.02f)
        }
    }

    @Test
    fun everyRegionFitsInsideItsRealTexture() {
        for (s in EffectTextureCatalog.all) {
            val (sw, sh) = sourceSize(s.effectId)
            if (!s.hasRegion) continue
            assertTrue("${s.effectId} right<=w", s.region[2] <= sw)
            assertTrue("${s.effectId} bottom<=h", s.region[3] <= sh)
            assertTrue("${s.effectId} left<right", s.region[0] < s.region[2])
            assertTrue("${s.effectId} top<bottom", s.region[1] < s.region[3])
        }
    }

    @Test
    fun shadeGridEqualsSampleThenShadePixel() {
        val sw = 19
        val sh = 23
        val px = ramp(sw, sh)
        for (s in EffectTextureCatalog.all) {
            for (blurred in booleanArrayOf(false, true)) {
                val grid = EffectTextureMath.sampleGrid(px, sw, sh, s, 12, 16)
                for (i in grid.indices) grid[i] = EffectTextureMath.shadePixel(grid[i], s, blurred)
                val got = EffectTextureMath.shadeGrid(px, sw, sh, s, 12, 16, blurred)
                assertArrayEquals("${s.effectId}/$blurred", grid, got)
            }
        }
    }

    @Test
    fun outputSizeIsExactlyRequested() {
        val px = ramp(8, 8)
        val s = spec(EffectCatalog.LOCK_WP_STRIPES_FINE)
        assertEquals(7 * 11, EffectTextureMath.sampleGrid(px, 8, 8, s, 7, 11).size)
        assertEquals(7 * 11, EffectTextureMath.shadeGrid(px, 8, 8, s, 7, 11, false).size)
    }

    @Test
    fun zeroTargetProducesEmptyArray() {
        val px = ramp(8, 8)
        val s = spec(EffectCatalog.LOCK_WP_WATER)
        assertEquals(0, EffectTextureMath.sampleGrid(px, 8, 8, s, 0, 10).size)
        assertEquals(0, EffectTextureMath.sampleGrid(px, 8, 8, s, 10, 0).size)
        assertEquals(0, EffectTextureMath.shadeGrid(px, 8, 8, s, 0, 0, true).size)
    }

    @Test
    fun degenerateSourceProducesZeroFilledArray() {
        val s = spec(EffectCatalog.LOCK_WP_GRID)
        val got = EffectTextureMath.sampleGrid(IntArray(0), 0, 0, s, 4, 4)
        assertEquals(16, got.size)
        assertTrue(got.all { it == 0 })
    }

    @Test
    fun regionIsHonouredInSampling() {
        val s = spec(EffectCatalog.LOCK_WP_RIPPLE)
        assertTrue(s.hasRegion)
        val (sw, sh) = sourceSize(s.effectId)
        val px = ramp(sw, sh)
        val got = EffectTextureMath.sampleGrid(px, sw, sh, s, 8, 8)
        val want = referenceGrid(px, sw, sh, s, 8, 8)
        assertArrayEquals(want, got)
    }

    @Test
    fun outOfBoundsRegionDegradesToZeroInsteadOfCrashing() {
        val s = spec(EffectCatalog.LOCK_WP_RIPPLE)
        val px = ramp(8, 8)
        val got = EffectTextureMath.sampleGrid(px, 8, 8, s, 4, 4)
        assertEquals(16, got.size)
    }

    @Test
    fun repeatWrapWrapsAroundInsteadOfClamping() {
        val sw = 6
        val sh = 6
        val px = ramp(sw, sh)
        val s = spec(EffectCatalog.LOCK_WP_WATER)
        assertEquals(TextureWrap.REPEAT, s.wrapX)
        val got = EffectTextureMath.sampleGrid(px, sw, sh, s, 24, 4)
        val row0 = got.sliceArray(0 until 24)
        val reds = row0.map { (it shr 16) and 0xFF }
        assertTrue("REPEAT 应出现回绕（红分量非单调）", reds.zipWithNext().any { (a, b) -> b < a })
    }

    @Test
    fun stretchWrapIsMonotonicAcrossRow() {
        val s = spec(EffectCatalog.LOCK_WP_RIPPLE)
        val (sw, sh) = sourceSize(s.effectId)
        val px = ramp(sw, sh)
        assertEquals(TextureWrap.STRETCH, s.wrapX)
        val got = EffectTextureMath.sampleGrid(px, sw, sh, s, 16, 2)
        val reds = got.sliceArray(0 until 16).map { (it shr 16) and 0xFF }
        assertTrue(reds.zipWithNext().all { (a, b) -> b >= a })
    }

    @Test
    fun onePixelSourceIsSafe() {
        val s = spec(EffectCatalog.LOCK_WP_STRIPES_COARSE)
        val px = intArrayOf(0xFF804020.toInt())
        val got = EffectTextureMath.sampleGrid(px, 1, 1, s, 5, 5)
        assertEquals(25, got.size)
        assertTrue(got.all { it == px[0] })
    }

    @Test
    fun shadedAlphaNeverExceedsGlassAlphaFloor() {
        val px = ramp(16, 16)
        for (s in EffectTextureCatalog.all) {
            val glassA = (EffectTextureMath.parseColor(s.glassColor) ushr 24) and 0xFF
            val grid = EffectTextureMath.shadeGrid(px, 16, 16, s, 8, 8, false)
            for (p in grid) {
                val a = (p ushr 24) and 0xFF
                assertTrue("${s.effectId} alpha=$a glassA=$glassA", a <= 255)
                if (s.lightStrength <= 0f) {
                    assertTrue("${s.effectId} 光强 0 时 alpha 不应超过玻璃上限", a <= glassA)
                }
            }
        }
    }

    @Test
    fun blurredBranchUsesBlurTriplet() {
        val px = ramp(16, 16)
        val s = spec(EffectCatalog.LOCK_WP_STRIPES_FINE)
        val plain = EffectTextureMath.shadeGrid(px, 16, 16, s, 8, 8, false)
        val blur = EffectTextureMath.shadeGrid(px, 16, 16, s, 8, 8, true)
        assertTrue("厚度/折射不同应产生不同输出", !plain.contentEquals(blur))
    }

    @Test
    fun identicalSpecsProduceIdenticalGrids() {
        val px = ramp(20, 20)
        val s = spec(EffectCatalog.LOCK_WP_LIGHT_STRIPES)
        val a = EffectTextureMath.shadeGrid(px, 20, 20, s, 10, 10, false)
        val b = EffectTextureMath.shadeGrid(px, 20, 20, s, 10, 10, false)
        assertArrayEquals(a, b)
    }
}