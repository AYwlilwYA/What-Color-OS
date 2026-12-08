package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.FlashCardEffectMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 闪卡契约：零强度恒等、提亮方向、不透明、确定性、随时间移动。 */
class FlashCardEffectMathTest {

    private fun gradient(w: Int, h: Int): IntArray = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        val r = x * 255 / (w - 1)
        val g = y * 255 / (h - 1)
        (0xFF shl 24) or (r shl 16) or (g shl 8) or ((r + g) / 2)
    }

    @Test
    fun `零强度输出原图`() {
        val src = gradient(24, 16)
        val out = FlashCardEffectMath.composePixels(src, 24, 16, FlashCardEffectMath.paramsFor(0f))
        assertTrue(src.contentEquals(out))
    }

    @Test
    fun `输出不透明`() {
        val src = gradient(24, 16)
        val out = FlashCardEffectMath.composePixels(src, 24, 16, FlashCardEffectMath.paramsFor(1f))
        assertTrue(out.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun `除法提亮使画面变亮`() {
        val src = gradient(24, 16)
        val out = FlashCardEffectMath.composePixels(src, 24, 16, FlashCardEffectMath.paramsFor(1f))
        var before = 0L
        var after = 0L
        for (i in src.indices) {
            before += (src[i] and 0xFF)
            after += (out[i] and 0xFF)
        }
        assertTrue(after > before)
    }

    @Test
    fun `强度越大变化越大`() {
        val src = gradient(24, 16)
        fun drift(s: Float): Long {
            val out = FlashCardEffectMath.composePixels(src, 24, 16, FlashCardEffectMath.paramsFor(s))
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
    fun `同输入同输出`() {
        val src = gradient(24, 16)
        val p = FlashCardEffectMath.paramsFor(0.8f)
        val a = FlashCardEffectMath.composePixels(src, 24, 16, p, 0.3f)
        val b = FlashCardEffectMath.composePixels(src, 24, 16, p, 0.3f)
        assertTrue(a.contentEquals(b))
    }

    @Test
    fun `光带静止档不随时间变化`() {
        val src = gradient(24, 16)
        val p = FlashCardEffectMath.paramsFor(1f)
        val a = FlashCardEffectMath.composePixels(src, 24, 16, p, 0f)
        val b = FlashCardEffectMath.composePixels(src, 24, 16, p, 1.6f)
        assertTrue(a.contentEquals(b))
    }

    @Test
    fun `光带满强度在画面内部明显提亮`() {
        val w = 108
        val h = 240
        val src = IntArray(w * h) { (0xFF shl 24) or 0x606060 }
        val out = FlashCardEffectMath.composePixels(src, w, h, FlashCardEffectMath.paramsFor(1f))
        var peak = 0
        var bright = 0
        for (i in out.indices) {
            val v = 0.299f * ((out[i] shr 16) and 0xFF) + 0.587f * ((out[i] shr 8) and 0xFF) +
                0.114f * (out[i] and 0xFF)
            if (v > 96f) bright++
            peak = maxOf(peak, (out[i] shr 16) and 0xFF, (out[i] shr 8) and 0xFF, out[i] and 0xFF)
        }
        assertTrue("亮带过少: $bright", bright > w * h / 20)
        assertTrue("峰值偏暗: $peak", peak > 120)
    }

    @Test
    fun `光带呈彩虹色而非灰白`() {
        val w = 108
        val h = 240
        val src = IntArray(w * h) { (0xFF shl 24) or 0x606060 }
        val out = FlashCardEffectMath.composePixels(src, w, h, FlashCardEffectMath.paramsFor(1f))
        var colored = 0
        for (i in out.indices) {
            val r = (out[i] shr 16) and 0xFF
            val g = (out[i] shr 8) and 0xFF
            val b = out[i] and 0xFF
            val mx = maxOf(r, g, b)
            val mn = minOf(r, g, b)
            if (mx - mn > 24) colored++
        }
        assertTrue("彩色像素占比不足: $colored", colored > w * h / 50)
    }

    @Test
    fun `第二样式零强度输出原图`() {
        val src = IntArray(32 * 24) { i ->
            val x = i % 32
            val y = i / 32
            (0xFF shl 24) or ((x * 7) shl 16) or ((y * 9) shl 8) or (x + y)
        }
        val out = FlashCardEffectMath.composeD2Pixels(
            src, 32, 24, FlashCardEffectMath.paramsFor(0f), 0f,
        )
        assertTrue(src.contentEquals(out))
    }

    @Test
    fun `第二样式径向曲线内亮外暗`() {
        val inner = FloatArray(4)
        val outer = FloatArray(4)
        FlashCardEffectMath.radialCurve(0.05f, inner)
        FlashCardEffectMath.radialCurve(0.95f, outer)
        assertEquals(1f, inner[0], 1e-6f)
        assertEquals(1f, inner[3], 1e-6f)
        assertEquals(0.3f, outer[0], 1e-6f)
        assertTrue(FlashCardEffectMath.curveChannel(0.5f, 1f) > FlashCardEffectMath.curveChannel(0.5f, 0.3f))
    }

    @Test
    fun `第二样式输出不透明`() {
        val src = IntArray(16 * 16) { 0xFF404040.toInt() }
        val out = FlashCardEffectMath.composeD2Pixels(
            src, 16, 16, FlashCardEffectMath.paramsFor(1f), 0f,
        )
        assertTrue(out.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun `第三样式零强度输出原图`() {
        val src = IntArray(24 * 16) { i ->
            val x = i % 24
            val y = i / 24
            (0xFF shl 24) or ((x * 9) shl 16) or ((y * 13) shl 8) or (x + y)
        }
        val out = FlashCardEffectMath.composeD3Pixels(
            src, 24, 16, FlashCardEffectMath.paramsFor(0f),
        )
        assertTrue(src.contentEquals(out))
    }

    @Test
    fun `第三样式产生非零光束且不透明`() {
        val w = 32
        val h = 48
        val src = IntArray(w * h) { 0xFF606060.toInt() }
        val out = FlashCardEffectMath.composeD3Pixels(
            src, w, h, FlashCardEffectMath.paramsFor(1f),
        )
        assertTrue(out.all { (it ushr 24) == 0xFF })
        var changed = 0
        for (i in out.indices) {
            if ((out[i] and 0xFF) != (src[i] and 0xFF)) changed++
        }
        assertTrue("光束应改变部分像素", changed > out.size / 20)
    }

    @Test
    fun `第五样式零强度输出原图且满强度提亮`() {
        val w = 108
        val h = 240
        val src = IntArray(w * h) { 0xFF404040.toInt() }
        val zero = FlashCardEffectMath.composeD5Pixels(
            src, w, h, FlashCardEffectMath.paramsFor(0f), 0f,
        )
        assertTrue(src.contentEquals(zero))
        val full = FlashCardEffectMath.composeD5Pixels(
            src, w, h, FlashCardEffectMath.paramsFor(1f), 0f,
        )
        fun sum(a: IntArray) = a.sumOf { it and 0xFF }
        assertTrue("满强度应由亮斑提亮", sum(full) > sum(src))
    }

    @Test
    fun `第五样式自定义图案全透明时不出亮斑`() {
        val w = 108
        val h = 240
        val src = IntArray(w * h) { 0xFF404040.toInt() }
        val clear = IntArray(8 * 8)
        val p = FlashCardEffectMath.D5Params(
            pattern = clear, patternWidth = 8, patternHeight = 8,
        )
        val out = FlashCardEffectMath.composeD5Pixels(
            src, w, h, FlashCardEffectMath.paramsFor(1f), 0f, p,
        )
        assertTrue("全透明图案应完全不出亮斑", src.contentEquals(out))
    }

    @Test
    fun `第五样式自定义图案不透明时提亮`() {
        val w = 108
        val h = 240
        val src = IntArray(w * h) { 0xFF404040.toInt() }
        val white = IntArray(8 * 8) { 0xFFFFFFFF.toInt() }
        val p = FlashCardEffectMath.D5Params(
            pattern = white, patternWidth = 8, patternHeight = 8,
        )
        val out = FlashCardEffectMath.composeD5Pixels(
            src, w, h, FlashCardEffectMath.paramsFor(1f), 0f, p,
        )
        fun sum(a: IntArray) = a.sumOf { it and 0xFF }
        assertTrue("不透明图案应提亮", sum(out) > sum(src))
    }

    @Test
    fun `光带姿态为零时与不传姿态逐像素一致`() {
        val a = FloatArray(3)
        val b = FloatArray(3)
        for (j in 0 until 16) {
            for (i in 0 until 16) {
                val u = (i + 0.5f) / 16f
                val v = (j + 0.5f) / 16f
                FlashCardEffectMath.effectColor(u, v, 0f, a)
                FlashCardEffectMath.effectColor(u, v, 0f, b, 0f, 0f)
                assertEquals(a[0], b[0], 0f)
                assertEquals(a[1], b[1], 0f)
                assertEquals(a[2], b[2], 0f)
            }
        }
    }

    @Test
    fun `光带随姿态平移且X轴方向与iMouse一致`() {
        val hi = FloatArray(3)
        val lo = FloatArray(3)
        // (u+v)=0.2 落在下行段，相位增大则带值减小 ⇒ soX>0 应比 soX<0 更暗。
        FlashCardEffectMath.effectColor(0.1f, 0.1f, 0f, hi, 1f, 0f)
        FlashCardEffectMath.effectColor(0.1f, 0.1f, 0f, lo, -1f, 0f)
        assertTrue("倾斜应改变亮带强度", hi[0] != lo[0])
        assertTrue("soX 正向应使下行段更暗", hi[0] < lo[0])
    }

    @Test
    fun `光带姿态通道对Y轴同样生效`() {
        val a = FloatArray(3)
        val b = FloatArray(3)
        FlashCardEffectMath.effectColor(0.1f, 0.1f, 0f, a, 0f, 0f)
        FlashCardEffectMath.effectColor(0.1f, 0.1f, 0f, b, 0f, 1f)
        assertTrue("soY 应改变亮带强度", a[0] != b[0])
    }
}
