package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 预览底图必须按态取系统壁纸：息屏/锁屏跟锁屏壁纸、桌面跟桌面壁纸，与 hook 同口径。 */
class PreviewWallpaperPerStateContractTest {

    private fun src(path: String): String =
        File("src/main/kotlin/com/coloros16/liquidglass/$path").readText()

    @Test
    fun controllerReadsLockAndHomeWallpapers() {
        val c = src("ui/aod/AodDisplayController.kt")
        assertTrue("按 id 判断是否分设锁屏壁纸", c.contains("getWallpaperId(WallpaperManager.FLAG_LOCK)"))
        assertTrue("桌面侧取系统壁纸 id", c.contains("getWallpaperId(WallpaperManager.FLAG_SYSTEM)"))
        assertTrue("未分设锁屏壁纸时回退桌面壁纸", c.contains("?: home"))
        assertTrue("两张一起交给预览", c.contains("preview.setWallpapers(set.lock, set.home, set.sources)"))
        assertFalse("不得再只读一张默认壁纸", c.contains("wm.getDrawable()"))
    }

    @Test
    fun controllerRefreshesOnlyWhenModuleImagesChange() {
        val c = src("ui/aod/AodDisplayController.kt")
        val refresh = c.substringAfter("private fun refreshWallpapersIfChanged()").substringBefore("private fun obtainWallpaperAccess")
        assertTrue("换样式或回页时核对模块图源", refresh.contains("loadedImages == imageSources()"))
        assertFalse("已有模块图时不再跟随系统壁纸编号", refresh.contains("getWallpaperId"))
        assertTrue("重读走统一入口", refresh.contains("reloadWallpaper()"))
        val read = c.substringAfter("private fun readWallpapers(")
        assertTrue("模块图存在时在系统读取前返回",
            read.indexOf("return WallpaperSet(lock, home, images.lock") in 0 until read.indexOf("WallpaperManager.getInstance(context)"))
    }

    @Test
    fun previewPicksWallpaperByState() {
        val p = src("ui/aod/AodPreviewView.kt")
        assertTrue("预览持有桌面侧壁纸", p.contains("private var homeWallpaper: Bitmap?"))
        assertTrue("按态取图", p.contains("SceneState.HOME -> homeWallpaper ?: wallpaper"))
        assertTrue("世界层/亮度信号：桌面静止取桌面壁纸", p.contains("e == null && scene == SceneState.HOME"))
        assertTrue("边内底图交叉淡出", p.contains("private fun drawTargetWallpaper("))
        assertTrue("目标态可见度复用分层真值", p.contains("private fun destinationAlpha(e: TransitionEdge): Float"))
        assertTrue("非场景底图参与换源", p.contains("drawTargetWallpaper(canvas, w, h, zoom, 0f, 0f, bitmap)"))
        assertTrue("场景底图参与换源", p.contains("drawTargetWallpaper(canvas, w, h, wallpaperZoom(), 0f, 0f, backdrop)"))
    }

    @Test
    fun previewLogsWhichWallpaperSide() {
        val p = src("ui/aod/AodPreviewView.kt")
        assertTrue("诊断区分锁屏侧/桌面侧", p.contains("bmp === wallpaper -> \"lock\""))
        assertTrue("两侧同一张时如实标注", p.contains("bmp === wallpaper && bmp === homeWallpaper -> \"both\""))
        assertTrue("诊断字段落日志", p.contains("side=\$side"))
    }

    @Test
    fun fallbackFillsMissingSide() {
        val p = src("ui/aod/AodPreviewView.kt")
        assertTrue("单张入口仍可用", p.contains("fun setWallpaper(bitmap: Bitmap?) = setWallpapers(bitmap, bitmap)"))
        assertTrue("缺一侧互相回退", p.contains("wallpaper = lock ?: home") && p.contains("homeWallpaper = home ?: lock"))
        assertTrue("底层能力位按实际壁纸判", p.contains("useSystemWallpaper, wallpaperHere != null"))
    }
}
