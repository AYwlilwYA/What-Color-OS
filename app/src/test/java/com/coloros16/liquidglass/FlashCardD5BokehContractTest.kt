package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.FlashCardEffectMath
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 闪卡 d5（图案）：原版是 121 个图案实例的粒子绘制，效应纹理连除两次。
 * 这里核对粒子数量、尺寸、稀疏度与确定性。
 */
class FlashCardD5BokehContractTest {

    private val w = 540
    private val h = 1188
    private val src = IntArray(w * h) { 0xFF404040.toInt() }

    private fun compose(
        intensity: Float,
        p: FlashCardEffectMath.D5Params = FlashCardEffectMath.D5Params(),
    ): IntArray = FlashCardEffectMath.composeD5Pixels(
        src, w, h, FlashCardEffectMath.paramsFor(intensity), 0f, p,
    )

    private fun diffCount(out: IntArray, threshold: Int): Int {
        var n = 0
        for (i in out.indices) {
            val a = (out[i] shr 16) and 0xFF
            val b = (src[i] shr 16) and 0xFF
            if (kotlin.math.abs(a - b) > threshold) n++
        }
        return n
    }

    @Test
    fun `零强度输出原图`() {
        assertTrue(src.contentEquals(compose(0f)))
    }

    @Test
    fun `零粒子无变化`() {
        assertTrue(
            src.contentEquals(compose(1f, FlashCardEffectMath.D5Params(count = 0))),
        )
    }

    @Test
    fun `同种子可复现_换种子变布局`() {
        val a = compose(1f)
        val b = compose(1f)
        assertTrue("同种子必须逐像素一致", a.contentEquals(b))
        val c = compose(1f, FlashCardEffectMath.D5Params(seed = 0x12345))
        assertFalse("换种子应重排粒子", a.contentEquals(c))
    }

    @Test
    fun `图案为稀疏亮斑而非整屏雾`() {
        val out = compose(1f)
        val changed = diffCount(out, 4)
        val ratio = changed.toDouble() / out.size
        assertTrue("亮斑应覆盖画面一部分，实际 $ratio", ratio in 0.005..0.40)
        var maxLight = 0
        for (i in out.indices) maxLight = maxOf(maxLight, (out[i] shr 16) and 0xFF)
        assertTrue("亮斑应明显提亮，实际 max=$maxLight", maxLight > 96)
    }

    @Test
    fun `单个粒子直径贴合图案半边长`() {
        var checked = false
        for (seed in 1..40) {
            val out = compose(1f, FlashCardEffectMath.D5Params(count = 1, seed = seed))
            var x0 = w
            var x1 = -1
            var y0 = h
            var y1 = -1
            var changed = 0
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val i = y * w + x
                    val a = (out[i] shr 16) and 0xFF
                    val b = (src[i] shr 16) and 0xFF
                    if (kotlin.math.abs(a - b) > 2) {
                        changed++
                        x0 = minOf(x0, x); x1 = maxOf(x1, x)
                        y0 = minOf(y0, y); y1 = maxOf(y1, y)
                    }
                }
            }
            if (changed == 0 || x0 < 3 || y0 < 3 || x1 > w - 4 || y1 > h - 4) continue
            val bw = x1 - x0 + 1
            val bh = y1 - y0 + 1
            assertTrue("单粒子宽高应接近，实际 ${bw}x$bh", kotlin.math.abs(bw - bh) <= 12)
            assertTrue("单粒子直径应在图案半边长量级，实际 ${bw}x$bh", bw in 28..80)
            checked = true
            break
        }
        assertTrue("40 个种子内应有完整落在画面内的单粒子", checked)
    }

    @Test
    fun `姿态相位改变粒子亮度分布`() {
        val still = compose(1f)
        val tilted = compose(1f, FlashCardEffectMath.D5Params(sensorX = 0.6f, sensorY = -0.4f))
        assertFalse("姿态变化应改变闪烁相位", still.contentEquals(tilted))
    }

    @Test
    fun `姿态为零等同于旧静止帧`() {
        val zero = compose(1f, FlashCardEffectMath.D5Params(sensorX = 0f, sensorY = 0f))
        assertTrue(zero.contentEquals(compose(1f)))
    }

    @Test
    fun `强度提高亮度只增不减`() {
        fun sum(a: IntArray) = a.sumOf { it and 0xFF }
        val half = sum(compose(0.5f))
        val full = sum(compose(1f))
        assertTrue("0.5 强度不应超过 1.0，实际 $half / $full", half <= full)
    }
}
