package com.coloros16.liquidglass.engine

/**
 * 自驱时间轴：由调用方帧回调推进，不读系统进度、不起线程。
 *
 * 起播后 t 从起始进度线性走到 1；反转时起始进度为 1-t，剩余时长按同速折算，
 * 因此每帧 t 增量恒为 1/durationMs，观感速度不因反转跳变。
 */
class SelfDrivenTimeline(
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {

    /** 当前稳定态：边播完即落到边的终点态。 */
    var currentState: SceneState = SceneState.HOME
        private set

    /** 当前播放中的边；null = 静止。 */
    var activeEdge: TransitionEdge? = null
        private set

    /** 当前进度 [0,1]；静止时保持上一次终值。 */
    var t: Float = 0f
        private set

    /** 本条边全程时长（毫秒）。 */
    var durationMs: Long = 1L
        private set

    private var fromT: Float = 0f
    private var startedAtMs: Long = 0L

    val playing: Boolean get() = activeEdge != null

    /** 静止态校正；播放中忽略，避免系统状态覆盖在途边。 */
    fun setState(state: SceneState) {
        if (playing) return
        currentState = state
        t = 0f
    }

    /**
     * 起播一条边；[startT] > 0 用于反向接续或中途接管。
     *
     * 返回是否进入播放态；startT 已到 1 时直接落到终点态并返回 false。
     */
    fun start(edge: TransitionEdge, durationMs: Long, startT: Float = 0f, now: Long = nowMs()): Boolean {
        val from = startT.coerceIn(0f, 1f)
        this.durationMs = durationMs.coerceAtLeast(1L)
        fromT = from
        t = from
        if (from >= 1f) {
            activeEdge = null
            currentState = edge.to
            return false
        }
        activeEdge = edge
        startedAtMs = now
        return true
    }

    /** 推进一帧；返回是否仍在播放，结束帧 t 精确落在 1。 */
    fun step(now: Long = nowMs()): Boolean {
        val edge = activeEdge ?: return false
        val elapsed = (now - startedAtMs).coerceAtLeast(0L)
        val next = fromT + elapsed.toFloat() / durationMs
        if (next >= 1f) {
            t = 1f
            activeEdge = null
            currentState = edge.to
            return false
        }
        t = next
        return true
    }

    /** 强制收尾到当前边终点（安全输入让位、门控关闭等）。 */
    fun finish() {
        val edge = activeEdge ?: return
        t = 1f
        activeEdge = null
        currentState = edge.to
    }

    /** 回到静止态并清空进度（进程重启、样式切换等）。 */
    fun reset(state: SceneState = currentState) {
        activeEdge = null
        currentState = state
        t = 0f
        fromT = 0f
        startedAtMs = 0L
        durationMs = 1L
    }
}
