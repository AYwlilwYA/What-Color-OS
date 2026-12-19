package com.coloros16.liquidglass.engine

import kotlin.math.abs
import kotlin.math.tanh

// 按主轴、位移和速度区分切卡、回弹和展开卡操作
object SeedlingGesturePolicy {

    enum class Gesture { NONE, REBOUND, ROTATE_SATELLITE_LEFT, ROTATE_SATELLITE_RIGHT, PROMOTE_LEFT, PROMOTE_RIGHT, CARD_COLLAPSE, CARD_FLOATING_OPEN, CARD_CYCLE_LEFT, CARD_CYCLE_RIGHT }

    // 接续按下时的回弹位置并限制拖动幅度
    fun dragOffset(origin: Float, delta: Float, density: Float): Float {
        val limit = 28f * density
        if (limit <= 0f || !limit.isFinite()) return 0f
        val fraction = tanh(delta * .35f / limit)
        return (origin * (1f - abs(fraction)) + limit * fraction).coerceIn(-limit, limit)
    }

    // 对角线移动也按手指实际移动距离取消长按和点击
    fun moved(dx: Float, dy: Float, slop: Int) = dx * dx + dy * dy > slop.toFloat() * slop

    /**
     * 手势分类。
     * @param dx/dy 位移 px；vx/vy 速度 px/s；slop 系统触摸容差 px；density 屏幕密度
     * @param expanded 是否大卡态；hasSatellites 胶囊态是否有副岛
     * @param cardSwipeFloating 下滑小窗规则；launchableSource 来源可启动
     */
    fun classify(
        dx: Float,
        dy: Float,
        vx: Float,
        vy: Float,
        slop: Int,
        density: Float,
        expanded: Boolean,
        hasSatellites: Boolean,
        cardSwipeFloating: Boolean = true,
        launchableSource: Boolean = true,
    ): Gesture {
        val threshold = 86f * density
        val horizontal = abs(dx) > 2 * slop &&
            (abs(vx) > threshold || abs(dx) >= 36f * density) && abs(dx) > abs(dy)
        if (horizontal) {
            if (!hasSatellites) return Gesture.REBOUND
            if (expanded) {
                return if (dx > 0) Gesture.CARD_CYCLE_RIGHT else Gesture.CARD_CYCLE_LEFT
            }
            return if (dx > 0) Gesture.ROTATE_SATELLITE_RIGHT else Gesture.ROTATE_SATELLITE_LEFT
        }
        val vertical = kotlin.math.abs(dy) > 2 * slop &&
            (kotlin.math.abs(vy) > threshold || (expanded && dy <= -40f * density)) &&
            kotlin.math.abs(dy) > kotlin.math.abs(dx)
        if (!vertical) return Gesture.NONE
        if (expanded) {
            return when {
                dy < 0 -> Gesture.CARD_COLLAPSE
                cardSwipeFloating && launchableSource -> Gesture.CARD_FLOATING_OPEN
                else -> Gesture.NONE
            }
        }
        if (hasSatellites) {
            return if (dy < 0) Gesture.PROMOTE_LEFT else Gesture.PROMOTE_RIGHT
        }
        return Gesture.NONE
    }
}
