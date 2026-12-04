package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.FlashCardEffectMath
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 闪卡 d2（虹彩）：效应纹理按原版 `d2_fbo.glsl` 的彩虹带 + 径向遮罩公式逐点核对。
 */
class FlashCardD2RainbowContractTest {

    private val width = 1080
    private val height = 2376

    /** 原版着色器公式在 1080x2376 下的参考取值。 */
    private val reference = listOf(
        Triple(0.5f to 0.5f, floatArrayOf(0.160768f, 0.271441f, 0.631431f), "画面中心"),
        Triple(0.5f to 0.2f, floatArrayOf(0f, 0.260190f, 0.172175f), "中心上方"),
        Triple(0.1f to 0.1f, floatArrayOf(0f, 0.168767f, 0.047754f), "左上角"),
        Triple(0.9f to 0.2f, floatArrayOf(0f, 0.241660f, 0.066605f), "右上"),
        Triple(0.3f to 0.85f, floatArrayOf(0.164451f, 0f, 0.314685f), "左下"),
        Triple(0.75f to 0.6f, floatArrayOf(0.138530f, 0.156935f, 0.567651f), "右下"),
        Triple(0.5f to 0.95f, floatArrayOf(0.129053f, 0f, 0.218036f), "底部"),
        Triple(0.5f to 0.05f, floatArrayOf(0f, 0.190051f, 0f), "顶部"),
    )

    @Test
    fun `效应纹理逐点等于原版公式`() {
        val got = FloatArray(3)
        for ((point, want, label) in reference) {
            FlashCardEffectMath.d2EffectColor(point.first, point.second, width, height, out = got)
            for (i in 0 until 3) {
                assertEquals("$label ch=$i", want[i], got[i], 1e-3f)
            }
        }
    }

    @Test
    fun `中心遮罩比边缘更亮`() {
        val center = FloatArray(3)
        val edge = FloatArray(3)
        FlashCardEffectMath.d2EffectColor(0.5f, 0.5f, width, height, out = center)
        FlashCardEffectMath.d2EffectColor(0.5f, 0.05f, width, height, out = edge)
        assertTrue(
            "中心峰值应高于边缘，实际 center=${center.maxOrNull()} edge=${edge.maxOrNull()}",
            center.maxOrNull()!! > edge.maxOrNull()!!,
        )
    }

    @Test
    fun `沿带方向覆盖多种色相`() {
        val got = FloatArray(3)
        val dominant = mutableSetOf<Int>()
        var v = 0.05f
        while (v < 0.98f) {
            FlashCardEffectMath.d2EffectColor(0.5f, v, width, height, out = got)
            var best = 0
            for (i in 1 until 3) if (got[i] > got[best]) best = i
            dominant += best
            v += 0.02f
        }
        assertTrue("沿带方向应出现多种色相，实际 $dominant", dominant.size >= 2)
    }

    @Test
    fun `显式半屏中心与默认一致`() {
        val a = FloatArray(3)
        val b = FloatArray(3)
        FlashCardEffectMath.d2EffectColor(0.3f, 0.7f, width, height, 0.5f, 0.5f, a)
        FlashCardEffectMath.d2EffectColor(0.3f, 0.7f, width, height, out = b)
        assertArrayEquals(b, a, 0f)
    }

    @Test
    fun `姿态中心移动后效应纹理等于原版公式`() {
        val got = FloatArray(3)
        FlashCardEffectMath.d2EffectColor(0.5f, 0.62f, width, height, 0.5f, 0.2f, got)
        assertEquals(0f, got[0], 1e-3f)
        assertEquals(0.158727f, got[1], 1e-3f)
        assertEquals(0.143038f, got[2], 1e-3f)
    }

    @Test
    fun `遮罩圆心跟随姿态中心`() {
        val atCenter = FloatArray(3)
        val away = FloatArray(3)
        FlashCardEffectMath.d2EffectColor(0.9f, 0.5f, width, height, 0.9f, 0.5f, atCenter)
        FlashCardEffectMath.d2EffectColor(0.9f, 0.5f, width, height, 0.1f, 0.5f, away)
        assertTrue(
            "遮罩圆心处应更亮，实际 ${atCenter.maxOrNull()} vs ${away.maxOrNull()}",
            atCenter.maxOrNull()!! > away.maxOrNull()!!,
        )
    }

    @Test
    fun `中心随姿态移动改变合成画面`() {
        val w = 64
        val h = 128
        val src = IntArray(w * h) { 0xFF808080.toInt() }
        val a = FlashCardEffectMath.composeD2Pixels(
            src, w, h, FlashCardEffectMath.paramsFor(1f), 0f, 0.5f, 0.5f,
        )
        val b = FlashCardEffectMath.composeD2Pixels(
            src, w, h, FlashCardEffectMath.paramsFor(1f), 0f, 0.8f, 0.3f,
        )
        var differing = 0
        for (i in a.indices) if (a[i] != b[i]) differing++
        assertTrue("中心移动应改变画面，实际差异 $differing", differing > w * h / 30)
    }

    @Test
    fun `中灰底提亮不过曝且保留色彩`() {
        val w = 64
        val h = 128
        val src = IntArray(w * h) { 0xFF808080.toInt() }
        val out = FlashCardEffectMath.composeD2Pixels(
            src, w, h, FlashCardEffectMath.paramsFor(1f), 0f,
        )
        var sum = 0L
        var minC = 255
        var maxC = 0
        for (c in out) {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            sum += r + g + b
            minC = minOf(minC, r, g, b)
            maxC = maxOf(maxC, r, g, b)
        }
        val mean = sum / (out.size * 3.0)
        assertTrue("中灰底平均亮度应适中，实际 $mean", mean in 20.0..250.0)
        assertTrue("彩虹应带来通道差异，实际 $minC..$maxC", maxC - minC > 24)
    }
}
