package com.coloros16.liquidglass.engine

/**
 * 密码盘在场时 V2 是否仍接管该边。
 *
 * 解锁边（锁屏→桌面）能在密码盘仍被标记为显示时到达，说明认证已经通过、密码盘正在退场；
 * 以边为准接管，否则这条边会被永久丢弃，解锁转场只能看系统动画。
 */
object BouncerEdgePolicy {

    fun acceptWhileBouncer(edge: TransitionEdge?): Boolean = edge == TransitionEdge.LOCK_TO_HOME
}
