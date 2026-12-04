package com.coloros16.liquidglass.engine.effect

import kotlin.math.exp

/**
 * 液态触摸涟漪：最多 5 个槽位，按下后强度按弹簧升起，再按 5 秒弹簧落回。
 *
 * 参数取原版：半径 0.3（屏幕高度基准）、峰值 0.4、升起刚度 10000 临界阻尼、
 * 回落 5 秒阻尼比 1。临界阻尼弹簧用解析解推进，帧长再大也不会发散。
 * 纯 JVM（零 android.*），预览与 hook 共用。
 */
class TapRipple {

    private class Slot {
        var u = 0f
        var v = 0f
        var elapsed = 0f
        var falling = false
        var active = false
        var strength = 0f
    }

    private val slots = Array(MAX_TAPS) { Slot() }
    private var cursor = 0

    /** 落下一次触摸：占用下一槽位，槽满轮转覆盖最旧的一个。 */
    fun tap(u: Float, v: Float) {
        val slot = slots[cursor]
        cursor = (cursor + 1) % MAX_TAPS
        slot.u = u.coerceIn(0f, 1f)
        slot.v = v.coerceIn(0f, 1f)
        slot.elapsed = 0f
        slot.falling = false
        slot.active = true
        slot.strength = 0f
    }

    fun reset() {
        for (slot in slots) {
            slot.elapsed = 0f
            slot.falling = false
            slot.active = false
            slot.strength = 0f
        }
        cursor = 0
    }

    /** 推进 dt 秒：升起段到点后从当前值按回落弹簧衰减。 */
    fun step(dt: Float) {
        if (dt <= 0f) return
        for (slot in slots) {
            if (!slot.active) continue
            slot.elapsed += dt
            if (!slot.falling && slot.elapsed >= RISE_SETTLE) {
                slot.falling = true
                slot.elapsed -= RISE_SETTLE
            }
            slot.strength = if (slot.falling) {
                MAX_STRENGTH * fall(slot.elapsed)
            } else {
                MAX_STRENGTH * rise(slot.elapsed)
            }
            if (slot.falling && slot.strength <= MIN_VISIBLE) {
                slot.strength = 0f
                slot.active = false
            }
        }
    }

    /** 当前仍有效的涟漪，供渲染合成参数使用。 */
    fun taps(): List<LiquidEffectMath.Tap> {
        var count = 0
        for (slot in slots) if (slot.active) count++
        if (count == 0) return emptyList()
        val out = ArrayList<LiquidEffectMath.Tap>(count)
        for (slot in slots) {
            if (slot.active) out.add(LiquidEffectMath.Tap(slot.u, slot.v, TAP_RADIUS, slot.strength))
        }
        return out
    }

    fun activeCount(): Int {
        var count = 0
        for (slot in slots) if (slot.active) count++
        return count
    }

    /** 最强槽位强度，用于判断是否还在动（决定是否继续帧回调）。 */
    fun maxStrength(): Float {
        var max = 0f
        for (slot in slots) if (slot.active && slot.strength > max) max = slot.strength
        return max
    }

    companion object {
        const val MAX_TAPS = 5
        const val TAP_RADIUS = 0.3f
        const val MAX_STRENGTH = 0.4f
        const val RISE_OMEGA = 100f
        const val FALL_OMEGA = 1.813f
        const val MIN_VISIBLE = 0.002f
        /** 升起段收敛时间：ωt≈7.6 时与峰值差约 0.4%。 */
        const val RISE_SETTLE = 0.076f

        private fun rise(t: Float): Float {
            val w = t * RISE_OMEGA
            return 1f - (1f + w) * exp(-w)
        }

        private fun fall(t: Float): Float {
            val w = t * FALL_OMEGA
            return (1f + w) * exp(-w)
        }
    }
}
