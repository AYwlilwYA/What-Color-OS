package com.coloros16.liquidglass.engine

/**
 * 自绘 AOD 的出帧节拍：按「距上次出帧的最小间隔」决定本帧是否出。
 *
 * 单帧成本高于 120Hz 的 8.3ms 槽，逐 vsync 抢帧会让帧间隔在 8.3/16.6/25ms 之间跳
 * （2/2/3 节拍），看起来一顿一顿；隔一个 vsync 出一次即得到整齐的 16.6ms 节拍。
 * 60Hz 屏上 vsync 间隔本就 ≥16.6ms，门恒开，不影响帧率。
 * 纯 JVM，可单测。
 */
object AodFramePacing {

    /** 目标最小出帧间隔：约 60fps。 */
    const val MIN_FRAME_GAP_NANOS: Long = 10_000_000L

    /**
     * 本帧是否该出：首次出帧、时间回退、或距上次出帧已达最小间隔时为真。
     *
     * 同一 vsync 的多个驱动方（动画回调与 pre-draw）时刻相同，只许第一个出帧。
     *
     * @param lastNanos 上次出帧的时刻；0 表示还没有出过帧。
     * @param nowNanos 本帧时刻。
     */
    fun due(lastNanos: Long, nowNanos: Long): Boolean {
        if (lastNanos <= 0L) return true
        if (nowNanos < lastNanos) return true
        return nowNanos - lastNanos >= MIN_FRAME_GAP_NANOS
    }
}
