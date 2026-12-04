package com.coloros16.liquidglass.engine.effect

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 光栅旋转驱动：陀螺仪角速度积分出俯仰角，换算成光栅 A/B 进度。
 *
 * 传感器读数由调用方注入，本类不依赖 Android。死区、最大角与取整口径同原版 RotationSensor。
 */
object RasterRotationMotion {

    const val DEFAULT_END_ANGLE = 51f
    const val NOT_RESPONSE_ANGLE = 3f

    /** 角速度积分：陀螺仪三轴按事件间隔累加成弧度。 */
    class Integrator {
        private var lastTimestampNanos = 0L
        private var hasBaseline = false
        private var accX = 0f
        private var accY = 0f
        private var accZ = 0f

        fun reset() {
            lastTimestampNanos = 0L
            hasBaseline = false
            accX = 0f
            accY = 0f
            accZ = 0f
        }

        /** 首帧只建立时间基准，返回 false。 */
        fun onGyro(values: FloatArray, timestampNanos: Long): Boolean {
            if (!hasBaseline) {
                hasBaseline = true
                lastTimestampNanos = timestampNanos
                return false
            }
            val dt = (timestampNanos - lastTimestampNanos) * 1e-9f
            lastTimestampNanos = timestampNanos
            accX += values[0] * dt
            accY += values[1] * dt
            accZ += values[2] * dt
            return true
        }

        fun rollDegrees(): Float = Math.toDegrees(accX.toDouble()).toFloat()

        /** 光栅取俯仰角（陀螺仪 Y 轴）。 */
        fun pitchDegrees(): Float = Math.toDegrees(accY.toDouble()).toFloat()

        fun yawDegrees(): Float = Math.toDegrees(accZ.toDouble()).toFloat()
    }

    /** 角度到图片索引进度：起步校准偏移、3° 死区、最大角截断、负角度反向。 */
    class AngleMapper(
        private val endAngle: Float = DEFAULT_END_ANGLE,
        private val notResponseAngle: Float = NOT_RESPONSE_ANGLE,
        private val imageCount: Int = 2,
        private val offsetSamples: Int = 2,
    ) {
        private var offset = 0f
        private var captured = 0

        /** 灵敏度倍率：物理角度换算成进度后的放大倍数，1 = 原版。 */
        var gain: Float = 1f

        fun reset() {
            offset = 0f
            captured = 0
        }

        /** 返回有符号图片索引进度，负值表示反向。 */
        fun progress(pitchDegrees: Float): Float {
            val angle = pitchDegrees.roundToInt().toFloat()
            if (captured < offsetSamples) {
                captured++
                offset = angle
            }
            val delta = angle - offset
            val magnitude = abs(delta)
            val clipped = when {
                magnitude <= notResponseAngle -> 0f
                magnitude > endAngle -> endAngle - notResponseAngle
                else -> magnitude - notResponseAngle
            }
            val signed = if (delta < 0f) -clipped else clipped
            val perImage = (endAngle - notResponseAngle) / (imageCount - 1).coerceAtLeast(1)
            val index = if (perImage >= 2f) signed / perImage else signed / 10f
            return (index * gain.coerceAtLeast(0f)).coerceIn(-1f, 1f)
        }
    }

    /** shader 入参：A/B 混合中点、A 可见度、方向翻转。 */
    data class Progress(val mix: Float, val alpha: Float, val direction: Float)

    fun shaderProgress(index: Float): Progress {
        val p = index.coerceIn(-0.9999f, 0.9999f)
        return Progress(
            mix = if (p <= 0f) p + 1f else p,
            alpha = abs(p),
            direction = if (p < 0f) 1f else 0f,
        )
    }
}
