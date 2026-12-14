package com.coloros16.liquidglass.plugin

import kotlin.math.PI
import kotlin.math.cos

/** 800 ms 一轮，波峰每 200 ms 向右移动一格。无需麦克风和额外计时器。 */
internal object TravelingWave : WaveformPlugin {
    const val id = "wco.traveling_wave"

    override fun amplitude(bar: Int, seconds: Double): Float {
        val pulse = 0.5 + 0.5 * cos(2 * PI * (seconds / 0.8 - bar / 4.0))
        return (0.25 + 0.75 * pulse * pulse).toFloat()
    }
}
