package com.coloros16.liquidglass.engine

/**
 * 失败重试的指数退避：连续失败越多次，下次尝试间隔越长，封顶后不再增长。
 *
 * 用于跨进程读用户照片这类可能长时间不可用（提供方没起来）的通道：
 * 立即无限重试会每次重算都起一次后台解码，永久放弃则提供方起来后也恢复不了。
 */
object RetryBackoff {

    /** [failCount] 为已连续失败次数；0 或负数表示无需等待。 */
    fun delayMs(failCount: Int, baseMs: Long = 500L, capMs: Long = 8000L): Long {
        if (failCount <= 0) return 0L
        var delay = baseMs.coerceAtMost(capMs)
        repeat(minOf(failCount - 1, 8)) { delay = minOf(delay * 2, capMs) }
        return delay
    }
}
