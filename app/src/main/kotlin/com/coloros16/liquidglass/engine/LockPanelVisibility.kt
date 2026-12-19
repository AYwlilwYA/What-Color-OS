package com.coloros16.liquidglass.engine

// 合并系统锁屏快捷设置进度与状态栏场景
class LockPanelVisibility {
    private var qsOpen = false
    private var status = UNKNOWN

    fun updateQs(fraction: Float): Boolean {
        if (!fraction.isFinite()) return false
        val next = fraction > 0f
        if (qsOpen == next) return false
        qsOpen = next
        return true
    }

    fun updateStatus(state: Int): Boolean {
        if (state !in SHADE..SHADE_LOCKED || status == state) return false
        if (state == KEYGUARD && status == SHADE) qsOpen = false
        status = state
        return true
    }

    // 桌面交接过程中保留动画钟，静止后不再露出锁屏内容
    fun covered(aod: Boolean, handingOff: Boolean = false): Boolean =
        !aod && (qsOpen || status == SHADE_LOCKED || (status == SHADE && !handingOff))

    fun reset() {
        status = UNKNOWN
        qsOpen = false
    }

    private companion object {
        const val UNKNOWN = -1
        const val SHADE = 0
        const val KEYGUARD = 1
        const val SHADE_LOCKED = 2
    }
}
