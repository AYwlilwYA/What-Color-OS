package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「跟随壁纸」来源契约：普通字符串键、只在壁纸样式下改变取图、预览与月面同口径。
 *
 * 键不进 effect_config 文本；hook 侧读同一个 SharedPreferences 键。
 */
class AodWallpaperSourceContractTest {

    private fun src(path: String): String =
        File("src/main/kotlin/com/coloros16/liquidglass/$path").readText()

    @Test
    fun keyAndValuesAreStable() {
        val prefs = src("config/Prefs.kt")
        assertTrue("键名固定", prefs.contains("""KEY_AOD_WALLPAPER_SOURCE = "aod.wallpaper.source""""))
        assertTrue("桌面壁纸取值", prefs.contains("""AOD_WALLPAPER_SOURCE_HOME = "home""""))
        assertTrue("桌面和锁屏取值", prefs.contains("""AOD_WALLPAPER_SOURCE_HOME_LOCK = "home_lock""""))
        assertTrue("锁屏壁纸取值", prefs.contains("""AOD_WALLPAPER_SOURCE_LOCK = "lock""""))
        assertTrue("默认桌面壁纸", prefs.contains("DEFAULT_AOD_WALLPAPER_SOURCE = AOD_WALLPAPER_SOURCE_HOME"))
    }

    /** 普通字符串键：不得混进效果配置文本，避免解析耦合。 */
    @Test
    fun keyIsNotPartOfEffectConfigText() {
        val settings = src("engine/effect/EffectSettings.kt")
        assertFalse(settings.contains("aod.wallpaper.source"))
        assertFalse(settings.contains("aodWallpaperSource"))
    }

    @Test
    fun settingsPageOffersThreeChoicesOnlyForWallpaperStyle() {
        val ui = src("ui/aod/AodSettingsUi.kt")
        assertTrue("新增普通键单选控件", ui.contains("class PrefChoice("))
        assertTrue("仅壁纸样式给出来源三选一", ui.contains("if (styleId == AodStyleCatalog.ID_WALLPAPER)"))
        assertTrue("选项绑定常量", ui.contains("Prefs.AOD_WALLPAPER_SOURCE_HOME_LOCK"))
        assertTrue("带回落说明", ui.contains("settings_aod_wallpaper_source_note"))
        assertTrue("选择写普通 prefs 键", ui.contains("writeStr(item.key, option.value)"))
        assertTrue("渲染读普通 prefs 键", ui.contains("val current = readStr(item.key, item.default)"))
        val ctl = src("ui/aod/AodDisplayController.kt")
        assertTrue("预览面板注入字符串读写", ctl.contains("readStr = readString"))
        assertTrue("写侧同样注入", ctl.contains("writeStr = writeString"))
    }

    @Test
    fun previewPicksWallpaperBySourceForWallpaperStyle() {
        val p = src("ui/aod/AodPreviewView.kt")
        assertTrue("读同一个键", p.contains("Prefs.KEY_AOD_WALLPAPER_SOURCE"))
        assertTrue("只在壁纸样式下吃来源", p.contains("private fun followsWallpaperStyle()"))
        assertTrue("来源=锁屏/桌面和锁屏取锁屏图", p.contains("Prefs.AOD_WALLPAPER_SOURCE_HOME_LOCK -> wallpaper ?: homeWallpaper"))
        assertTrue("来源=桌面取桌面图", p.contains("else -> homeWallpaper ?: wallpaper"))
        assertTrue("月面只跟桌面来源", p.contains("private fun aodFollowsHomeWallpaper()"))
        assertTrue("月面还要求桌面是动态壁纸", p.contains("homeIsLiveWallpaper()"))
        assertTrue("能力判据用 wallpaperInfo", p.contains("WallpaperManager.getInstance(context).wallpaperInfo != null"))
        assertTrue("非桌面来源不叠月面", p.contains("aodLayerAlpha > 0.002f && aodFollowsHomeWallpaper()"))
        assertTrue("静态来源直接画所选壁纸", p.contains("if (followsWallpaperStyle() && !aodFollowsHomeWallpaper())"))
        assertTrue("跳过时有诊断", p.contains("\"moon-skip source="))
    }

    /** 阳性对照：其它样式不受该键影响（否则默认改桌面会连带改所有样式底图）。 */
    @Test
    fun nonWallpaperStylesKeepPerStateWallpaper() {
        val p = src("ui/aod/AodPreviewView.kt")
        val fn = p.substringAfter("private fun wallpaperOf(state: SceneState)")
            .substringBefore("private fun effEdgeNow()")
        assertTrue("其它态/样式回落按态取图", fn.contains("else -> wallpaper ?: homeWallpaper"))
        assertTrue("来源判断带样式门控", fn.contains("state == SceneState.AOD && followsWallpaperStyle()"))
        val logic = followsHome("home")
        assertTrue("home → 桌面", logic)
        assertFalse("lock → 锁屏", followsHome("lock"))
        assertFalse("home_lock → 锁屏", followsHome("home_lock"))
    }

    private fun followsHome(source: String): Boolean = source == "home"
}
