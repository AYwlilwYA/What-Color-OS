package com.coloros16.liquidglass.engine

import java.util.concurrent.CopyOnWriteArrayList

/** 进度监听：回调只带基础类型，逐帧通知不产生对象分配。 */
fun interface ClockListener {
    fun onClock(
        edge: TransitionEdge?,
        source: ClockSource,
        t: Float,
        playing: Boolean,
        revision: Long,
    )
}

/**
 * 可插拔进度源：系统进度泵、预览时间轴、手动滑杆写入同一个 t。
 * 播放由调用方驱动 [advance]（预览用帧回调，系统源由 hook 直接 [setT]），自身不起线程、不轮询。
 */
class TransitionClock(
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {

    /** 时钟时间源：起播与推进必须用同一基准，混用会让进度恒为 0。 */
    fun now(): Long = nowMs()

    private val listeners = CopyOnWriteArrayList<ClockListener>()

    private var edge: TransitionEdge? = null
    private var source: ClockSource = ClockSource.MANUAL
    private var t: Float = 0f
    private var playing: Boolean = false
    private var revision: Long = 0L

    private var playStartMs: Long = 0L
    private var playFromT: Float = 0f
    private var playToT: Float = 1f
    private var playDurationMs: Long = 0L
    private var playDelayMs: Long = 0L

    private var pumpSawMovement: Boolean = false
    private var pumpSawMid: Boolean = false
    private var pumpEdge: TransitionEdge? = null
    private var pumpT: Float = Float.NaN
    private var pumpLastWriteMs: Long = 0L

    /** 本轮系统泵宣告以来是否见过进度真的推进（无帧的边恒 false）。 */
    @Synchronized
    fun pumpSawMovement(): Boolean = pumpSawMovement

    /**
     * 本轮宣告以来系统是否给过中间态（0 < t < 1）。
     *
     * 与 [pumpSawMovement] 不同：边切换/正向恢复时系统会直接从半程写入，
     * 那不是「逐帧推进」，但证明确实是系统在带着这条边走（而不是只宣告一个端点）。
     */
    @Synchronized
    fun pumpSawMid(): Boolean = pumpSawMid

    /** 系统泵停在中间帧超时未推进（如首帧写出 0.016 后卡住不再喂帧）。 */
    @Synchronized
    fun pumpStalled(now: Long = nowMs(), thresholdMs: Long = 80L): Boolean =
        edge != null && source == ClockSource.SYSTEM_PUMP && !playing &&
            t < 1f && (now - pumpLastWriteMs) >= thresholdMs

    // 无中间帧的终值只宣告起播，返回是否需要内部时间轴。
    @Synchronized
    fun acceptSystemProgress(edge: TransitionEdge, value: Float): Boolean {
        if (!value.isFinite()) return false
        val same = this.edge == edge
        if (same && source == ClockSource.INTERNAL_TIMELINE) {
            if (!playing && t >= 1f && value > 0f) return false
            // 系统进度追上同一条正向自播边后才能接管。
            if (playing && playToT > playFromT && value < t) return false
        }
        if (value >= 1f && (!same || !pumpSawMid)) {
            if (!same) setT(edge, 0f, ClockSource.SYSTEM_PUMP)
            return !playing && t == 0f
        }
        setT(edge, value, ClockSource.SYSTEM_PUMP)
        return false
    }

    @Synchronized
    fun state(): ClockState = ClockState(edge, source, t, playing, revision)

    /** 订阅进度变化；返回取消订阅。 */
    fun subscribe(listener: ClockListener): () -> Unit {
        listeners.add(listener)
        return { listeners.remove(listener) }
    }

    /** 写入进度（系统泵或手动）。 */
    @Synchronized
    fun setT(edge: TransitionEdge, value: Float, source: ClockSource) {
        val clamped = clamp01(value)
        if (source == ClockSource.SYSTEM_PUMP) {
            if (pumpEdge != edge || this.edge != edge || (clamped == 0f && pumpT != 0f)) {
                pumpEdge = edge
                pumpSawMovement = false
                pumpSawMid = clamped > 0f && clamped < 1f
                pumpT = Float.NaN
                pumpLastWriteMs = nowMs()
            } else if (PumpTakeoverPolicy.interior(pumpT, clamped)) {
                pumpSawMovement = true
                pumpSawMid = true
                pumpLastWriteMs = nowMs()
            } else if (clamped != pumpT) {
                pumpLastWriteMs = nowMs()
            }
            if (clamped <= 0f) pumpSawMid = false
            pumpT = clamped
            if (playing && this.source == ClockSource.INTERNAL_TIMELINE &&
                this.edge == edge && !pumpSawMovement
            ) {
                return
            }
        }
        val changed = this.edge != edge || this.t != clamped || this.source != source || playing
        this.edge = edge
        this.t = clamped
        this.source = source
        this.playing = false
        if (changed) notifyChanged()
    }

    /** 手动拖拽定位。 */
    @Synchronized
    fun seek(edge: TransitionEdge, value: Float) {
        setT(edge, value, ClockSource.MANUAL)
    }

    /**
     * 起播：由调用方按帧调 [advance] 推进。
     *
     * [startDelayMs] 是起手停顿：这段时间内进度停在 [from] 不动，之后才按 [durationMs] 归一化。
     * 停顿不占时长，各通道 fraction 不受稀释。
     */
    @Synchronized
    fun play(
        edge: TransitionEdge,
        durationMs: Long,
        from: Float = 0f,
        source: ClockSource = ClockSource.PREVIEW,
        startDelayMs: Long = 0L,
        to: Float = 1f,
    ) {
        this.edge = edge
        this.source = source
        if (source == ClockSource.INTERNAL_TIMELINE) pumpSawMovement = false
        this.playFromT = clamp01(from)
        this.playToT = clamp01(to)
        this.t = this.playFromT
        this.playDurationMs = durationMs.coerceAtLeast(1L)
        this.playDelayMs = startDelayMs.coerceAtLeast(0L)
        this.playStartMs = nowMs()
        this.playing = true
        notifyChanged()
    }

    @Synchronized
    fun pause() {
        if (!playing) return
        playing = false
        notifyChanged()
    }

    /**
     * 推进播放进度；返回是否仍在播放。
     * 非播放态直接返回 false，不做任何计算。
     */
    @Synchronized
    fun advance(now: Long = nowMs()): Boolean {
        if (!playing) return false
        val elapsed = now - playStartMs - playDelayMs
        val distance = (elapsed.coerceAtLeast(0L).toFloat() / playDurationMs)
            .coerceAtMost(kotlin.math.abs(playToT - playFromT))
        val next = if (playToT >= playFromT) playFromT + distance else playFromT - distance
        if (distance >= kotlin.math.abs(playToT - playFromT)) {
            t = playToT
            playing = false
            notifyChanged()
            return false
        }
        if (next != t) {
            t = next
            notifyChanged()
        }
        return true
    }

    @Synchronized
    fun reset() {
        edge = null
        source = ClockSource.MANUAL
        t = 0f
        playing = false
        pumpEdge = null
        pumpT = Float.NaN
        pumpSawMovement = false
        pumpSawMid = false
        pumpLastWriteMs = 0L
        notifyChanged()
    }

    private fun notifyChanged() {
        revision++
        val e = edge
        val s = source
        val v = t
        val p = playing
        val r = revision
        for (listener in listeners) {
            listener.onClock(e, s, v, p, r)
        }
    }

    private fun clamp01(v: Float): Float = if (v.isNaN()) 0f else v.coerceIn(0f, 1f)
}
