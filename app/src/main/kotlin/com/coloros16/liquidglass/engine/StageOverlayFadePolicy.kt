package com.coloros16.liquidglass.engine

/**
 * 覆盖舞台不透明度：内容段整窗不透明，末尾短淡出；解锁边随桌面内容入场同步退让。
 */
object StageOverlayFadePolicy {

    /** 尾淡起点：此前整窗不透明。 */
    const val TAIL_START = 0.72f

    /** 尾淡终点：边结束前必须淡完，否则落位帧会闪一帧锁屏。 */
    const val TAIL_END = 0.96f

    /** 尾淡曲线：t 到 [TAIL_START] 前恒 1，之后线性降到 [TAIL_END] 为 0。 */
    fun tail(t: Float): Float =
        if (t <= TAIL_START) {
            1f
        } else {
            (1f - (t - TAIL_START) / (TAIL_END - TAIL_START)).coerceIn(0f, 1f)
        }

    /** 覆盖层不透明度：解锁边取尾淡与「桌面入场进度」的较小者，其余边只走尾淡。 */
    fun alpha(edge: TransitionEdge, t: Float, homeAlpha: Float): Float {
        val tail = tail(t)
        if (edge != TransitionEdge.LOCK_TO_HOME) return tail
        return minOf(tail, (1f - homeAlpha).coerceIn(0f, 1f))
    }

    /**
     * 息屏→桌面的覆盖层不透明度：整条边就是息屏画面退场，直接取息屏层自身进度。
     *
     * 不能套尾淡：桌面在息屏窗撤掉那一刻就已经亮起来，尾淡会让整块息屏层以全不透明
     * 盖在桌面上再淡出，实测成一记压暗脉动（YAVG 112→75→112）。
     */
    fun aodExitAlpha(aodAlpha: Float): Float = aodAlpha.coerceIn(0f, 1f)
}
