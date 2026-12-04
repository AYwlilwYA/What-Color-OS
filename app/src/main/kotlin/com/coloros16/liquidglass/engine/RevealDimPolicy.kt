package com.coloros16.liquidglass.engine

/**
 * 揭开边的压暗分层：遮罩只负责区域交接，不再让圆内透明。
 *
 * 全区先铺两态中较浅的压暗，再把差额叠在较深的那一侧：
 * 区外保持源态、区内直接取目标态。末帧因此与目标静止态同亮度，不再有一次跳变。
 */
object RevealDimPolicy {

    /** 全区基线：取两态中较浅的压暗，保证差额可以正向叠加。 */
    fun base(sourceDim: Float, targetDim: Float): Float =
        minOf(sourceDim.coerceIn(0f, 1f), targetDim.coerceIn(0f, 1f))

    /**
     * 单侧额外压暗：与基线叠加后恰好达到两态中较深的值。
     *
     * 叠加按 src-over 计算，故差额要除以基线的剩余透光量。
     */
    fun extra(sourceDim: Float, targetDim: Float): Float {
        val s = sourceDim.coerceIn(0f, 1f)
        val t = targetDim.coerceIn(0f, 1f)
        val b = base(s, t)
        val deeper = maxOf(s, t)
        if (b >= 1f) return 0f
        return ((deeper - b) / (1f - b)).coerceIn(0f, 1f)
    }

    /** 额外压暗画在哪一侧：目标更深 ⇒ 区内；源更深 ⇒ 区外。 */
    fun extraInside(sourceDim: Float, targetDim: Float): Boolean =
        targetDim.coerceIn(0f, 1f) > sourceDim.coerceIn(0f, 1f)

    /** 该边是否适用本策略：只有揭开边分内外，推移边仍是整屏一层。 */
    fun applies(edge: TransitionEdge?): Boolean =
        edge != null && SeamProfilePolicy.revealEdge(edge)
}
