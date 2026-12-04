package com.coloros16.liquidglass.engine

/**
 * 密码盘让位层的撤除判定。
 *
 * 完结的旧边会一直挂在求值桥上；若按「只要有边就撤」处理，密码盘刚出现就会被旧边撤掉让位，
 * 自绘钟与效果重新盖到密码盘上。只有确实离开锁屏才允许撤。
 */
object BouncerVeilPolicy {

    /** 边沿信号：起点是锁屏（解锁/熄屏离开锁屏）才撤，进入锁屏的边不撤。 */
    fun clearOnEdge(edge: TransitionEdge?): Boolean = edge != null && edge.from == SceneState.LOCK

    /** 静止态：绘制面已不是锁屏才撤。 */
    fun clearOnStatic(state: SceneState): Boolean = state != SceneState.LOCK
}
