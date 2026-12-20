package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.*
import com.coloros16.liquidglass.provider.AodPhotoChannel
import org.junit.Assert.*
import org.junit.Test

class PresetBackdropTest {
    private val old = WallpaperProfile(AodWallpaperImages("content://p/sync_lock/1.jpg", "content://p/sync_home/2.jpg"))

    @Test fun eachThemeBindsTwoDifferentImagesAndStartsTheService() {
        val uris = mutableSetOf<String>()
        for (preset in PresetBackdrop.entries) {
            val profile = PresetBackdrop.resolve(preset.style, old, "p")
            assertEquals(WallpaperRoute.STATIC, WallpaperRoute.select(preset.style, false, profile))
            for (uri in listOf(profile.images.home, profile.images.lock)) {
                assertTrue(uris.add(uri))
                assertEquals("preset", AodPhotoChannel.slotForPath(uri.removePrefix("content://p")))
                assertTrue(AodWallpaperImages.custom(uri))
            }
        }
        assertNull(AodPhotoChannel.slotForPath("/preset/999.jpg"))
        assertNull(AodPhotoChannel.slotForPath("/preset/../1.jpg"))
    }

    @Test fun aNewTemplateReplacesThePreviousPhotoButASavedOverrideSurvives() {
        val custom = old.copy(photo = "portrait")
        val mountain = "aod.mountain"
        val pair = PresetBackdrop.RIDGE.pair("p")
        assertEquals(custom, PresetBackdrop.resolve(mountain, custom, "p"))
        val fresh = PresetBackdrop.resolve(mountain, custom, "p", fresh = true)
        assertEquals(pair, fresh.resolved())
        val next = fresh.withImage(SceneState.LOCK, "selected")
        assertEquals(pair.copy(lock = "selected"), PresetBackdrop.resolve(mountain, next, "p").resolved())
        assertEquals(PresetBackdrop.MOON.pair("p"), PresetBackdrop.resolve("aod.starmoon", fresh, "p").resolved())
    }

    @Test fun independentDrawingAndSceneStylesDoNotImportTemplateAssets() {
        for (style in listOf("aod.handpaint", "aod.text", "aod.wallpaper", "scene3d.earth")) {
            assertEquals(old, PresetBackdrop.resolve(style, old, "p", fresh = true))
        }
    }
}
