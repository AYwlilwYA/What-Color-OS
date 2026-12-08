package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 光栅图片独立设置页：三槽、选图裁剪旋转、双写存储、预览取 A/B。 */
class RasterMediaSettingsContractTest {

    private fun src(path: String): String = File(path).readText()

    private val pages = src("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodSettingsUi.kt")
    private val activity = src("src/main/kotlin/com/coloros16/liquidglass/ui/SettingsActivity.kt")
    private val binder = src("src/main/kotlin/com/coloros16/liquidglass/ui/aod/RasterMediaPage.kt")
    private val repo = src("src/main/kotlin/com/coloros16/liquidglass/ui/aod/RasterMediaRepository.kt")
    private val preview = src("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt")
    private val strings = src("src/main/res/values/strings.xml")

    @Test
    fun pageIsRegisteredAndReachable() {
        assertTrue(pages.contains("const val PAGE_LOCK_SP_MEDIA = \"lock-sp-media\""))
        assertTrue(pages.contains("PAGE_LOCK_SP_MEDIA,"))
        assertTrue(pages.contains("fun isCustomPage(id: String): Boolean = id == PAGE_LOCK_SP_MEDIA"))
        assertTrue(pages.contains("AodNavAction.Push(\"aodui/\$PAGE_LOCK_SP_MEDIA\")"))
        assertTrue(pages.contains("PAGE_LOCK_SP_MEDIA -> R.string.settings_aod_raster_media"))
        assertTrue(activity.contains("AodSettingsPages.isCustomPage(pageId) -> bindAodRasterMediaPage(view, pageId)"))
    }

    @Test
    fun threeSlotsWithCropAndRotate() {
        for (slot in listOf("SLOT_COVER", "SLOT_IMG1", "SLOT_IMG2")) {
            assertTrue("缺槽位 $slot", binder.contains("RasterMediaSlots.$slot"))
        }
        assertTrue(binder.contains("RasterCropDialog.show("))
        assertTrue(binder.contains("RasterMediaRepository.rotate("))
        assertTrue(binder.contains("RasterMediaRepository.encode("))
        assertTrue(binder.contains("settings_aod_raster_pick"))
        assertTrue(binder.contains("settings_aod_raster_crop"))
        assertTrue(binder.contains("settings_aod_raster_rotate"))
        assertTrue(binder.contains("settings_aod_raster_clear"))
        assertTrue(binder.contains("screenAspect()"))
    }

    @Test
    fun storageWritesLocalAndFramework() {
        assertTrue(repo.contains("Prefs.write(context).putString(RasterMediaSlots.PREFS_KEY, text)"))
        assertTrue(repo.contains("Prefs.remote(service).edit().putString(RasterMediaSlots.PREFS_KEY, text)"))
        assertTrue(repo.contains("const val MAX_WIDTH = 1080"))
        assertTrue(repo.contains("const val JPEG_QUALITY = 85"))
        assertTrue(repo.contains("Bitmap.CompressFormat.JPEG"))
    }

    @Test
    fun previewConsumesPairAndSettlesToFullQuality() {
        assertTrue(preview.contains("RasterMediaRepository.read(context)"))
        assertTrue(preview.contains("RasterGallery.images("))
        assertTrue(preview.contains("rasterGalleryBitmaps("))
        assertTrue(preview.contains("|m=\$rasterVersion|lq="))
        assertTrue(preview.contains("sourceB = second"))
        assertTrue(preview.contains("deriveSecond = second == null"))
        assertTrue(preview.contains("lowQuality = rasterLowQuality"))
        assertTrue(preview.contains("rasterSpring.setTarget(target)"))
        assertTrue(preview.contains("rasterMapper.progressOfFixed(angle, rasterGallerySize)"))
        assertTrue(preview.contains("Choreographer.getInstance().postFrameCallback(rasterTick)"))
        assertTrue("收敛帧回全画质", preview.contains("rasterMoving = running"))
    }

    @Test
    fun stringsAreDeclared() {
        for (key in listOf(
            "settings_aod_raster_media",
            "settings_aod_raster_media_desc",
            "settings_aod_raster_slot_cover",
            "settings_aod_raster_slot_img1",
            "settings_aod_raster_slot_img2",
            "settings_aod_raster_saved",
            "settings_aod_raster_local_only",
            "settings_aod_raster_crop_title",
        )) {
            assertTrue("缺字符串 $key", strings.contains("name=\"$key\""))
        }
    }
}
