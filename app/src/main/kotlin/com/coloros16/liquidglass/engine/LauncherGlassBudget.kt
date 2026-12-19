package com.coloros16.liquidglass.engine

internal object LauncherGlassBudget {
    const val STILL_LIMIT = 3

    // 仅在活动窗口且动态内容仍变化时跟帧。
    fun followLive(visible: Boolean, live: Boolean, frozen: Boolean, unchanged: Int): Boolean =
        visible && live && !frozen && unchanged < STILL_LIMIT

    // 保持用户设置的更慢间隔，变化模式约每秒三十次。
    fun intervalMs(configured: Int, immediate: Boolean, unchanged: Int): Long {
        val base = if (immediate) 16L else 33L
        return maxOf(configured.toLong(), base * (1L shl unchanged.coerceIn(0, STILL_LIMIT)))
    }

    // 先淘汰失效项，再按最后使用时间回收，保护本次注册项。
    fun evictions(
        keys: Collection<Int>, current: Int, limit: Int, lastUse: (Int) -> Long,
    ): List<Int> {
        if (keys.size <= limit) return emptyList()
        val count = keys.size - limit + limit / 8
        return keys.filter { it != current }.sortedBy(lastUse).take(count)
    }
}
