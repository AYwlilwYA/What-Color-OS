package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.FlashCardEffectMath
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 闪卡 d3：光束场随姿态入参 soX/soY 变化，静止档与原实现一致。
 */
class FlashCardD3SensorContractTest {

    private val w = 270
    private val h = 594

    private fun source(): IntArray {
        val out = IntArray(w * h)
        for (i in out.indices) {
            out[i] = (0xFF shl 24) or (0x60 shl 16) or (0x60 shl 8) or 0x60
        }
        return out
    }

    private fun render(p: FlashCardEffectMath.D3Params): IntArray =
        FlashCardEffectMath.composeD3Pixels(
            source(), w, h, FlashCardEffectMath.Params(intensity = 1f), p,
        )

    private fun differing(a: IntArray, b: IntArray): Int {
        var n = 0
        for (i in a.indices) if (a[i] != b[i]) n++
        return n
    }

    @Test
    fun defaultSensorIsCentered() {
        val p = FlashCardEffectMath.D3Params()
        assertEquals(0f, p.soX, 0f)
        assertEquals(0f, p.soY, 0f)
        assertEquals(18f, p.density, 0f)
        assertEquals(0.7f, p.thicknessMin, 0f)
        assertEquals(0.87f, p.thicknessMax, 0f)
        assertEquals(0.02f, p.chromatic, 0f)
        assertEquals(2.42f, p.brightness, 0f)
    }

    @Test
    fun sensorZeroMatchesDefaultParams() {
        val zero = render(FlashCardEffectMath.D3Params(soX = 0f, soY = 0f))
        val plain = render(FlashCardEffectMath.D3Params())
        assertArrayEquals(plain, zero)
    }

    @Test
    fun sensorMovesBeamField() {
        val left = render(FlashCardEffectMath.D3Params(soX = -1f))
        val right = render(FlashCardEffectMath.D3Params(soX = 1f))
        val changed = differing(left, right)
        assertTrue("soX 应改变光束场，实际差异 $changed", changed > w * h / 30)
    }

    @Test
    fun sensorAxesAreIndependent() {
        val x = render(FlashCardEffectMath.D3Params(soX = 1f))
        val y = render(FlashCardEffectMath.D3Params(soY = 1f))
        assertTrue("soX 与 soY 应各自独立生效", differing(x, y) > w * h / 30)
    }

    @Test
    fun sensorIsClamped() {
        val edge = render(FlashCardEffectMath.D3Params(soX = 1f, soY = 1f))
        val over = render(FlashCardEffectMath.D3Params(soX = 4f, soY = 9f))
        val edgeNeg = render(FlashCardEffectMath.D3Params(soX = -1f, soY = -1f))
        val overNeg = render(FlashCardEffectMath.D3Params(soX = -3f, soY = -2f))
        assertArrayEquals(edge, over)
        assertArrayEquals(edgeNeg, overNeg)
    }

    @Test
    fun renderIsDeterministic() {
        val p = FlashCardEffectMath.D3Params(soX = 0.4f, soY = -0.6f)
        assertArrayEquals(render(p), render(p))
    }

    @Test
    fun blurMatchesOriginalKernel() {
        val bw = 9
        val bh = 9
        val beam = FloatArray(bw * bh * 3)
        val center = (4 * bw + 4) * 3
        beam[center] = 1f
        beam[center + 1] = 1f
        beam[center + 2] = 1f
        val out = FlashCardEffectMath.blurBeam(beam, bw, bh)
        assertEquals(4f / 16f, out[center], 1e-6f)
        assertEquals(2f / 16f / 2f, out[(4 * bw + 5) * 3], 1e-6f)
        assertEquals(2f / 16f / 2f, out[(4 * bw + 6) * 3], 1e-6f)
        assertEquals(1f / 16f / 4f, out[(5 * bw + 5) * 3], 1e-6f)
        assertEquals(1f / 16f / 4f, out[(6 * bw + 6) * 3], 1e-6f)
        var sum = 0f
        for (i in 0 until bw * bh) sum += out[i * 3]
        assertEquals(1f, sum, 1e-5f)
    }
}
