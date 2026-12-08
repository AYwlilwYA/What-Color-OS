package com.coloros16.liquidglass.engine.effect

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * 光栅角度弹簧：传感器角度先经弹簧再换算图集进度。
 *
 * 参数取原版 `RIEffectConfigure`：`springDuration` 1s、`springBounce` 0（阻尼比 1）；
 * 跳变达 `maxAngle` 时改用 `maxAngleDuration`，两值随图集帧数分档（2/3/4 张 → 15°/1.5s、
 * 20°/2s、30°/3s，见 `RasterRotationMotion.maxAngleFor`）。自然频率按原版
 * `com.bumptech.glide.c.h(duration, ratio)` 取，临界阻尼 2π/(ln2·duration)。
 */
class RasterAngleSpring(
    private val springDurationSec: Float = DEFAULT_SPRING_DURATION_SEC,
    private var maxAngle: Float = DEFAULT_MAX_ANGLE,
    private var maxAngleDurationSec: Float = DEFAULT_MAX_ANGLE_DURATION_SEC,
    private val bounce: Float = DEFAULT_BOUNCE,
) {

    private var target = 0f
    private var position = 0f
    private var velocity = 0f
    private var omega = naturalFrequency(springDurationSec, dampingRatio())
    private var running = false

    val current: Float get() = position

    val isRunning: Boolean get() = running

    /** 收敛判据：位移与速度同时低于阈值。 */
    val settled: Boolean get() = !running

    fun reset(angle: Float = 0f) {
        target = angle
        position = angle
        velocity = 0f
        running = false
        omega = naturalFrequency(springDurationSec, dampingRatio())
    }

    /** 按图集帧数切长档阈值；原版 `updateRasterParams` 随图集数重设。 */
    fun setRange(maxAngle: Float, maxAngleDurationSec: Float) {
        this.maxAngle = maxAngle
        this.maxAngleDurationSec = maxAngleDurationSec
    }

    /** 设置新目标角；目标与上次相同时不动，返回是否启动。 */
    fun setTarget(next: Float): Boolean {
        if (next == target) return false
        val delta = next - position
        target = next
        omega = naturalFrequency(durationFor(delta), dampingRatio())
        running = true
        return true
    }

    /** 按跳变量选时长：达到 maxAngle 用长档，否则用默认档。 */
    fun durationFor(delta: Float): Float =
        if (abs(delta) >= maxAngle) maxAngleDurationSec else springDurationSec

    /** 阻尼比：原版 `1/(bounce+1)`，bounce 0 即临界阻尼。 */
    fun dampingRatio(): Float = 1f / (bounce + 1f)

    /** 推进 dt 秒，返回新的角度；解析解推进，与帧率无关。 */
    fun step(dtSec: Float): Float {
        if (!running) return position
        val dt = dtSec.coerceIn(0f, MAX_STEP_SEC)
        if (dt <= 0f) return position
        val ratio = dampingRatio()
        val a = position - target
        val b = velocity
        val w = omega
        when {
            ratio < 1f - EPS_RATIO -> {
                val wd = w * sqrt(1f - ratio * ratio)
                val decay = exp(-ratio * w * dt)
                val cos = kotlin.math.cos(wd * dt)
                val sin = kotlin.math.sin(wd * dt)
                val c = (b + ratio * w * a) / wd
                position = target + decay * (a * cos + c * sin)
                velocity = decay * ((-ratio * w * a + wd * c) * cos + (-ratio * w * c - wd * a) * sin)
            }
            ratio > 1f + EPS_RATIO -> {
                val root = w * sqrt(ratio * ratio - 1f)
                val r1 = -ratio * w + root
                val r2 = -ratio * w - root
                val c1 = (b - r2 * a) / (r1 - r2)
                val c2 = a - c1
                val e1 = exp(r1 * dt)
                val e2 = exp(r2 * dt)
                position = target + c1 * e1 + c2 * e2
                velocity = c1 * r1 * e1 + c2 * r2 * e2
            }
            else -> {
                val decay = exp(-w * dt)
                val bt = b + w * a
                position = target + (a + bt * dt) * decay
                velocity = (bt - w * (a + bt * dt)) * decay
            }
        }
        if (abs(target - position) < SETTLE_ANGLE && abs(velocity) < SETTLE_VELOCITY) {
            position = target
            velocity = 0f
            running = false
        }
        return position
    }

    companion object {

        const val DEFAULT_SPRING_DURATION_SEC = 1f

        const val DEFAULT_MAX_ANGLE = 30f

        const val DEFAULT_MAX_ANGLE_DURATION_SEC = 3f

        const val DEFAULT_BOUNCE = 0f

        /** 单帧最大推进时长：掉帧时不让解析解一步跨完。 */
        private const val MAX_STEP_SEC = 0.05f

        private const val SETTLE_ANGLE = 0.01f

        private const val SETTLE_VELOCITY = 0.1f

        private const val EPS_RATIO = 1e-4f

        /** 原版自然频率：临界及以上 2π/(ln2·duration)，欠阻尼走对数式。 */
        fun naturalFrequency(durationSec: Float, ratio: Float): Float {
            val duration = durationSec.coerceAtLeast(1e-3f)
            if (ratio >= 1f) return (2.0 * Math.PI / (ln(2.0) * duration)).toFloat()
            val denom = sqrt(1f - ratio * ratio) * 0.001f
            return (ln(ratio / denom) / (ratio * duration)).toFloat()
        }
    }
}
