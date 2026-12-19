package com.coloros16.liquidglass.engine

internal object IosShadePagePolicy {
    // 手势与面板动画更新的先后顺序不固定，任一仍显示时保留控制中心背板。
    fun controlsOpen(enabled: Boolean, barState: Int, fraction: Float, collapsed: Boolean): Boolean =
        enabled && barState == 0 && (fraction > 0f || !collapsed)

    // 已展开控制中心里的横向甩动不参与纵向收起。
    fun keepExpanded(dx: Float, dy: Float, slop: Float): Boolean =
        dx.isFinite() && dy.isFinite() && kotlin.math.abs(dx) > maxOf(slop, kotlin.math.abs(dy) * 1.4f)

    // 两页重叠时以按下时的页面为准，保留从通知页发起的翻页。
    fun blockHorizontal(controlsOpen: Boolean, notificationsCollapsed: Boolean, fromControls: Boolean): Boolean =
        controlsOpen && (notificationsCollapsed || fromControls)
}
