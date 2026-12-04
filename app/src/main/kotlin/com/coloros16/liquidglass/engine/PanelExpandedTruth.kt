package com.coloros16.liquidglass.engine

/**
 * 面板展开真值合并：事件真值优先，抓屏新鲜度仅兜底。
 *
 * 分离模式下 AOSP 开合链整条旁路，只有逐帧展开分数是真实值（收起末帧归零）；
 * AOSP 模式用 setExpanded / updatePanelExpanded 的权威布尔。展开高度不可作判据：
 * setExpansionHeight 会被钳到最小高度基线，收起后高度仍非 0。
 */
object PanelExpandedTruth {

    const val DEFAULT_EPS = 0.01f

    fun isExpanded(
        sepStateKnown: Boolean,
        sepPanelFraction: Float,
        panelExpandedKnown: Boolean,
        panelExpandedAuthoritative: Boolean,
        qsExpandedKnown: Boolean,
        qsExpandedAuthoritative: Boolean,
        preAgsPanelOpen: Boolean,
        fallbackRenderingNow: Boolean,
        eps: Float = DEFAULT_EPS,
    ): Boolean {
        if (sepStateKnown) return sepPanelFraction > eps
        if (panelExpandedKnown) return panelExpandedAuthoritative
        if (qsExpandedKnown) return qsExpandedAuthoritative
        if (preAgsPanelOpen) return true
        return fallbackRenderingNow
    }

    /**
     * 面板活跃态合并（可见 / 收起尾）。
     *
     * [truthKnown] = 展开真值已接线。已接线时只信事件真值，收起尾 = 「最近一次真值展开」之后
     * [tailMs] 内（基准只由真值推进）；真值未接线时才退回抓屏新鲜度 [renderingFresh]。
     *
     * 抓屏新鲜度不能无条件并入：收起态 shade 窗口仍 attached、sfc 恒有效（C15 实测），
     * 周期抓屏每次都刷新它 ⇒ 自反馈恒真 ⇒ 循环 30fps 全屏抓屏空转。
     */
    fun isActive(
        expanded: Boolean,
        truthKnown: Boolean,
        renderingFresh: Boolean,
        lastExpandedAtMs: Long,
        nowMs: Long,
        tailMs: Long,
    ): Boolean {
        if (!truthKnown) return renderingFresh
        if (expanded) return true
        return nowMs - lastExpandedAtMs <= tailMs
    }
}
