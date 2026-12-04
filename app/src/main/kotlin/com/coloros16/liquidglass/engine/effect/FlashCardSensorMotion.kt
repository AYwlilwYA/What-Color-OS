package com.coloros16.liquidglass.engine.effect

import kotlin.math.abs

/**
 * 闪卡粒子随手机姿态闪烁：陀螺仪角速度积分成姿态角，经首帧校准与角度截断后送临界阻尼弹簧。
 *
 * 传感器读数由调用方注入，本类不依赖 Android。口径同原版 RotationSensor 与粒子渲染器：
 * 每帧角度增量夹在 ±51°，姿态变化小于 0.3° 不更新目标（原版静止闸门，抑制陀螺零漂），
 * 弹簧阻尼比 1.0、刚度 (2π/(ln2*duration))²，输出量除以 51 后作为着色器的 uSensorX/uSensorY。
 */
class FlashCardSensorMotion(
    private val endAngle: Float = 51f,
    private val durationSec: Float = 0.5f,
    private val calibrationSamples: Int = 2,
    private val changeThresholdDegrees: Float = 0.3f,
) {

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

    val sensorX: Float get() = (springX / endAngle).coerceIn(-1f, 1f)
    val sensorY: Float get() = (springY / endAngle).coerceIn(-1f, 1f)

    /** 弹簧刚度：原版由动画时长换算自然角频率后平方。 */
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
    }

    /**
     * 喂入一条陀螺仪事件（rad/s）。
     *
     * 返回 true 表示姿态量已更新；首帧只建立时间基准与校准基准，返回 false。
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

        val deltaX = (rollDegrees - rollOffset).coerceIn(-endAngle, endAngle)
        val deltaY = (pitchDegrees - pitchOffset).coerceIn(-endAngle, endAngle)

        val retarget = abs(deltaX - acceptedX) > changeThresholdDegrees ||
            abs(deltaY - acceptedY) > changeThresholdDegrees
        if (retarget) {
            acceptedX = deltaX
            acceptedY = deltaY
            targetX = deltaX
            targetY = deltaY
        }
        stepSpring(dt)
        return retarget || springMoving()
    }

    /** 弹簧尚未落到目标：仍需继续出帧。 */
    private fun springMoving(): Boolean =
        abs(springX - targetX) > 0.01f || abs(springY - targetY) > 0.01f ||
            abs(velocityX) > 0.01f || abs(velocityY) > 0.01f

    /** 弹簧目标归零（传感器暂停/效果消失时用），不立即清零当前位移。 */
    fun relax() {
        targetX = 0f
        targetY = 0f
    }

    /** 临界阻尼弹簧半隐式积分；大步长时拆小步，避免刚度高时发散。 */
    private fun stepSpring(dt: Float) {
        val k = stiffness
        val damping = 2f * kotlin.math.sqrt(k)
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
        if (abs(velocityX) < 0.01f) velocityX = 0f
        if (abs(velocityY) < 0.01f) velocityY = 0f
    }
}
