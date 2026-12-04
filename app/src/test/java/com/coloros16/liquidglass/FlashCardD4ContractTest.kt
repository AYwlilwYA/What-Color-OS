package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.FlashCardEffectMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 闪卡 d4：原版参数表 + 粒子场在光圈内提亮、光圈外保持原样。
 */
class FlashCardD4ContractTest {

    private val w = 270
    private val h = 594

    private fun source(): IntArray {
        val out = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val g = 96
                out[y * w + x] = (0xFF shl 24) or (g shl 16) or (g shl 8) or g
            }
        }
        return out
    }

    private fun lum(c: Int): Int {
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    @Test
    fun paramsMatchOriginalRuntimeValues() {
        val p = FlashCardEffectMath.D4Params()
        assertEquals(257f, p.smallScale, 0f)
        assertEquals(1250f, p.smallContrast, 0f)
        assertEquals(-310f, p.smallBright, 0f)
        assertEquals(0.72f, p.threshold, 0f)
        assertEquals(0.86f, p.softness, 0f)
        assertEquals(48f, p.densityPower, 0f)
        assertEquals(29f, p.spotSize, 0f)
        assertEquals(167.7f, p.largeScale, 0f)
        assertEquals(956f, p.largeContrast, 0f)
        assertEquals(-295f, p.largeBright, 0f)
        assertEquals(0.85f, p.largeThreshold, 0f)
        assertEquals(0.4f, p.largeSoftness, 0f)
        assertEquals(4.8f, p.largeDensityPower, 0f)
        assertEquals(28f, p.largeSpotSize, 0f)
        assertEquals(12.5f, p.largeSpotBoost, 0f)
        assertEquals(2.5f, p.largeHighlightRoll, 0f)
        assertEquals(1.08f, p.largeLayerWeight, 0f)
        assertEquals(1f, p.apertureRadius, 0f)
        assertEquals(0.25f, p.apertureSoftness, 0f)
        assertEquals(5.94f, p.particleGain, 0f)
        assertEquals(2.3f, p.particleGamma, 0f)
        assertEquals(0.3f, p.darkFloor, 0f)
    }

    /** 阳性对照：构建期兜底组的取值与运行时不同，若退回兜底组本用例即失败。 */
    @Test
    fun fallbackBuildValuesAreNotUsed() {
        val p = FlashCardEffectMath.D4Params()
        assertTrue("光圈不得退回 0.4", p.apertureRadius != 0.4f)
        assertTrue("大粒子层尺度不得退回 40", p.largeScale != 40f)
        assertTrue("粒子增益不得退回 1.5", p.particleGain != 1.5f)
        assertTrue("密度幂不得退回 28", p.densityPower != 28f)
    }

    /** 粒子必须稀疏：整屏大面积提亮说明光圈/增益取错组。 */
    @Test
    fun particlesStaySparse() {
        val src = source()
        val out = FlashCardEffectMath.composeD4Pixels(src, w, h, 1f)
        var lit = 0
        for (i in src.indices) {
            if (lum(out[i]) - lum(src[i]) > 8) lit++
        }
        val ratio = lit.toDouble() / src.size
        assertTrue("亮起像素占比 $ratio 应低于 3%", ratio < 0.03)
    }

    @Test
    fun intensityZeroKeepsSource() {
        val src = source()
        val out = FlashCardEffectMath.composeD4Pixels(src, w, h, 0f)
        assertTrue(src.contentEquals(out))
    }

    @Test
    fun particlesBrightenInsideApertureOnly() {
        val src = source()
        val out = FlashCardEffectMath.composeD4Pixels(src, w, h, 1f)
        var maxGain = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val gain = lum(out[y * w + x]) - lum(src[y * w + x])
                if (gain > maxGain) maxGain = gain
            }
        }
        assertTrue("光圈内应有明显提亮，实测最大增益 $maxGain", maxGain > 20)
    }

    @Test
    fun apertureEdgeStaysUntouched() {
        val src = source()
        val out = FlashCardEffectMath.composeD4Pixels(src, w, h, 1f)
        assertEquals(src[0], out[0])
        assertEquals(src[w - 1], out[w - 1])
        assertEquals(src[(h - 1) * w], out[(h - 1) * w])
        assertEquals(src[h * w - 1], out[h * w - 1])
    }

    @Test
    fun evolutionChangesParticles() {
        val src = source()
        val a = FlashCardEffectMath.composeD4Pixels(src, w, h, 1f, evolution = 0f)
        val b = FlashCardEffectMath.composeD4Pixels(src, w, h, 1f, evolution = 2f)
        assertTrue("演化时间不同，粒子场应变化", !a.contentEquals(b))
    }

    @Test
    fun renderIsDeterministic() {
        val src = source()
        val a = FlashCardEffectMath.composeD4Pixels(src, w, h, 0.8f, evolution = 1.3f)
        val b = FlashCardEffectMath.composeD4Pixels(src, w, h, 0.8f, evolution = 1.3f)
        assertTrue(a.contentEquals(b))
    }
}
