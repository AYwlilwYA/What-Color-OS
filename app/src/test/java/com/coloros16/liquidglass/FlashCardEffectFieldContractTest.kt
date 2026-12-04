package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.FlashCardEffectMath
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 闪卡效果场幅值：原版为暗底亮带贴图，双次除法对亮部放大极强，幅值偏大会整屏过曝。
 */
class FlashCardEffectFieldContractTest {

    private fun sample(): List<FloatArray> {
        val eff = FloatArray(3)
        val out = ArrayList<FloatArray>(64 * 64)
        for (j in 0 until 64) {
            for (i in 0 until 64) {
                FlashCardEffectMath.effectColor((i + 0.5f) / 64f, (j + 0.5f) / 64f, 0f, eff)
                out.add(eff.copyOf())
            }
        }
        return out
    }

    @Test
    fun restingSheenStaysLowAmplitude() {
        val samples = sample()
        val peak = samples.maxOf { it.max() }
        val mean = samples.sumOf { (it[0] + it[1] + it[2]) / 3.0 } / samples.size
        assertTrue("峰值 $peak 不应超过 0.62", peak <= 0.62f)
        assertTrue("均值 $mean 应低于 0.25", mean < 0.25)
    }

    @Test
    fun structureHasBrightStreakAgainstDarkBase() {
        val samples = sample()
        val peak = samples.maxOf { it.max() }
        val floor = samples.minOf { it.min() }
        assertTrue("亮带峰值 $peak 要明显高于暗底 $floor", peak - floor > 0.30f)
    }

    /** 阳性对照：旧的 0.42+0.55 幅值会突破同一峰值上限。 */
    @Test
    fun oldAmplitudeWouldExceedBound() {
        val maxOld = 0.42f + 0.55f
        assertTrue("旧幅值 $maxOld 超过 0.62 上限", maxOld > 0.62f)
    }
}
