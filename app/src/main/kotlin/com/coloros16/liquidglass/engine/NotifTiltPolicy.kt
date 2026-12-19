package com.coloros16.liquidglass.engine

internal object NotifTiltPolicy {
    // 锁屏通知栈使用系统的插入动效，独立横幅仍可飞入
    fun allowed(headsUp: Boolean, locked: Boolean, idle: Boolean): Boolean =
        !idle && (headsUp || !locked)

    // 两个端点归还视图属性，忽略异常坐标
    fun fraction(y: Float, start: Float, end: Float): Float {
        val span = end - start
        if (!span.isFinite() || span <= 1f || !y.isFinite()) return 0f
        val progress = (y - start) / span
        return if (progress > .02f && progress < .98f) 1f - progress else 0f
    }
}
