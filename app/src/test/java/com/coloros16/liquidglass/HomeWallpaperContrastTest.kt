package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.BrightnessGrid
import com.coloros16.liquidglass.engine.home.HomeLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 预览桌面按底图亮度选标签/Dock 配色：亮壁纸用深色变体，暗壁纸保持浅色。 */
class HomeWallpaperContrastTest {

    private fun preview(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt",
    ).readText()

    @Test
    fun brightnessThresholdSplitsAtHalfLuminance() {
        assertFalse(HomeLayout.isBrightWallpaper(0))
        assertFalse(HomeLayout.isBrightWallpaper(HomeLayout.WALLPAPER_BRIGHT_MIN_LUMINANCE - 1))
        assertTrue(HomeLayout.isBrightWallpaper(HomeLayout.WALLPAPER_BRIGHT_MIN_LUMINANCE))
        assertTrue(HomeLayout.isBrightWallpaper(255))
    }

    @Test
    fun brightWallpaperPicksDarkVariants() {
        assertEquals(HomeLayout.LABEL_COLOR_BRIGHT_WP, HomeLayout.labelColorFor(true))
        assertEquals(HomeLayout.HOTSEAT_FILL_BRIGHT_WP, HomeLayout.hotseatFillFor(true))
    }

    @Test
    fun darkWallpaperKeepsLightVariants() {
        assertEquals(HomeLayout.LABEL_COLOR_DARK_WP, HomeLayout.labelColorFor(false))
        assertEquals(HomeLayout.HOTSEAT_FILL_DARK_WP, HomeLayout.hotseatFillFor(false))
    }

    @Test
    fun variantsDifferInContrastDirection() {
        val lightLabel = BrightnessGrid.luminance(HomeLayout.LABEL_COLOR_DARK_WP)
        val darkLabel = BrightnessGrid.luminance(HomeLayout.LABEL_COLOR_BRIGHT_WP)
        assertTrue("浅壁纸标签应比亮壁纸标签更暗", darkLabel < lightLabel)
        val lightFill = BrightnessGrid.luminance(HomeLayout.HOTSEAT_FILL_DARK_WP)
        val darkFill = BrightnessGrid.luminance(HomeLayout.HOTSEAT_FILL_BRIGHT_WP)
        assertTrue("亮壁纸 Dock 底应比暗壁纸更深", darkFill < lightFill)
        assertNotEquals(HomeLayout.LABEL_COLOR_DARK_WP, HomeLayout.LABEL_COLOR_BRIGHT_WP)
        assertNotEquals(HomeLayout.HOTSEAT_FILL_DARK_WP, HomeLayout.HOTSEAT_FILL_BRIGHT_WP)
    }

    @Test
    fun previewSelectsVariantByBackdropBrightness() {
        val src = preview()
        assertTrue("标签色应走按亮度选色", src.contains("text.color = HomeLayout.labelColorFor("))
        assertTrue("Dock 底色应走按亮度选色", src.contains("fill.color = HomeLayout.hotseatFillFor("))
        assertFalse("预览不得再写死暗壁纸标签色", src.contains("HomeLayout.LABEL_COLOR_DARK_WP"))
        assertFalse("预览不得再写死暗壁纸 Dock 底色", src.contains("HomeLayout.HOTSEAT_FILL_DARK_WP"))
    }
}
