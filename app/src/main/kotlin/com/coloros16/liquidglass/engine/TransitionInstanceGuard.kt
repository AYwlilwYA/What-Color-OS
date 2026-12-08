package com.coloros16.liquidglass.engine

/**
 * 转场实例生命周期：start 开新实例，FINISHED/CANCELED 收尾后迟到事件必须失效。
 *
 * 只做判定，不持线程与时间；屏幕开关不参与（实测转场与屏幕广播前后交错，按代次硬丢会截断合法尾帧）。
 */
class TransitionInstanceGuard {

    @Volatile
    private var done = false

    /** 新实例开账：上一条边收尾后的迟到帧不再代表当前状态。 */
    fun onStart() {
        done = false
    }

    /** true = 本事件属于已收尾实例，调用方必须整条丢弃，不得再写状态或喂渲染。 */
    fun shouldDrop(state: String?): Boolean = done && state != STARTED

    /** 记录状态推进；STARTED 重开实例，收尾态之后进入丢弃期。 */
    fun onState(state: String?) {
        when (state) {
            STARTED -> done = false
            FINISHED, CANCELED -> done = true
        }
    }

    /** 当前实例是否已收尾（诊断用）。 */
    fun isDone(): Boolean = done

    companion object {
        const val STARTED = "STARTED"
        const val FINISHED = "FINISHED"
        const val CANCELED = "CANCELED"
    }
}
