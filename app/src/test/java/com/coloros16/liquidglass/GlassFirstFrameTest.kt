package com.coloros16.liquidglass

import com.coloros16.liquidglass.hook.GlassFirstFrame
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GlassFirstFrameTest {
    @Test
    fun notificationEnteringFromTopKeepsVisiblePixels() {
        for (top in listOf(-575f, -26f, 0f, 21f)) {
            assertTrue(GlassFirstFrame.overlapsSource(32f, top / 2f, 688f, (top + 576f) / 2f, 720f, 1584f))
        }
        assertFalse(GlassFirstFrame.overlapsSource(32f, -288f, 688f, 0f, 720f, 1584f))
    }

    @Test
    fun invalidOrFullyOutsideRectsDoNotReuseAnotherFrame() {
        fun visible(x: Float, y: Float, right: Float, bottom: Float) =
            GlassFirstFrame.overlapsSource(x, y, right, bottom, 720f, 1584f)
        assertFalse(visible(-100f, 5f, 0f, 15f))
        assertFalse(visible(720f, 5f, 740f, 15f))
        assertFalse(visible(0f, 1584f, 50f, 1600f))
        assertFalse(visible(50f, 50f, 50f, 60f))
        assertFalse(visible(50f, 50f, 60f, 49f))
        assertFalse(visible(Float.NaN, 5f, 10f, 10f))
        assertFalse(visible(2f, 5f, 10f, Float.POSITIVE_INFINITY))
        assertTrue(visible(719.5f, 1583f, 740f, 1590f))
    }

    @Test
    fun onlyMeasuredAttachedNotificationHostsCanStandInForEmptyBounds() {
        for (tag in listOf("notifCard", "swipe")) {
            assertTrue(GlassFirstFrame.canUseHost(tag, true, 240, 216))
            assertFalse(GlassFirstFrame.canUseHost(tag, false, 240, 216))
            assertFalse(GlassFirstFrame.canUseHost(tag, true, 0, 216))
            assertFalse(GlassFirstFrame.canUseHost(tag, true, 240, 0))
            assertFalse(GlassFirstFrame.canMatchBySize(tag))
        }
        assertFalse(GlassFirstFrame.canUseHost("map", true, 240, 216))
        assertFalse(GlassFirstFrame.canMatchBySize("seedling"))
        assertTrue(GlassFirstFrame.canMatchBySize("map"))
    }

    @Test
    fun notificationFirstAndCachedFramesUseTheSameWallpaperMapping() {
        val source = File("src/main/kotlin/com/coloros16/liquidglass/hook/BlurDrawHook.kt").readText()
        assertTrue(source.contains("if (notification) notificationBackdrop(screenRegionMap[id]) else null"))
        assertTrue(source.contains("val liveSnapshot = notificationBackdrop(entry) ?: screenSnapshot"))
        assertTrue(source.contains("resolveLiveSrcRect(entry, bounds, cg, liveSnapshot)"))
        assertTrue(source.contains("val currentBitmap = liveSnapshot?.bitmap"))
    }

    @Test
    fun notificationBuildUsesUncroppedCoordinatesBeforeClamp() {
        val source = File("src/main/kotlin/com/coloros16/liquidglass/hook/BlurDrawHook.kt").readText()
        assertTrue(source.contains("if (bounds == null || !bounds.isEmpty) return bounds"))
        assertTrue(source.contains("resolveRenderSource(id, liveRegion, notification)"))
        val resolve = source.substringAfter("private fun resolveRenderSource(").substringBefore("srcLeft = srcLeft.coerceIn")
        assertTrue(resolve.contains("GlassFirstFrame.overlapsSource("))
        assertTrue(resolve.contains("return RenderSource(snap.bitmap, srcRect,"))
        assertTrue(source.contains("resolveRenderSource(id, liveRegion, notification) ?: return null"))
    }
}
