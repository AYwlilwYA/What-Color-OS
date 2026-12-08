package com.coloros16.liquidglass.engine

/**
 * 灭屏进息屏的接管门：决定这一边由本层演，还是交回系统的平滑熄屏动画。
 *
 * 系统在前进息屏时自己跑一段压暗动画，本层另起一套会与其错相（实测亮度先压到一半
 * 又被本层拉回一次）。但系统那条路在本机是「亮屏 → 关屏 → 息屏」，中间约 0.6s 纯黑；
 * 模块接管了显示状态（[AodContinuousPolicy]）之后，黑屏段不存在了，就由本层自己演这条边。
 */
object DozingEntryGate {

    /**
     * 本帧是否要整层让位。
     *
     * [surface] 为锁屏面说明系统锁屏还占着屏；[edge] 是当前边；
     * [dozingOnLockHost] 覆盖边已走完、系统仍在压暗的那段窗口；
     * [continuous] 表示模块已接管灭屏的显示状态，此时不再让位。
     */
    fun defersToSystem(
        surface: SceneState,
        edge: TransitionEdge?,
        dozingOnLockHost: Boolean,
        continuous: Boolean,
    ): Boolean = !continuous && surface == SceneState.LOCK &&
        (edge == TransitionEdge.LOCK_TO_AOD || dozingOnLockHost)
}
