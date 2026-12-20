package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.*
import org.junit.Assert.*
import org.junit.Test

class WallpaperProfileTest {
    private val synced = AodWallpaperImages("content://p/sync_lock/1.jpg", "content://p/sync_home/2.jpg")
    private val plain = WallpaperProfile(synced)

    @Test fun switchingToPlainStopsThePlanetEvenWithUneditedImages() {
        val scene = Scene3DKind.EARTH.styleId
        assertEquals("earth", WallpaperRoute.select(scene, true, plain))
        assertEquals(WallpaperRoute.STATIC, WallpaperRoute.select("aod.starmoon", true, plain))
        assertEquals("", WallpaperRoute.select("aod.starmoon", false, plain))
        assertEquals("earth", WallpaperRoute.select(scene, false, plain))
    }

    @Test fun userPhotoReplacesBothInitialSnapshotsWithoutChangingTheOtherProfile() {
        val next = plain.withImage(SceneState.AOD, "photo")
        assertEquals(AodWallpaperImages("photo", "photo"), next.resolved())
        assertEquals(WallpaperRoute.STATIC, WallpaperRoute.select("aod.starmoon", false, next))
        assertEquals(synced, plain.resolved())
    }

    @Test fun independentlyChosenImagesDoNotBleedAcrossSides() {
        val lock = plain.copy(follow = false).withImage(SceneState.LOCK, "lock")
        val home = lock.withImage(SceneState.HOME, "home")
        assertEquals(AodWallpaperImages("lock", synced.home), lock.resolved())
        assertEquals(AodWallpaperImages("lock", "home"), home.resolved())
        assertEquals(AodWallpaperImages("both", "both"), plain.withImage(SceneState.LOCK, "both").resolved())
    }

    @Test fun reversalAndRepeatedEventsKeepTheLastVisibleBlend() {
        val mix = WallpaperMix()
        mix.set(true, 0)
        mix.set(true, 80)
        assertEquals(0.5f, mix.value(160), 0.0001f)
        mix.set(false, 160)
        assertEquals(0.5f, mix.value(160), 0.0001f)
        assertTrue(mix.moving(479))
        assertEquals(0f, mix.value(480), 0f)
        assertFalse(mix.moving(480))
        mix.set(true, 500, snap = true)
        assertEquals(1f, mix.value(500), 0f)
        assertFalse(mix.moving(500))
    }
}
