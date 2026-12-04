package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 预览读系统壁纸的权限链：两条权限都要声明、都要有获取路径、失败要可见提示。 */
class AodWallpaperPermissionContractTest {

    private fun read(path: String): String = File(path).readText()

    @Test
    fun manifestDeclaresBothReadPermissions() {
        val manifest = read("src/main/AndroidManifest.xml")
        assertTrue(
            "壁纸读取需要旧存储权限（系统壁纸服务直接校验）",
            manifest.contains("android.permission.READ_EXTERNAL_STORAGE"),
        )
        assertTrue(
            "新系统上图片读取走 READ_MEDIA_IMAGES",
            manifest.contains("android.permission.READ_MEDIA_IMAGES"),
        )
    }

    @Test
    fun controllerGrantsLegacyPermissionAndRequestsMedia() {
        val source = read("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodDisplayController.kt")
        assertTrue(
            "旧存储权限界面无法授予，只能走 root",
            source.contains("pm grant") && source.contains("Manifest.permission.READ_EXTERNAL_STORAGE"),
        )
        assertTrue(
            "图片权限走系统弹窗申请",
            source.contains("Manifest.permission.READ_MEDIA_IMAGES") && source.contains("requestPermissions"),
        )
    }

    @Test
    fun activityForwardsPermissionResult() {
        val source = read("src/main/kotlin/com/coloros16/liquidglass/ui/SettingsActivity.kt")
        assertTrue("设置页需回传权限结果", source.contains("onRequestPermissionsResult"))
        assertTrue("请求码与控制器一致", source.contains("REQ_WALLPAPER_MEDIA"))
        assertTrue("结果交回预览控制器", source.contains("onWallpaperMediaResult"))
    }

    @Test
    fun failedAccessDoesNotRetryForever() {
        val source = read("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodDisplayController.kt")
        assertTrue(
            "补权限必须一次性，拒绝后不得反复申请",
            source.contains("WallpaperAccessPolicy.shouldRequest"),
        )
        assertTrue(
            "读取失败提示必须去重",
            source.contains("WallpaperAccessPolicy.shouldNotify"),
        )
    }

    @Test
    fun unreadableWallpaperIsVisibleToUser() {
        val controller = read("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodDisplayController.kt")
        assertTrue("取不到壁纸必须提示而不是静默", controller.contains("settings_aod_wallpaper_unreadable"))
        val strings = read("src/main/res/values/strings.xml")
        assertTrue(
            "提示文案需存在",
            strings.contains("name=\"settings_aod_wallpaper_unreadable\""),
        )
    }
}
