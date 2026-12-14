package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SeedlingWaveform
import com.coloros16.liquidglass.plugin.*
import org.junit.Assert.*
import org.junit.Test

class WaveformPluginTest {
    private val registry = WaveformPlugins.registry

    @Test fun missingAndDisabledUseOriginal() {
        for (key in listOf(null, "", "removed", "stock")) {
            val plugin = registry.resolve(key).implementation
            for (bar in 0..3) for (n in 0..100) {
                val t = n / 12.0
                assertEquals(SeedlingWaveform.amplitude(bar, t), plugin.amplitude(bar, t), 0f)
            }
        }
    }

    @Test fun movingPeakAndPeriod() {
        val wave = registry.resolve("wco.traveling_wave").implementation
        for (bar in 0..3) {
            assertEquals(1f, wave.amplitude(bar, bar * 0.2), 1e-5f)
            for (i in 0..100) {
                val t = i / 100.0
                val value = wave.amplitude(bar, t)
                assertTrue(value in 0.25f..1f)
                assertEquals(value, wave.amplitude(bar, t + 0.8), 1e-5f)
            }
        }
    }

    @Test fun brokenSamples() {
        val expected = SeedlingWaveform.amplitude(1, 2.0)
        assertEquals(expected, WaveformPlugins.guarded { _, _ -> error("bad") }.amplitude(1, 2.0), 0f)
        for (v in listOf(Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(expected, WaveformPlugins.guarded { _, _ -> v }.amplitude(1, 2.0), 0f)
        }
        assertEquals(1f, WaveformPlugins.guarded { _, _ -> 2f }.amplitude(1, 2.0), 0f)
        assertEquals(0f, WaveformPlugins.guarded { _, _ -> -1f }.amplitude(1, 2.0), 0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateIdRejected() {
        PluginRegistry(registry.default, registry.default)
    }
}
