package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.LiquidEffectMath
import com.coloros16.liquidglass.engine.effect.SpringLattice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 液态特效数学契约：零强度恒等、边缘渐隐、确定性、强度单调、掩码前景透明。
 */
class LiquidEffectMathTest {

    private fun gradientSource(w: Int, h: Int): IntArray = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        val r = x * 255 / (w - 1)
        val g = y * 255 / (h - 1)
        (0xFF shl 24) or (r shl 16) or (g shl 8) or ((r + g) / 2)
    }

    @Test
    fun `零强度输出原图`() {
        val src = gradientSource(8, 12)
        val out = LiquidEffectMath.composePixels(src, 8, 12, LiquidEffectMath.paramsFor(0f), 0.5f)
        assertTrue(src.contentEquals(out))
    }

    @Test
    fun `输出不透明`() {
        val src = gradientSource(6, 10)
        val out = LiquidEffectMath.composePixels(src, 6, 10, LiquidEffectMath.paramsFor(1f), 1f)
        assertTrue(out.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun `边缘渐隐中心为一角为零`() {
        assertEquals(1f, LiquidEffectMath.edgeFade(0.5f, 0.5f), 1e-4f)
        assertEquals(0f, LiquidEffectMath.edgeFade(0f, 0f), 1e-4f)
        assertEquals(0f, LiquidEffectMath.edgeFade(1f, 1f), 1e-4f)
        assertTrue(LiquidEffectMath.edgeFade(0.06f, 0.5f) < LiquidEffectMath.edgeFade(0.2f, 0.5f))
    }

    @Test
    fun `同输入同输出`() {
        val src = gradientSource(7, 9)
        val params = LiquidEffectMath.paramsFor(0.8f)
        val a = LiquidEffectMath.composePixels(src, 7, 9, params, 2f)
        val b = LiquidEffectMath.composePixels(src, 7, 9, params, 2f)
        assertTrue(a.contentEquals(b))
    }

    @Test
    fun `随时间变化`() {
        val src = gradientSource(9, 9)
        val params = LiquidEffectMath.paramsFor(1f)
        val a = LiquidEffectMath.composePixels(src, 9, 9, params, 0f)
        val b = LiquidEffectMath.composePixels(src, 9, 9, params, 1.3f)
        assertTrue(!a.contentEquals(b))
    }

    @Test
    fun `强度越大位移越大`() {
        val src = gradientSource(16, 16)
        fun drift(strength: Float): Long {
            val out = LiquidEffectMath.composePixels(src, 16, 16, LiquidEffectMath.paramsFor(strength), 0.7f)
            var sum = 0L
            for (i in out.indices) {
                val d = (out[i] and 0xFF) - (src[i] and 0xFF)
                sum += kotlin.math.abs(d)
            }
            return sum
        }
        assertTrue(drift(1f) > drift(0.3f))
        assertTrue(drift(0.3f) > 0L)
    }

    @Test
    fun `深度前景掩码为零时全透明`() {
        val src = gradientSource(5, 5)
        val out = LiquidEffectMath.composePixels(
            src, 5, 5, LiquidEffectMath.paramsFor(1f), 0f,
            maskR = ByteArray(25), maskG = ByteArray(25), surfaceType = 3, alpha = 1f,
        )
        assertTrue(out.all { (it ushr 24) == 0 })
    }

    @Test
    fun `效果区掩码为零时液态完全不动`() {
        val src = gradientSource(9, 9)
        val out = LiquidEffectMath.composePixels(
            src, 9, 9, LiquidEffectMath.paramsFor(1f), 1.7f,
            maskR = ByteArray(81), maskG = ByteArray(81),
        )
        assertTrue(src.contentEquals(out))
    }

    @Test
    fun `效果区掩码全开与无掩码一致`() {
        val src = gradientSource(9, 9)
        val params = LiquidEffectMath.paramsFor(0.7f)
        val full = ByteArray(81) { 0xFF.toByte() }
        val a = LiquidEffectMath.composePixels(src, 9, 9, params, 0.6f)
        val b = LiquidEffectMath.composePixels(src, 9, 9, params, 0.6f, maskR = full, maskG = full)
        assertTrue(a.contentEquals(b))
    }

    @Test
    fun `深度前景掩码按折射位置取样`() {
        val w = 10
        val h = 10
        val src = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        val maskR = ByteArray(w * h) { i -> if (i % w == 3) 0xFF.toByte() else 0 }
        val maskG = ByteArray(w * h) { 0xFF.toByte() }
        val shift = LiquidEffectMath.Field { _, _, out ->
            out[0] = 0.2f
            out[1] = 0f
        }
        val still = LiquidEffectMath.composePixels(
            src, w, h, LiquidEffectMath.paramsFor(0f), 0f,
            maskR = maskR, maskG = maskG, surfaceType = 3, alpha = 1f,
        )
        val shifted = LiquidEffectMath.composePixels(
            src, w, h, LiquidEffectMath.paramsFor(0f), 0f,
            maskR = maskR, maskG = maskG, surfaceType = 3, alpha = 1f,
            displacement = shift,
        )
        assertEquals(0, (still[5 * w + 5] ushr 24) and 0xFF)
        assertEquals(255, (shifted[5 * w + 5] ushr 24) and 0xFF)
    }

    @Test
    fun `无 tap 时 tap 权重为零`() {
        val params = LiquidEffectMath.paramsFor(1f)
        val c = LiquidEffectMath.caustic(0.5f, 0.5f, 1f, 0.7f, 1f, params)
        assertEquals(0f, c[3], 0f)
    }

    @Test
    fun `tap 中心权重为正半径外为零`() {
        val tap = LiquidEffectMath.Tap(u = 0.5f, v = 0.5f, radius = 0.1f, strength = 1f)
        val params = LiquidEffectMath.paramsFor(1f).copy(taps = listOf(tap))
        val center = LiquidEffectMath.caustic(0.5f, 0.5f, 1f, 0.7f, 1f, params)[3]
        val far = LiquidEffectMath.caustic(0.95f, 0.95f, 1f, 0.7f, 1f, params)[3]
        assertTrue(center > 0f)
        assertEquals(0f, far, 0f)
    }

    @Test
    fun `tap 段绕过效果区掩码`() {
        val src = gradientSource(9, 9)
        val tap = LiquidEffectMath.Tap(u = 0.5f, v = 0.5f, radius = 0.3f, strength = 1f)
        val params = LiquidEffectMath.paramsFor(1f).copy(taps = listOf(tap))
        val out = LiquidEffectMath.composePixels(
            src, 9, 9, params, 0.4f,
            maskR = ByteArray(81), maskG = ByteArray(81),
        )
        assertTrue(!src.contentEquals(out))
    }

    @Test
    fun `tap 半径外输出与无 tap 一致`() {
        val src = gradientSource(9, 9)
        val far = LiquidEffectMath.Tap(u = 5f, v = 5f, radius = 0.1f, strength = 1f)
        val withTap = LiquidEffectMath.paramsFor(0.7f).copy(taps = listOf(far))
        val a = LiquidEffectMath.composePixels(src, 9, 9, LiquidEffectMath.paramsFor(0.7f), 0.6f)
        val b = LiquidEffectMath.composePixels(src, 9, 9, withTap, 0.6f)
        assertTrue(a.contentEquals(b))
    }

    @Test
    fun `零位移场与原图一致`() {
        val src = gradientSource(9, 7)
        val params = LiquidEffectMath.paramsFor(0f)
        val zero = LiquidEffectMath.Field { _, _, out ->
            out[0] = 0f
            out[1] = 0f
        }
        val a = LiquidEffectMath.composePixels(src, 9, 7, params, 0f)
        val b = LiquidEffectMath.composePixels(src, 9, 7, params, 0f, displacement = zero)
        assertTrue(a.contentEquals(b))
    }

    @Test
    fun `位移场按增益平移取样`() {
        val w = 10
        val h = 10
        val src = IntArray(w * h) { i ->
            val x = i % w
            (0xFF shl 24) or ((x * 255 / (w - 1)) shl 16)
        }
        val shift = LiquidEffectMath.Field { _, _, out ->
            out[0] = 0.2f
            out[1] = 0f
        }
        val out = LiquidEffectMath.composePixels(
            src, w, h, LiquidEffectMath.paramsFor(0f), 0f,
            displacement = shift,
        )
        val got = (out[2] ushr 16) and 0xFF
        val want = (src[0] ushr 16) and 0xFF
        assertEquals(want, got)
    }

    @Test
    fun `位移增益为零等价无位移`() {
        val src = gradientSource(8, 6)
        val params = LiquidEffectMath.paramsFor(1f)
        val shift = LiquidEffectMath.Field { _, _, out ->
            out[0] = 0.3f
            out[1] = -0.2f
        }
        val a = LiquidEffectMath.composePixels(src, 8, 6, params, 0.4f)
        val b = LiquidEffectMath.composePixels(
            src, 8, 6, params, 0.4f,
            displacement = shift, displacementGain = 0f,
        )
        assertTrue(a.contentEquals(b))
    }

    @Test
    fun `弹簧格子触摸能扭曲取样`() {
        val w = 80
        val h = 120
        val src = gradientSource(w, h)
        val params = LiquidEffectMath.paramsFor(0.8f)
        val lattice = SpringLattice(w, h)
        val calm = LiquidEffectMath.composePixels(src, w, h, params, 0f, displacement = lattice)
        lattice.touch(0.5f, 0.5f, SpringLattice.TOUCH_IMPULSE_X, SpringLattice.TOUCH_IMPULSE_Y)
        lattice.step(1f / 60f)
        val pressed = LiquidEffectMath.composePixels(src, w, h, params, 0f, displacement = lattice)
        assertTrue(!calm.contentEquals(pressed))
    }

    @Test
    fun `零位移场扭曲保持原样`() {
        val src = gradientSource(8, 8)
        val zero = LiquidEffectMath.Field { _, _, out ->
            out[0] = 0f
            out[1] = 0f
        }
        val out = LiquidEffectMath.warpPixels(src, 8, 8, zero)
        assertTrue(src.contentEquals(out))
    }

    @Test
    fun `扭曲按位移平移取样`() {
        val w = 10
        val h = 10
        val src = IntArray(w * h) { i ->
            val x = i % w
            (0xFF shl 24) or ((x * 255 / (w - 1)) shl 16)
        }
        val shift = LiquidEffectMath.Field { _, _, out ->
            out[0] = 0.2f
            out[1] = 0f
        }
        val out = LiquidEffectMath.warpPixels(src, w, h, shift)
        assertEquals((src[0] ushr 16) and 0xFF, (out[2] ushr 16) and 0xFF)
    }

    @Test
    fun `焦散法线场为单位向量且确定`() {
        val p = LiquidEffectMath.paramsFor(0.6f)
        val a = LiquidEffectMath.normalField(12, 20, 12f / 20f, 0f, p)
        assertEquals(12 * 20 * 2, a.size)
        for (i in 0 until 12 * 20) {
            val nx = a[i * 2]
            val ny = a[i * 2 + 1]
            assertTrue("法线 xy 模不超过 1", nx * nx + ny * ny <= 1.0001f)
        }
        val b = LiquidEffectMath.normalField(12, 20, 12f / 20f, 0f, p)
        assertTrue(a.contentEquals(b))
    }

    @Test
    fun `法线tap场中心沿法线且取负`() {
        // 常量法线 (1,0)，tap 打在正中：顶点位移 = -normal*tap*0.1
        val w = 10
        val h = 10
        val normals = FloatArray(w * h * 2)
        for (i in 0 until w * h) normals[i * 2] = 1f
        val taps = listOf(LiquidEffectMath.Tap(0.5f, 0.5f, 0.3f, 0.4f))
        val field = LiquidEffectMath.tapFieldWithNormals(normals, w, h, taps, 1f)
        val out = FloatArray(2)
        field.displacementAt(0.5f, 0.5f, out)
        assertEquals(-0.4f * 0.1f, out[0], 1e-4f)
        assertEquals(0f, out[1], 1e-4f)
        field.displacementAt(0.95f, 0.5f, out)
        assertEquals(0f, out[0], 1e-4f)
        assertEquals(0f, out[1], 1e-4f)
    }

    @Test
    fun `掩码模糊保持全零与全满`() {
        val w = 9
        val h = 7
        assertTrue(LiquidEffectMath.blurMask(ByteArray(w * h), w, h).all { it == 0.toByte() })
        val full = ByteArray(w * h) { 0xFF.toByte() }
        assertTrue(LiquidEffectMath.blurMask(full, w, h).all { (it.toInt() and 0xFF) >= 254 })
    }

    @Test
    fun `掩码模糊向邻域扩散且中心下降`() {
        val w = 41
        val h = 41
        val mask = ByteArray(w * h)
        mask[20 * w + 20] = 0xFF.toByte()
        val blurred = LiquidEffectMath.blurMask(mask, w, h)
        val center = blurred[20 * w + 20].toInt() and 0xFF
        val near = blurred[20 * w + 21].toInt() and 0xFF
        assertEquals(0, blurred[0].toInt() and 0xFF)
        assertTrue(center in 1..254)
        assertTrue(near > 0)
    }

    @Test
    fun `掩码模糊半径为零保持原样`() {
        val mask = ByteArray(20) { (it * 13).toByte() }
        assertTrue(LiquidEffectMath.blurMask(mask, 5, 4, radius = 0f).contentEquals(mask))
    }

    @Test
    fun `掩码模糊把硬边化成过渡带`() {
        val w = 33
        val h = 33
        val mask = ByteArray(w * h) { i -> if ((i % w) < 16) 0xFF.toByte() else 0 }
        val blurred = LiquidEffectMath.blurMask(mask, w, h)
        assertEquals(255, blurred[16 * w + 10].toInt() and 0xFF)
        assertEquals(0, blurred[16 * w + 22].toInt() and 0xFF)
        assertTrue((blurred[16 * w + 16].toInt() and 0xFF) in 1..254)
    }

    @Test
    fun `法线tap场方向随法线`() {
        val w = 4
        val h = 4
        val normals = FloatArray(w * h * 2)
        for (i in 0 until w * h) normals[i * 2 + 1] = 1f
        val taps = listOf(LiquidEffectMath.Tap(0.5f, 0.5f, 0.4f, 0.4f))
        val field = LiquidEffectMath.tapFieldWithNormals(normals, w, h, taps, 1f)
        val out = FloatArray(2)
        field.displacementAt(0.5f, 0.5f, out)
        assertEquals(0f, out[0], 1e-4f)
        assertEquals(-0.4f * 0.1f, out[1], 1e-4f)
    }

    @Test
    fun `折射档焦散强度取原版四档表`() {
        assertEquals(0.05f, LiquidEffectMath.causticStrengthFor(1), 1e-6f)
        assertEquals(0.133f, LiquidEffectMath.causticStrengthFor(2), 1e-6f)
        assertEquals(0.166f, LiquidEffectMath.causticStrengthFor(3), 1e-6f)
        assertEquals(0.2f, LiquidEffectMath.causticStrengthFor(4), 1e-6f)
        assertEquals(0.05f, LiquidEffectMath.causticStrengthFor(0), 1e-6f)
        assertEquals(0.2f, LiquidEffectMath.causticStrengthFor(9), 1e-6f)
    }

    @Test
    fun `折射档只改焦散强度波与高光不变`() {
        val g1 = LiquidEffectMath.paramsFor(1f, 1)
        val g4 = LiquidEffectMath.paramsFor(1f, 4)
        assertEquals(0.05f, g1.caustic, 1e-6f)
        assertEquals(0.2f, g4.caustic, 1e-6f)
        assertEquals(g1.waves, g4.waves, 0f)
        assertEquals(g1.highlights, g4.highlights, 0f)
    }

    @Test
    fun `缺省折射档与原行为一致`() {
        val legacy = LiquidEffectMath.paramsFor(0.7f)
        val explicit = LiquidEffectMath.paramsFor(0.7f, 1)
        assertEquals(legacy.caustic, explicit.caustic, 0f)
        assertEquals(legacy.waves, explicit.waves, 0f)
        assertEquals(legacy.highlights, explicit.highlights, 0f)
    }
}
