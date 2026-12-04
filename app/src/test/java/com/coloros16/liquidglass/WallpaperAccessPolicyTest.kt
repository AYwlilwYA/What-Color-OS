package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.WallpaperAccessPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 壁纸补权限只做一次：拒绝后不得反复申请、反复提示。 */
class WallpaperAccessPolicyTest {

    @Test
    fun firstRequestAllowedThenBlocked() {
        assertTrue(WallpaperAccessPolicy.shouldRequest(false))
        assertFalse(WallpaperAccessPolicy.shouldRequest(true))
    }

    @Test
    fun noticeShownOnlyOnce() {
        assertTrue(WallpaperAccessPolicy.shouldNotify(false))
        assertFalse(WallpaperAccessPolicy.shouldNotify(true))
    }

    @Test
    fun denialLoopTerminates() {
        var requested = false
        var attempts = 0
        repeat(100) {
            if (WallpaperAccessPolicy.shouldRequest(requested)) {
                requested = true
                attempts++
            }
        }
        assertTrue("第一次必须发起申请", attempts == 1)
    }
}
