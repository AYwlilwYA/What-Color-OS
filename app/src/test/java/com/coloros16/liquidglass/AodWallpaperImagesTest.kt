package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodWallpaperImages
import com.coloros16.liquidglass.provider.AodPhotoChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AodWallpaperImagesTest {
    private fun image(slot: String, stamp: Long = 1L) =
        requireNotNull(AodPhotoChannel.uriString("local.test", slot, stamp))
    private val initial = AodWallpaperImages(image(AodWallpaperImages.INITIAL_LOCK), image(AodWallpaperImages.INITIAL_HOME))
    private val photo = image(AodPhotoChannel.SLOT_STYLE)
    private val lock = image(AodWallpaperImages.LOCK)
    private val home = image(AodWallpaperImages.HOME)

    @Test fun modulePhotoOverridesBothInitialCopiesAndCanBeCleared() {
        assertEquals(AodWallpaperImages(photo, photo), initial.resolve(photo))
        assertEquals(initial, initial.resolve(""))
        assertFalse(AodWallpaperImages.custom(initial.lock))
        assertTrue(AodWallpaperImages.custom(photo))
    }

    @Test fun explicitChoicesAreIndependentAndTakePriority() {
        val distinct = AodWallpaperImages(lock, home)
        assertEquals(distinct, distinct.resolve(photo))
        assertEquals(AodWallpaperImages(lock, photo), initial.copy(lock = lock).resolve(photo))
        assertEquals(AodWallpaperImages(photo, home), initial.copy(home = home).resolve(photo))
        assertEquals("", AodWallpaperImages(lock, "").resolve("").home)
    }

    @Test fun storedPairTracksChangesAndRejectsMalformedRecords() {
        assertEquals(initial, AodWallpaperImages.parse(initial.text()))
        assertTrue(AodWallpaperImages.parse("bad").empty)
        assertTrue(AodWallpaperImages.parse("a|b|c").empty)
        assertTrue(initial != initial.copy(home = image(AodWallpaperImages.INITIAL_HOME, 2)))
    }

    @Test fun providerOnlyAcceptsNamedImageSlots() {
        for (name in listOf(AodWallpaperImages.LOCK, AodWallpaperImages.HOME,
            AodWallpaperImages.INITIAL_LOCK, AodWallpaperImages.INITIAL_HOME)) {
            assertEquals(name, AodPhotoChannel.slotForPath("/$name/1.jpg"))
        }
        assertNull(AodPhotoChannel.slotForPath("/wall_other/1.jpg"))
        assertNull(AodPhotoChannel.slotForPath("/wall_lock/../1.jpg"))
    }
}
