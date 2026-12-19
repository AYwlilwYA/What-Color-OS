package com.coloros16.liquidglass.engine

internal class IosShadeDesktopPolicy {
    enum class Action { PASS, RESET, SKIP }
    private var held = 0f

    // 只接管桌面图标的正向缩放，保留系统发出的复位。
    fun next(shade: Boolean, zoom: Float, sameProxy: Boolean): Action {
        if (!shade || !zoom.isFinite() || zoom <= 0f) {
            held = 0f
            return Action.PASS
        }
        val first = !sameProxy || held <= 0f
        held = zoom
        return if (first) Action.RESET else Action.SKIP
    }

    // 切换到控制中心时恢复系统最近一次目标，通知收回时丢弃目标。
    fun release(resume: Boolean): Float? {
        val target = held
        held = 0f
        return target.takeIf { resume && it > 0f }
    }
}
