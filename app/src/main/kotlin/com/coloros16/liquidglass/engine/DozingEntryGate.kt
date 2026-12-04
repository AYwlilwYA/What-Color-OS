package com.coloros16.liquidglass.engine

/**
 * 灭屏进息屏的接管门：这一边交回系统的平滑熄屏动画，本层不出像素。
 *
 * 系统在前进息屏时自己跑一段 1.3~1.6s 的亮度压暗动画；本层另起一套压暗会与其错相，
 * 实测亮度先压到一半又被本层拉回一次（肉眼是闪一下）。等息屏根真正上屏再由静止链接手。
 */
object DozingEntryGate {

    /**
     * 本帧是否要整层让位。
     *
     * [surface] 为锁屏面说明系统锁屏还占着屏；[edge] 是当前边；
     * [dozingOnLockHost] 覆盖边已走完、系统仍在压暗的那段窗口。
     */
    fun defersToSystem(
        surface: SceneState,
        edge: TransitionEdge?,
        dozingOnLockHost: Boolean,
    ): Boolean = surface == SceneState.LOCK &&
        (edge == TransitionEdge.LOCK_TO_AOD || dozingOnLockHost)
}
