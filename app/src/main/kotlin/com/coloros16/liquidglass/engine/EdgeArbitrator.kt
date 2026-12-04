package com.coloros16.liquidglass.engine

/** 边沿裁决结果：接受起播、锁边忽略、反向接续、接力接管。 */
enum class EdgeAction { START, IGNORE, REVERSE, RELAY }

/** 一次裁决的输出：动作 + 新边起始进度 + 诊断原因。 */
data class EdgeDecision(
    val action: EdgeAction,
    val startT: Float,
    val reason: String,
) {
    val accepted: Boolean get() = action != EdgeAction.IGNORE
}

/**
 * 锁边与反转仲裁：系统会在一条边播放中补发相邻边，必须在此挡住覆写。
 *
 * 纯状态机，无 android 依赖；时间由调用方传入，便于单测。
 */
class EdgeArbitrator(
    private val debounceMs: Long = DEBOUNCE_MS,
    private val settleT: Float = SETTLE_T,
) {

    private var lastEdge: TransitionEdge? = null
    private var lastAtMs: Long = 0L

    /**
     * 裁决新到的边。
     *
     * - 同边 200ms 内重复上报：去重（一次解锁的两个系统触发点）。
     * - 反向边：从 1-t 平滑接续，速度不变。
     * - 同终点且当前边未收尾：忽略，防止 HOME→AOD 被 LOCK→AOD 覆写。
     * - 新边起点正是当前边终点：接力接管。
     */
    fun decide(
        active: TransitionEdge?,
        t: Float,
        playing: Boolean,
        next: TransitionEdge,
        nowMs: Long,
    ): EdgeDecision {
        val progress = t.coerceIn(0f, 1f)
        val last = lastEdge
        if (next == last && lastAtMs != 0L && nowMs - lastAtMs < debounceMs) {
            return EdgeDecision(EdgeAction.IGNORE, 0f, "debounce")
        }
        lastEdge = next
        lastAtMs = nowMs
        if (active == null || !playing) {
            return EdgeDecision(EdgeAction.START, 0f, "start")
        }
        if (next == reverseOf(active)) {
            return EdgeDecision(EdgeAction.REVERSE, 1f - progress, "reverse")
        }
        if (next == active) {
            return EdgeDecision(EdgeAction.IGNORE, 0f, "same-edge")
        }
        if (progress < settleT && next.to == active.to) {
            return EdgeDecision(EdgeAction.IGNORE, 0f, "same-dest")
        }
        if (next.from == active.to) {
            return EdgeDecision(EdgeAction.RELAY, 0f, "relay")
        }
        return EdgeDecision(EdgeAction.START, 0f, "cut")
    }

    /** 重置去重记忆（静止态或门控关闭时调用，避免下次同边被误去重）。 */
    fun reset() {
        lastEdge = null
        lastAtMs = 0L
    }

    companion object {
        /** 同边去重窗口：一次解锁的两个系统触发点相隔通常 < 100ms。 */
        const val DEBOUNCE_MS = 200L

        /** 边走到该进度后视为收尾，允许系统用相邻边纠偏。 */
        const val SETTLE_T = 0.95f

        /** 有向边的反向边。 */
        fun reverseOf(edge: TransitionEdge): TransitionEdge = when (edge) {
            TransitionEdge.AOD_TO_LOCK -> TransitionEdge.LOCK_TO_AOD
            TransitionEdge.LOCK_TO_AOD -> TransitionEdge.AOD_TO_LOCK
            TransitionEdge.LOCK_TO_HOME -> TransitionEdge.HOME_TO_LOCK
            TransitionEdge.HOME_TO_LOCK -> TransitionEdge.LOCK_TO_HOME
            TransitionEdge.AOD_TO_HOME -> TransitionEdge.HOME_TO_AOD
            TransitionEdge.HOME_TO_AOD -> TransitionEdge.AOD_TO_HOME
        }
    }
}
