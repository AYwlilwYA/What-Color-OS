package com.coloros16.liquidglass.engine

/**
 * 布尔取色的翻转守卫：原始判定必须连续两次一致、且相隔达到 [minHoldMs] 才允许翻转，
 * 单帧异常（转场中间帧、抓屏抓到上一屏）不会把颜色翻过去。
 */
class FlipGuard(private val minHoldMs: Long = 350L) {

    private var stable: Boolean? = null
    private var candidate: Boolean? = null
    private var candidateSince = 0L

    /** 返回稳定后的判定；[seed] 仅在没有历史时用于初始化。 */
    fun decide(raw: Boolean, nowMs: Long, seed: Boolean? = null): Boolean {
        val s = stable ?: (seed ?: raw).also { stable = it }
        if (raw == s) {
            candidate = null
            return s
        }
        if (candidate != raw) {
            candidate = raw
            candidateSince = nowMs
            return s
        }
        if (nowMs - candidateSince >= minHoldMs) {
            stable = raw
            candidate = null
            return raw
        }
        return s
    }

    /**
     * 远离阈值时直接定死：此时不存在「边界抖动」，继续沿用旧判定只会把明显错误的颜色多留几百毫秒
     *（实测同一个文字同亮度值先后被判成白字与黑字，来回闪）。
     */
    fun force(value: Boolean) {
        stable = value
        candidate = null
        candidateSince = 0L
    }

    /** 已稳定的判定；从未判定过返回 null。 */
    fun stable(): Boolean? = stable

    fun reset() {
        stable = null
        candidate = null
        candidateSince = 0L
    }
}
