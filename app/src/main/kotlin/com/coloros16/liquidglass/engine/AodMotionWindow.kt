package com.coloros16.liquidglass.engine

/**
 * 息屏动态的起播窗口：进入息屏后速度从满速线性降到零，窗口结束后不再推进。
 *
 * 纯 JVM、不持时钟：调用方传入「距进入息屏的毫秒数」，未进入时传 0 视为满速。
 */
object AodMotionWindow {

    /** 窗口总长（毫秒）。 */
    const val DURATION_MS = 3000L

    /** 当前速度倍率 0..1：窗口内线性递减，窗口后恒 0。 */
    fun speed(elapsedMs: Long): Float {
        val e = elapsedMs.coerceAtLeast(0L)
        if (e >= DURATION_MS) return 0f
        return 1f - e / DURATION_MS.toFloat()
    }

    /** 窗口是否仍在推进。 */
    fun running(elapsedMs: Long): Boolean = elapsedMs < DURATION_MS
}
