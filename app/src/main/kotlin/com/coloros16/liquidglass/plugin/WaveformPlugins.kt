package com.coloros16.liquidglass.plugin

import com.coloros16.liquidglass.engine.SeedlingWaveform
import com.coloros16.liquidglass.plugin.PluginRegistry.Entry

/** 只在播放时调用。bar 为 0..3，返回 0..1，低于 0.5 绘制圆点。 */
internal fun interface WaveformPlugin {
    fun amplitude(bar: Int, seconds: Double): Float
}

internal object WaveformPlugins {
    const val DEFAULT_ID = "stock"
    val registry = PluginRegistry(
        Entry(DEFAULT_ID, "原生波形", WaveformPlugin(SeedlingWaveform::amplitude)),
        Entry(TravelingWave.id, "逐浪 · 示例插件", guarded(TravelingWave)),
    )

    // 只在注册时包装一次。插件输出异常时仅回退当前采样，不影响宿主动画。
    internal fun guarded(plugin: WaveformPlugin) = WaveformPlugin { bar, seconds ->
        val value = try {
            plugin.amplitude(bar, seconds)
        } catch (_: Exception) {
            Float.NaN
        }
        if (value.isFinite()) value.coerceIn(0f, 1f) else SeedlingWaveform.amplitude(bar, seconds)
    }
}
