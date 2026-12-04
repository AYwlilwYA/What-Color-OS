package com.coloros16.liquidglass.engine

/**
 * 新通知点亮息屏的显示窗口：从首次通知起计时，最长 30 秒，期间再来通知只延长不超顶。
 *
 * 纯 JVM、不持时钟：调用方传入单调毫秒，到点由调用方收回并 [cancel]。
 */
class AodPulseWindow {

    private var startedMs = 0L
    private var deadlineMs = 0L

    /** 记一次通知：首次要求屏幕确实黑（[dark]），窗口内再通知只延长；返回是否应当点亮。 */
    fun begin(nowMs: Long, dark: Boolean, seconds: Int): Boolean {
        if (deadlineMs == 0L) {
            if (!dark) return false
            startedMs = nowMs
        }
        deadlineMs = minOf(startedMs + MAX_WINDOW_MS, nowMs + seconds(seconds) * 1000L)
        return true
    }

    /** 窗口是否已开启（到点后仍为 true，直到 [cancel]）。 */
    fun active(): Boolean = deadlineMs != 0L

    /** 距窗口结束的毫秒数，不小于 0。 */
    fun remaining(nowMs: Long): Long = (deadlineMs - nowMs).coerceAtLeast(0L)

    /** 关闭窗口并清掉起点。 */
    fun cancel() {
        startedMs = 0L
        deadlineMs = 0L
    }

    companion object {

        /** 单次点亮窗口的上限。 */
        const val MAX_WINDOW_MS = 30_000L

        /** 未配置时的显示秒数。 */
        const val DEFAULT_SECONDS = 10

        /** 秒数归一化：只认 5 与 15，其余按 10。 */
        fun seconds(value: Int): Int = if (value == 5 || value == 15) value else DEFAULT_SECONDS
    }
}
