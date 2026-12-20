package com.coloros16.liquidglass.engine

/**
 * 转场桥：把进度源（系统泵 / 内部时间轴 / 预览 / 手动）接到同一个求值器。
 * 消费方只需「喂进度」或「推进时间」，再调 [evaluateNow] 取参数包；自身不起线程。
 */
class TransitionBridge(
    private val screen: ScreenMetrics,
    val clock: TransitionClock = TransitionClock(),
    val evaluator: TransitionEvaluator = TransitionEvaluator(),
) {

    val params: TransitionParams = TransitionParams()
    val sceneSample: SceneSample = SceneSample()
    val segmented: SegmentedProgress = SegmentedProgress()
    private val segmentSample = SegmentSample()

    var srcCapabilities: StyleCapabilities = StyleCapabilities()
    var dstCapabilities: StyleCapabilities = StyleCapabilities()

    /** L1 需要可复用的采样缓冲；关闭时省掉元素遍历。 */
    var sceneSamplingEnabled: Boolean = true

    fun setCapabilities(src: StyleCapabilities, dst: StyleCapabilities) {
        srcCapabilities = src
        dstCapabilities = dst
    }

    // 写入系统进度并报告是否需要为端点直跳补播。
    fun onSystemProgress(edge: TransitionEdge, t: Float): Boolean =
        clock.acceptSystemProgress(edge, t)

    /** 宿主只给分段进度时：把直连边的总进度拆成两段，供只认识分段边的渲染方使用。 */
    fun onSegmentedProgress(edge: TransitionEdge, t: Float): SegmentSample =
        segmented.sample(edge, t, segmentSample)

    private var lastAdvanceAtMs: Long = 0L
    var lastStartDelayMs: Long = 0L
        private set

    /** 无原生进度的边：起播内部时间轴，由调用方按帧 [advance]。 */
    fun startSelfTimed(
        edge: TransitionEdge,
        durationMs: Long,
        nowMs: Long = nowMs(),
        startDelayMs: Long = 0L,
    ) {
        lastStartDelayMs = startDelayMs.coerceAtLeast(0L)
        clock.play(edge, durationMs, 0f, ClockSource.INTERNAL_TIMELINE, lastStartDelayMs)
        lastAdvanceAtMs = nowMs
    }

    /** 推进内部时间轴；返回是否仍在播放。时间基准必须与起播一致。 */
    fun advance(nowMs: Long = nowMs()): Boolean {
        lastAdvanceAtMs = nowMs
        return clock.advance(nowMs)
    }

    /**
     * 确保某边在播放：系统泵已在喂进度时不接管，否则起内部时间轴。
     *
     * 起播时刻由时钟自己的时间源决定，调用方推进时必须用同一时间源。
     * 返回 true 表示本次调用起了播（调用方据此武装帧回调）。
     * 从息屏出发的边自带起手停顿；打断上一条边换目标时不停顿。
     */
    fun ensurePlaying(edge: TransitionEdge, durationMs: Long): Boolean {
        val state = clock.state()
        val sameEdge = state.edge == edge
        if (sameEdge && state.playing) return false
        val stalled = sameEdge && clock.pumpStalled()
        if (!stalled && sameEdge && state.source == ClockSource.SYSTEM_PUMP &&
            !PumpTakeoverPolicy.shouldSelfTime(edge, true, clock.pumpSawMovement())
        ) {
            return false
        }
        // 系统已逐帧喂过（见过推进）且未卡死就别从 0 重播；卡死在低进度时从当前 t 接管续播。
        if (!stalled && sameEdge && state.source == ClockSource.SYSTEM_PUMP && clock.pumpSawMovement()) {
            return false
        }
        if (sameEdge && !state.playing && state.t >= 1f &&
            state.source != ClockSource.SYSTEM_PUMP
        ) {
            return false
        }
        // 系统把息屏边从半程带到端点（如灭屏途中反向唤醒）⇒ 这条边已由系统走完；
        // 随后到达的状态回调不得再从 0 重播，否则会闪一帧目标态再整段重演。
        if (sameEdge && !state.playing && state.t >= 1f &&
            clock.pumpSawMid()
        ) {
            return false
        }
        // 首个系统采样也可能在半程，续播从该帧开始。
        val sampled = state.source == ClockSource.SYSTEM_PUMP && state.t > 0f && state.t < 1f
        if (stalled || (sameEdge && sampled)) {
            lastStartDelayMs = 0L
            clock.play(edge, durationMs, state.t, ClockSource.INTERNAL_TIMELINE, 0L)
            lastAdvanceAtMs = nowMs()
            return true
        }
        val interrupted = (state.playing || sampled) && state.edge != null && state.edge != edge
        startSelfTimed(edge, durationMs, nowMs(), TransitionStartDelay.forRestart(edge, interrupted))
        return true
    }

    /** 时钟时间源（毫秒）：起播与推进必须都用它，不能混用别的时间基准。 */
    fun nowMs(): Long = clock.now()

    fun lastAdvanceAt(): Long = lastAdvanceAtMs

    /** 按当前进度求值，返回同一份参数包。 */
    fun evaluateNow(): TransitionParams {
        val state = clock.state()
        val edge = state.edge
        if (edge == null) {
            params.reset()
            return params
        }
        evaluator.evaluate(
            edge = edge,
            t = state.t,
            screen = screen,
            srcCapabilities = srcCapabilities,
            dstCapabilities = dstCapabilities,
            out = params,
            sceneOut = if (sceneSamplingEnabled) sceneSample else null,
        )
        SeamProfilePolicy.opaqueSlide(evaluator.profileOf(edge).content, params)
        return params
    }

    fun reset() {
        clock.reset()
        params.reset()
        sceneSample.reset()
    }
}
