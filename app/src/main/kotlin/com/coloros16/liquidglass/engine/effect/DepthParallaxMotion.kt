package com.coloros16.liquidglass.engine.effect

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 3D 景深视差：主体层相对壁纸的位移与缩放，纯 JVM。
 *
 * 传感器读数由调用方注入：陀螺仪角速度积分成姿态角（首帧校准、角度截断），
 * 按压拖动直接给归一化姿态增量。姿态送临界阻尼弹簧，输出按屏宽/屏高归一化的位移与缩放。
 */
class DepthParallaxMotion(
    private val shiftFraction: Float = 0.045f,
    private val scaleAmount: Float = 0.06f,
    private val endAngleDegrees: Float = 18f,
    private val durationSec: Float = 0.42f,
    private val changeThresholdDegrees: Float = 0.3f,
    private val calibrationSamples: Int = 2,
) {

    /** 一帧视差：位移按屏宽/屏高归一化，缩放以 1 为基准（只放大不缩小）。 */
    data class Pose(val dx: Float, val dy: Float, val scale: Float)

    private var lastTimestampNanos = 0L
    private var hasBaseline = false

    private var rollDegrees = 0f
    private var pitchDegrees = 0f
    private var calibrated = false
    private var calibrationCount = 0
    private var rollOffset = 0f
    private var pitchOffset = 0f
    private var acceptedX = 0f
    private var acceptedY = 0f

    private var springX = 0f
    private var springY = 0f
    private var velocityX = 0f
    private var velocityY = 0f
    private var targetX = 0f
    private var targetY = 0f
    private var dragging = false

    /** 弹簧仍在动：调用方据此续帧，静止后停掉帧回调。 */
    val moving: Boolean
        get() = abs(springX - targetX) > EPS || abs(springY - targetY) > EPS ||
            abs(velocityX) > EPS || abs(velocityY) > EPS

    private val stiffness: Float
        get() {
            val omega = (2.0 * Math.PI / (Math.log(2.0) * durationSec.toDouble().coerceAtLeast(0.01))).toFloat()
            return omega * omega
        }

    fun reset() {
        lastTimestampNanos = 0L
        hasBaseline = false
        rollDegrees = 0f
        pitchDegrees = 0f
        calibrated = false
        calibrationCount = 0
        rollOffset = 0f
        pitchOffset = 0f
        acceptedX = 0f
        acceptedY = 0f
        springX = 0f
        springY = 0f
        velocityX = 0f
        velocityY = 0f
        targetX = 0f
        targetY = 0f
        dragging = false
    }

    /**
     * 喂入一条陀螺仪事件（rad/s）。
     *
     * 返回 true 表示视差已变化或在回弹，需要重绘；首帧只建立时间基准。
     * Y 轴转角给横向位移、X 轴转角给纵向位移，方向取反向（手机右倾主体左移）。
     */
    fun onGyro(values: FloatArray, timestampNanos: Long): Boolean {
        if (values.size < 2) return false
        if (!hasBaseline) {
            hasBaseline = true
            lastTimestampNanos = timestampNanos
            return false
        }
        val dt = (timestampNanos - lastTimestampNanos) * 1e-9f
        lastTimestampNanos = timestampNanos
        if (dt <= 0f || dt > 0.2f) return false

        rollDegrees += Math.toDegrees((values[0] * dt).toDouble()).toFloat()
        pitchDegrees += Math.toDegrees((values[1] * dt).toDouble()).toFloat()

        if (!calibrated) {
            calibrationCount++
            if (calibrationCount >= calibrationSamples) {
                rollOffset = rollDegrees
                pitchOffset = pitchDegrees
                calibrated = true
            }
            return false
        }

        val threshold = changeThresholdDegrees / endAngleDegrees
        if (!dragging) {
            val nextX = (-(pitchDegrees - pitchOffset) / endAngleDegrees).coerceIn(-1f, 1f)
            val nextY = ((rollDegrees - rollOffset) / endAngleDegrees).coerceIn(-1f, 1f)
            val retarget = abs(nextX - acceptedX) > threshold || abs(nextY - acceptedY) > threshold
            if (retarget) {
                acceptedX = nextX
                acceptedY = nextY
                targetX = nextX
                targetY = nextY
            }
        }
        step(dt)
        return moving
    }

    /**
     * 按压拖动：参数是归一化姿态增量（±1 对应最大视差），跟手直接写当前位置。
     *
     * 拖动期间不接受陀螺仪目标，抬手后由 [endDrag] 交回弹簧回中。
     */
    fun dragBy(dx: Float, dy: Float) {
        dragging = true
        springX = (springX + dx).coerceIn(-1f, 1f)
        springY = (springY + dy).coerceIn(-1f, 1f)
        targetX = springX
        targetY = springY
        velocityX = 0f
        velocityY = 0f
    }

    /** 抬手：目标归零，弹簧把视差拉回中心。 */
    fun endDrag() {
        if (!dragging) return
        dragging = false
        acceptedX = 0f
        acceptedY = 0f
        targetX = 0f
        targetY = 0f
    }

    /** 推进弹簧；返回是否仍在动。调用方在陀螺仪事件之间补帧时用。 */
    fun step(dtSec: Float): Boolean {
        val dt = dtSec.coerceIn(0f, 0.05f)
        if (dt <= 0f) return moving
        val k = stiffness
        val damping = 2f * sqrt(k)
        val steps = if (dt > 0.008f) 4 else 1
        val sub = dt / steps
        repeat(steps) {
            val ax = k * (targetX - springX) - damping * velocityX
            val ay = k * (targetY - springY) - damping * velocityY
            velocityX += ax * sub
            velocityY += ay * sub
            springX += velocityX * sub
            springY += velocityY * sub
        }
        if (abs(velocityX) < EPS) velocityX = 0f
        if (abs(velocityY) < EPS) velocityY = 0f
        return moving
    }

    fun pose(): Pose {
        val norm = min(1f, sqrt(springX * springX + springY * springY))
        return Pose(
            dx = springX * shiftFraction,
            dy = springY * shiftFraction,
            scale = 1f + scaleAmount * norm,
        )
    }

    private companion object {
        private const val EPS = 0.01f
    }
}
