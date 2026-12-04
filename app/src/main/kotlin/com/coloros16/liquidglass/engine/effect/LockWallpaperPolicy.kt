package com.coloros16.liquidglass.engine.effect

/**
 * 锁屏壁纸与桌面是否共用同一张图。
 *
 * 共用时锁屏壁纸效果会同时出现在桌面——这是系统「同一张壁纸」语义，
 * 渲染层无法按面隔离，只能由用户把锁屏壁纸独立出来。
 */
object LockWallpaperPolicy {

    /**
     * [homeFollowLock]=用户显式让桌面跟随锁屏；[lockWallpaperId]<=0=系统没有独立锁屏壁纸
     * （锁屏直接显示桌面那张）。任一成立即视为共用。
     */
    fun sharesWithHome(homeFollowLock: Boolean, lockWallpaperId: Int): Boolean =
        homeFollowLock || lockWallpaperId <= 0

    /** 独立化成功后要关掉「桌面跟随锁屏」，否则模块写壁纸时仍会两侧同写。 */
    const val FOLLOW_AFTER_SEPARATE: Boolean = false
}
