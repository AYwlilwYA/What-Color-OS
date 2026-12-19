package com.coloros16.liquidglass.engine

// 每个触摸序列单独记录一次停留。
internal class RightBackHold(private val slop: Float) {
    companion object {
        const val HOLD_MS = 2000L
        const val NONE = -1L
    }

    var due = NONE
        private set
    var consumed = false
        private set
    var y = 0f
        private set
    private var x = 0f
    private var ended = false

    // 箭头消失即放弃本轮，大于触摸容差的位移重计停留。
    fun move(now: Long, px: Float, py: Float, right: Boolean, arrow: Boolean): Long {
        if (ended) return NONE
        if (!right || !px.isFinite() || !py.isFinite() || (!arrow && due != NONE)) {
            cancel()
            return NONE
        }
        if (!arrow) return NONE
        val dx = px - x
        val dy = py - y
        if (due == NONE || dx * dx + dy * dy > slop * slop) {
            x = px
            y = py
            due = now + HOLD_MS
        }
        return due
    }

    // 过期回调和重复提交不得抢走原始返回。
    fun ready(now: Long, deadline: Long): Boolean =
        !ended && due != NONE && due == deadline && now >= due

    fun finish(now: Long, deadline: Long, shown: Boolean): Boolean {
        if (!ready(now, deadline)) return false
        consumed = shown
        cancel()
        return consumed
    }

    fun cancel() {
        due = NONE
        ended = true
    }
}
