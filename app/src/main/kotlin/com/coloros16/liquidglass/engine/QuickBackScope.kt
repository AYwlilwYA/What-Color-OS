package com.coloros16.liquidglass.engine

// 生命周期只隶属于当前打开动画。
internal class QuickBackScope {
    enum class Action { APP, INTERRUPT, IGNORE, PASS }

    private var firstAt: Long? = null
    private var downTime: Long? = null
    private var delivered = false
    private var interrupted = false
    private var ended = false

    fun finish() { ended = true }

    fun press(now: Long, keyDownTime: Long? = null): Action {
        if (ended) return Action.PASS
        val start = firstAt
        if (start != null) {
            if (keyDownTime != null && keyDownTime == downTime) return Action.IGNORE
            // 同一次按键可能同时到达桌面和转场代理。
            if (now - start < 35L && (keyDownTime == null || downTime == null)) return Action.IGNORE
            if (interrupted) return Action.PASS
            interrupted = true
            return Action.INTERRUPT
        }
        downTime = keyDownTime
        firstAt = now
        return Action.APP
    }

    val pending get() = firstAt != null && !delivered && !interrupted

    fun claim(): Boolean {
        if (!pending) return false
        delivered = true
        return true
    }
}
