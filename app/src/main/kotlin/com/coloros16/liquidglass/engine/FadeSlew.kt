package com.coloros16.liquidglass.engine

/**
 * 显示 alpha 追赶：进度泵跳过淡出窗口时，按真实帧间隔把已显示的 alpha 逐步推向目标，
 * 让平台每帧都能画出中间级，而不是一帧从满不透明跳到零。
 *
 * 只做向下追赶；目标变大（进度回退或换边）立即取目标，避免回退时反向拖尾。
 */
object FadeSlew {

    /** 追赶窗口，与退出淡出窗等长。 */
    const val CATCH_UP_MS = 84f

    /** 单帧间隔上限：卡顿后不一步跨完。 */
    const val MAX_STEP_MS = 64f

    fun step(
        displayed: Float,
        target: Float,
        dtMs: Float,
        windowMs: Float = CATCH_UP_MS,
    ): Float {
        if (target >= displayed) return target
        val ms = dtMs.coerceIn(0f, MAX_STEP_MS)
        val span = windowMs.coerceAtLeast(1f)
        val next = displayed - ms / span
        return if (next <= target) target else next
    }
}
