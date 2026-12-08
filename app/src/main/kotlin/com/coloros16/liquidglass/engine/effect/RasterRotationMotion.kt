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

    /** 原版 `RIEffectConfigure.updateRasterParams`：端角随图集帧数分档。 */
    fun endAngleFor(imageCount: Int): Float = when (imageCount) {
        2 -> 23f
        3 -> 38f
        4 -> 51f
        else -> DEFAULT_END_ANGLE
    }

    /** 弹簧长档阈值，同 `maxAngleMap`（2/3/4 张 → 15/20/30）。 */
    fun maxAngleFor(imageCount: Int): Float = when (imageCount) {
        2 -> 15f
        3 -> 20f
        4 -> 30f
        else -> 30f
    }

    /** 长档时长，同 `maxAngleDurationMap`（2/3/4 张 → 1.5/2/3 秒）。 */
    fun maxAngleDurationFor(imageCount: Int): Float = when (imageCount) {
        2 -> 1.5f
        3 -> 2f
        4 -> 3f
        else -> 3f
    }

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

    /**
     * 角度到图片索引进度：起步校准偏移、3° 死区、端角截断、负角度反向。
     *
     * [endAngleOverride] 非空时压过分档表，仅供特殊用例。
     */
    class AngleMapper(
        private val endAngleOverride: Float? = null,
        private val notResponseAngle: Float = NOT_RESPONSE_ANGLE,
        private val imageCount: Int = 2,
        private val offsetSamples: Int = 2,
    ) {
        private fun endAngleForCount(count: Int): Float =
            endAngleOverride ?: RasterRotationMotion.endAngleFor(count)
        private var offset = 0f
        private var captured = 0

        /** 灵敏度倍率：物理角度换算成进度后的放大倍数，1 = 原版。 */
        var gain: Float = 1f

        fun reset() {
            offset = 0f
            captured = 0
        }

        /** 返回有符号图片索引进度，负值表示反向；[count] 为图集帧数。 */
        fun progress(pitchDegrees: Float, count: Int = imageCount): Float =
            progressOfFixed(fixedAngle(pitchDegrees, count), count)

        /**
         * 取整、起步校准、死区与端角截断后的有符号角度。
         *
         * 原版 `T5/t.y` 在这一段之后接弹簧动画，再把中间角度除以每图角度。
         */
        fun fixedAngle(pitchDegrees: Float, count: Int = imageCount): Float {
            val endAngle = endAngleForCount(count)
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
            return if (delta < 0f) -clipped else clipped
        }

        /** 角度换图集进度：弹簧中间角度也走这里，故不再取整。 */
        fun progressOfFixed(fixedAngle: Float, count: Int = imageCount): Float {
            val frames = count.coerceAtLeast(2)
            val perImage = (endAngleForCount(count) - notResponseAngle) / (frames - 1).toFloat()
            val index = if (perImage >= 2f) fixedAngle / perImage else fixedAngle / 10f
            val limit = (frames - 1).toFloat()
            return (index * gain.coerceAtLeast(0f)).coerceIn(-limit, limit)
        }
    }

    /** shader 入参：A/B 混合中点、A 可见度、方向翻转。 */
    data class Progress(val mix: Float, val alpha: Float, val direction: Float)

    /** 图集进度换 shader 三参；[count] 为图集帧数，缺省按两张图。 */
    fun shaderProgress(index: Float, count: Int = 2): Progress {
        val frame = RasterGallery.frame(index, count)
        return Progress(frame.progressM, frame.progressA, frame.direction)
    }
}
