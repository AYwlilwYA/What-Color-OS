package com.coloros16.liquidglass.engine

/**
 * 退出淡出的逐帧追赶状态。
 *
 * 每个转场层各持一份：同进程可能同时存在舞台层与覆盖窗口层，共用一份会把
 * 对方的淡出进度复位。
 */
class ExitFadeState {

    var edge: TransitionEdge? = null

    var alpha = 1f

    var atMs = 0L

    var prevTarget = 1f

    var calm = 0

    /** 本帧淡出仍在进行：调用方据此续帧。 */
    @Volatile
    var active = false

    fun clearFrame() {
        active = false
    }

    fun reset() {
        edge = null
        atMs = 0L
        alpha = 1f
        prevTarget = 1f
        calm = 0
        active = false
    }
}
