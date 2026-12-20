package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 三态壁纸接管接线：AOD 走模块通道，锁屏/桌面写系统壁纸，入口一律相册直选。
 *
 * ui 层带 android 依赖不能在纯 JVM 加载，源码侧断言一律读文本。
 */
class AodWallpaperTakeoverContractTest {

    private fun src(path: String): String =
        File("src/main/kotlin/com/coloros16/liquidglass/$path").readText()

    @Test
    fun liveWallpaperConfirmsTheRequestedComponentOnly() {
        val activity = src("ui/SettingsActivity.kt")
        for (service in listOf("Lg2DWallpaperService", "Lg3DWallpaperService")) {
            assertTrue(activity.contains("wallpaperConfirmation($service::class.java)"))
        }
        val confirm = activity.substringAfter("private fun wallpaperConfirmation(")
            .substringBefore("private fun refreshWallpaperSourceText(")
        assertTrue(confirm.contains("WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER"))
        assertTrue(confirm.contains("WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this, service)"))
        assertFalse(confirm.contains("FLAG_ACTIVITY_NEW_TASK"))
        assertFalse(confirm.contains("ACTION_LIVE_WALLPAPER_CHOOSER"))
        assertTrue(confirm.contains("manager.wallpaperInfo?.component == target"))
        assertTrue(confirm.contains("manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK)?.component == target"))
        assertTrue(confirm.contains("else -> R.string.wp_live_unconfirmed"))
    }

    @Test
    fun eachStateCarriesItsOwnWallpaperTarget() {
        val ui = src("ui/aod/AodSettingsUi.kt")
        for (state in listOf("AOD", "LOCK", "HOME")) {
            assertTrue(
                "$state 页壁纸行必须带目标态",
                ui.contains("AodNavAction.PickWallpaper(SceneState.$state)"),
            )
        }
        assertTrue("回调按目标态分发", ui.contains("picker(action.state)"))
    }

    @Test
    fun lockAndHomeWriteSystemWallpaperWithBackup() {
        val activity = src("ui/SettingsActivity.kt")
        val separator = src("ui/aod/LockWallpaperSeparator.kt")
        assertTrue("锁屏写 FLAG_LOCK", activity.contains("applySystemWallpaper(uri, WallpaperManager.FLAG_LOCK, \"lock\")"))
        assertTrue("桌面写 FLAG_SYSTEM", activity.contains("applySystemWallpaper(uri, WallpaperManager.FLAG_SYSTEM, \"home\")"))
        assertTrue("跟随锁屏同时写桌面", activity.contains("if (flag == WallpaperManager.FLAG_LOCK && follow)"))
        assertTrue("写前备份原壁纸", activity.contains("backupWallpaper(flag, label)"))
        assertTrue("备份落到私有目录", separator.contains("\"wallpaper-backup\""))
        assertTrue("真写系统壁纸", activity.contains("setBitmap(bmp, null, true, flags)"))
        assertTrue("优先拷原始壁纸文件", separator.contains("wm.getWallpaperFile(flag)"))
        assertTrue("拿不到原图要留诊断", separator.contains("wallpaper backup skipped state="))
    }

    /** 阳性对照：只改模块键不写系统壁纸 ⇒ 锁屏/桌面仍是旧图（用户报的现状）。 */
    @Test
    fun positiveControlModuleOnlyLeavesSystemWallpaper() {
        val activity = src("ui/SettingsActivity.kt")
        assertFalse(
            "不得退回只存 aodPhoto 的旧链",
            activity.contains("SceneState.LOCK -> {\n                pendingAodPhotoFrame = false\n                importAodPhoto(uri)"),
        )
    }

    @Test
    fun wallpaperPickerGoesToGalleryNotSystemPicker() {
        val activity = src("ui/SettingsActivity.kt")
        assertTrue("壁纸入口用 ACTION_PICK", activity.contains("Intent(Intent.ACTION_PICK, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI)"))
        assertFalse("不得再用系统壁纸设置页", activity.contains("Intent.ACTION_SET_WALLPAPER"))
        val ui = src("ui/aod/AodSettingsUi.kt")
        assertFalse("Aod 页也不得再用系统壁纸设置页", ui.contains("Intent.ACTION_SET_WALLPAPER"))
    }

    @Test
    fun aodBackdropFollowsLockWallpaper() {
        val world = src("hook/aod/AodWorldLayer.kt")
        assertTrue("优先锁屏壁纸", world.contains("wm.getWallpaperId(WallpaperManager.FLAG_LOCK)"))
        assertTrue("未分设时回退桌面壁纸", world.contains("if (lockId > 0) WallpaperManager.FLAG_LOCK else WallpaperManager.FLAG_SYSTEM"))
        assertTrue("判重键带壁纸 id", world.contains("lockKey != wallpaperId"))
        assertTrue("桌面图独立缓存", world.contains("homeWallpaperId"))
        assertTrue("解码按同一面取", world.contains("wm.getWallpaperFile(flag)"))
    }

    /** 相册结果链不得带 NEW_TASK：跨任务启动会让 startActivityForResult 收不到结果（实测回 CANCELED）。 */
    @Test
    fun galleryResultIntentMustNotLandInNewTask() {
        val activity = src("ui/SettingsActivity.kt")
        assertFalse(
            "取结果用的相册 intent 不得加 NEW_TASK",
            activity.contains(
                "MediaStore.Images.Media.EXTERNAL_CONTENT_URI)\n" +
                    "            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)",
            ),
        )
        assertTrue("两处直选都要打开相册", activity.contains("wallpaperGalleryLauncher.launch(gallery)"))
        assertTrue("AOD 照片也走相册", activity.contains("aodGalleryLauncher.launch(gallery)"))
    }

    /** 结果被丢弃时必须留诊断，否则「选了没反应」无从定位。 */
    @Test
    fun droppedPickResultIsLogged() {
        val activity = src("ui/SettingsActivity.kt")
        assertTrue(activity.contains("wallpaper pick dropped state="))
        assertTrue(activity.contains("aod photo pick dropped code="))
    }

    /** 选了图必须能撤销：清 aod_photo 并同步，否则残留照片一直压过系统壁纸。 */
    @Test
    fun aodStylePhotoCanBeClearedBackToFollow() {
        val ui = src("ui/aod/AodSettingsUi.kt")
        assertTrue("壁纸页挂清除项", ui.contains("AodItem.ClearStylePhoto"))
        assertTrue("声明清除控件", ui.contains("object ClearStylePhoto : AodItem()"))
        assertTrue("只在选过图时显示", ui.contains("if (settings.aodPhoto.isNotEmpty())"))
        assertTrue("清空配置键", ui.contains("settings.aodPhoto = \"\""))
        assertFalse("清除仅解绑定，保留其他配置的图片", ui.contains("AodPhotoChannel.fileFor(context, AodPhotoChannel.SLOT_STYLE).delete()"))
        assertTrue("清完走统一落盘+同步", ui.contains("persist()\n                        Toast.makeText("))
        assertTrue("留诊断", ui.contains("aod style photo cleared"))
        val display = src("ui/aod/AodDisplayController.kt")
        assertTrue("面板常开选图后要能刷新清单", display.contains("fun refreshSettingsPanel()"))
        val activity = src("ui/SettingsActivity.kt")
        assertTrue("导入完成即刷新面板", activity.contains("display?.refreshSettingsPanel()"))
        val strings = File("src/main/res/values/strings.xml").readText()
        assertTrue("有可见入口文案", strings.contains("settings_aod_wallpaper_clear_photo"))
        assertTrue("有清除完成提示", strings.contains("settings_aod_wallpaper_cleared"))
    }
}
