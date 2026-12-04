package com.coloros16.liquidglass.engine

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * 胶囊晃动求值（纯 JVM）：欠阻尼弹簧横向偏移（参考 k=1200 ζ=0.18 真值），
 * 里程碑/高优先更新触发，振幅随时间指数衰减，收敛后归零。
 */
class SeedlingShake(
    val stiffness: Float = 1200f,
    val dampingRatio: Float = 0.18f,
    val initialPx: Float = 16f,
) {
    private val omega = sqrt(stiffness.toDouble())
    private val zeta = dampingRatio.toDouble()
    private val omegaD = omega * sqrt(1.0 - zeta * zeta)

    /** 触发后 elapsedMs 的横向偏移 px；衰减到 <0.35px 视为收敛返回 0。 */
    fun offsetAt(elapsedMs: Long): Float {
        if (elapsedMs < 0) return 0f
        val t = elapsedMs / 1000.0
        val envelope = initialPx * exp(-zeta * omega * t)
        if (envelope < 0.35) return 0.0f
        return (envelope * cos(omegaD * t)).toFloat()
    }

    fun settled(elapsedMs: Long): Boolean = offsetAt(elapsedMs) == 0f && elapsedMs > 0
}

/**
 * 大卡入场/按压变换（纯 JVM）：t=入场完成度 0→1，scale 0.96→1、drop 4dp→0；
 * morphU 0 与 1 两端无变换、中段连续平滑微沉；按压 scale 0.9~1.0 真值 clamp。
 */
object SeedlingCardTransform {

    /** morphU→入场完成度：0 与 1 两端均为 1，中段平滑微沉再回正，全区间连续无阶跃。 */
    fun enterProgress(morphU: Float): Float {
        val u = morphU.coerceIn(0f, 1f)
        return 1f - 4f * u * (1f - u)
    }

    fun enterScale(t: Float, enterScaleStart: Float = 0.96f): Float {
        val u = t.coerceIn(0f, 1f)
        return enterScaleStart + (1f - enterScaleStart) * u
    }

    fun enterDropPx(t: Float, dropDp: Float, density: Float): Float {
        val u = t.coerceIn(0f, 1f)
        return dropDp * density * (1f - u)
    }

    fun pressScale(pressed: Boolean, pressScale: Float = 0.96f): Float =
        if (pressed) pressScale.coerceIn(0.9f, 1.0f) else 1f

    fun pressScaleAt(from: Float, target: Float, elapsedMs: Long): Float {
        val duration = if (target < from) 95f else 165f
        val t = (elapsedMs / duration).coerceIn(0f, 1f)
        val eased = t * t * (3f - 2f * t)
        return from + (target - from) * eased
    }
}
