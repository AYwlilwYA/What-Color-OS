package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.EffectSettings
import com.coloros16.liquidglass.engine.effect.LockWallpaperPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁屏壁纸共用判定契约。
 *
 * 治过的问题：锁屏壁纸效果跑到桌面。系统「同一张壁纸」时锁屏与桌面共用一张图，
 * 效果必然同时出现；产品层必须在应用锁屏效果时识别出来并提示独立化。
 */
class LockWallpaperPolicyContractTest {

    @Test
    fun explicitFollowIsSharedEvenWithIndependentLockImage() {
        assertTrue(LockWallpaperPolicy.sharesWithHome(homeFollowLock = true, lockWallpaperId = 7))
    }

    @Test
    fun missingLockImageIsShared() {
        assertTrue(LockWallpaperPolicy.sharesWithHome(homeFollowLock = false, lockWallpaperId = 0))
    }

    @Test
    fun readFailureIsTreatedAsShared() {
        assertTrue(LockWallpaperPolicy.sharesWithHome(homeFollowLock = false, lockWallpaperId = -1))
    }

    @Test
    fun independentLockImageIsNotShared() {
        assertFalse(LockWallpaperPolicy.sharesWithHome(homeFollowLock = false, lockWallpaperId = 7))
    }

    @Test
    fun defaultsCountAsShared() {
        assertTrue(LockWallpaperPolicy.sharesWithHome(EffectSettings.defaults().homeFollowLock, 0))
    }

    @Test
    fun separationTurnsFollowOff() {
        assertFalse(LockWallpaperPolicy.FOLLOW_AFTER_SEPARATE)
    }
}
