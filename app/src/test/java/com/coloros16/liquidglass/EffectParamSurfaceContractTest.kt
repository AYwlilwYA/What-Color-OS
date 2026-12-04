package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 参数滑杆不留「只有 UI 无渲染」的空档。
 *
 * 现役壁纸效果都是静态配方，没有可调速度的动画量：`lock.wp.speed` 在 hook / 预览
 * 都没有消费点，界面就不该摆这条滑杆。特殊效果的速度有真实消费（陀螺仪驱动），保留。
 */
class EffectParamSurfaceContractTest {

    private val ui =
        File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodSettingsUi.kt").readText()

    @Test
    fun wallpaperSpeedSliderIsNotSurfaced() {
        val branch = ui.substring(ui.indexOf("EffectKind.LOCK_WALLPAPER ->"))
            .substringBefore("EffectKind.LOCK_SPECIAL ->")
        assertFalse("壁纸类参数不再提供速度", branch.contains("LOCK_WP_SPEED"))
        assertTrue("壁纸类仍要有强度", branch.contains("LOCK_WP_INTENSITY"))
    }

    @Test
    fun advancedWallpaperGroupHasNoSpeedRow() {
        val group = ui.substring(ui.indexOf("settings_aod_advanced_group_lock_wp"))
            .substringBefore("settings_aod_advanced_group_lock_sp")
        assertFalse("高级设置壁纸组不再摆速度滑杆", group.contains("LOCK_WP_SPEED"))
        assertTrue(group.contains("LOCK_WP_INTENSITY"))
    }


    @Test
    fun iconStaggerSliderIsNotSurfaced() {
        val branch = ui.substring(ui.indexOf("EffectKind.HOME_ICON ->"))
            .substringBefore("EffectKind.AOD_STYLE ->")
        assertFalse("整组网格模型没有逐图标相位，错峰不摆滑杆", branch.contains("HOME_ICON_STAGGER"))
        assertTrue(branch.contains("HOME_ICON_DURATION"))
        assertTrue(branch.contains("HOME_ICON_TRAVEL"))
    }

    @Test
    fun specialSpeedSliderStays() {
        val branch = ui.substring(ui.indexOf("EffectKind.LOCK_SPECIAL ->"))
            .substringBefore("EffectKind.HOME_TRANSITION ->")
        assertTrue("特殊效果速度有真实消费，必须保留", branch.contains("LOCK_SP_SPEED"))
    }
}
