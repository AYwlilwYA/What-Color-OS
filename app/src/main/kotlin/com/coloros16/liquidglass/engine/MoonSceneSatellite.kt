package com.coloros16.liquidglass.engine

import kotlin.random.Random

/**
 * 月球场景卫星的三态位姿求值：相对月球球心的偏移、朝向欧拉角、缩放与可见性。
 *
 * 三态过渡都是「起点 → 关键帧 → 终点」两段式，每段独立弹簧曲线；
 * 锁屏落点属于飞入档且命中概率时才出现卫星。纯 JVM，不依赖 Android。
 */
object MoonSceneSatellite {

    /** 各态两段过渡时长（毫秒）。 */
    const val AOD_FIRST_MS = 400L
    const val AOD_SECOND_MS = 1100L
    const val LOCK_FIRST_MS = 100L
    const val LOCK_SECOND_MS = 1400L
    const val HOME_FIRST_MS = 600L
    const val HOME_SECOND_MS = 600L

    /** 关键帧与终值缩放。 */
    const val KEY_SCALE = 0.2f
    const val MAX_SCALE = 1f
    const val MIN_SCALE = 0.1f

    /** 锁屏落点随机偏移的半幅（每轴）。 */
    const val OFFSET_JITTER = 0.05f

    /** 锁屏飞入档的命中概率分母：真机为三分之一。 */
    const val LOCK_FLY_CHANCE = 3

    val LOCK_KEY_POS = floatArrayOf(1.016f, -1.087f, 0.234f)
    val LOCK_KEY_EULER = floatArrayOf(-0.087f, -215.65f, 41.955f)
    val LOCK_END_POS = floatArrayOf(0.8f, -0.74f, -1.01f)
    val LOCK_END_EULER = floatArrayOf(-27.911f, -144.944f, 39.12f)
    val AOD_POS = floatArrayOf(0.55f, 0.76f, 1.747f)
    val AOD_EULER = floatArrayOf(4.921f, -228.37f, 42.465f)

    /** 卫星网格半尺寸（世界单位，缩放 1 时）：长轴沿 Z。 */
    const val HALF_X = 3.144f
    const val HALF_Y = 1.607f
    const val HALF_Z = 10.566f

    /** 锁屏稳定期自转：每程 3000 毫秒摆动 10 度，到边界折返。 */
    const val ROT_MS = 3000L
    const val ROT_DEG = 10f
    const val ROT_MIN_Z = 39.12f
    const val ROT_MAX_Z = 77.702f

    /** 落点下标是否属于飞入档：锁屏表两端的两组。 */
    fun fliesOnLock(index: Int): Boolean = index in 0..4 || index in 10..14

    /** 锁屏飞入判定：落点在飞入档且按概率命中。 */
    fun fliesOnLock(index: Int, random: Random): Boolean =
        fliesOnLock(index) && random.nextInt(LOCK_FLY_CHANCE) == 0

    /** 一组卫星位姿：位置为相对月球球心的偏移，欧拉角单位度。 */
    class Pose {
        val pos = FloatArray(3)
        val euler = FloatArray(3)
        var scale = MIN_SCALE
        var visible = false

        fun copyFrom(o: Pose) {
            pos[0] = o.pos[0]; pos[1] = o.pos[1]; pos[2] = o.pos[2]
            euler[0] = o.euler[0]; euler[1] = o.euler[1]; euler[2] = o.euler[2]
            scale = o.scale
            visible = o.visible
        }
    }

    /** 朝向插值方式：锁屏与息屏逐段插值，桌面保持进入时的朝向。 */
    enum class EulerMode { INTERPOLATE, HOLD }

    /**
     * 一段两段式过渡：起点由调用方传入，关键帧与终点固定。
     *
     * [revealSecond] 为真时第二段开始可见；[hideAtEnd] 为真时结束后隐藏。
     */
    class Transition(
        private val keyPos: FloatArray,
        private val keyEuler: FloatArray,
        private val keyScale: Float,
        private val endPos: FloatArray,
        private val endEuler: FloatArray,
        private val endScale: Float,
        private val firstMs: Long,
        private val secondMs: Long,
        private val eulerMode: EulerMode,
        private val revealSecond: Boolean,
        private val hideAtEnd: Boolean,
    ) {
        val durationMs: Long = firstMs + secondMs

        /** 按已过时长采样，返回是否已到终点。 */
        fun sample(start: Pose, elapsedMs: Long, out: Pose): Boolean {
            if (elapsedMs >= durationMs) {
                copy3(endPos, out.pos)
                when (eulerMode) {
                    EulerMode.INTERPOLATE -> copy3(endEuler, out.euler)
                    EulerMode.HOLD -> copy3(start.euler, out.euler)
                }
                out.scale = endScale
                out.visible = if (hideAtEnd) false else true
                return true
            }
            if (elapsedMs < firstMs) {
                val f = MoonSceneLanding.springFraction(elapsedMs.toFloat() / firstMs)
                lerp3(start.pos, keyPos, f, out.pos)
                copy3(start.euler, out.euler)
                out.scale = start.scale + (keyScale - start.scale) * f
                out.visible = if (revealSecond) false else start.visible
                return false
            }
            val f = MoonSceneLanding.springFraction((elapsedMs - firstMs).toFloat() / secondMs)
            lerp3(keyPos, endPos, f, out.pos)
            when (eulerMode) {
                EulerMode.INTERPOLATE -> MoonSceneLanding.lerpEuler(keyEuler, endEuler, f, out.euler)
                EulerMode.HOLD -> copy3(start.euler, out.euler)
            }
            out.scale = keyScale + (endScale - keyScale) * f
            out.visible = revealSecond || start.visible
            return false
        }
    }

    /** 息屏转场：从当前位置经关键帧落到月球右上前方。 */
    fun aodTransition(): Transition = Transition(
        LOCK_KEY_POS, LOCK_KEY_EULER, KEY_SCALE,
        AOD_POS, AOD_EULER, MIN_SCALE,
        AOD_FIRST_MS, AOD_SECOND_MS,
        EulerMode.INTERPOLATE, revealSecond = true, hideAtEnd = false,
    )

    /** 锁屏飞入：经关键帧放大掠到镜头前。 */
    fun lockTransition(): Transition = Transition(
        LOCK_KEY_POS, LOCK_KEY_EULER, KEY_SCALE,
        LOCK_END_POS, LOCK_END_EULER, MAX_SCALE,
        LOCK_FIRST_MS, LOCK_SECOND_MS,
        EulerMode.INTERPOLATE, revealSecond = true, hideAtEnd = false,
    )

    /** 桌面飞离：只动位置与缩放，朝向保持进入时的值，结束后隐藏。 */
    fun homeTransition(): Transition = Transition(
        LOCK_KEY_POS, LOCK_KEY_EULER, KEY_SCALE,
        AOD_POS, AOD_EULER, MIN_SCALE,
        HOME_FIRST_MS, HOME_SECOND_MS,
        EulerMode.HOLD, revealSecond = false, hideAtEnd = true,
    )

    private fun lerp3(from: FloatArray, to: FloatArray, t: Float, out: FloatArray) {
        out[0] = from[0] + (to[0] - from[0]) * t
        out[1] = from[1] + (to[1] - from[1]) * t
        out[2] = from[2] + (to[2] - from[2]) * t
    }

    private fun copy3(src: FloatArray, dst: FloatArray) {
        dst[0] = src[0]
        dst[1] = src[1]
        dst[2] = src[2]
    }
}
