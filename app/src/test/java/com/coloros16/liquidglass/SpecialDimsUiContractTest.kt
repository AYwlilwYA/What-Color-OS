package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 特殊效果四维度 UI 接线契约（第529轮审计 → 530轮引擎消费 → 本轮 UI）。
 *
 * 只在源码层断言入口与消费点存在，防止 UI 入口与引擎/预览各接一半。
 */
class SpecialDimsUiContractTest {

    private fun src(path: String): String =
        File("src/main/kotlin/com/coloros16/liquidglass/$path").readText()

    private val ui by lazy { src("ui/aod/AodSettingsUi.kt") }
    private val preview by lazy { src("ui/aod/AodPreviewView.kt") }
    private val controller by lazy { src("ui/aod/AodDisplayController.kt") }
    private val editor by lazy { src("ui/aod/EffectMaskEditor.kt") }
    private val repository by lazy { src("ui/aod/SpecialAssetRepository.kt") }
    private val factory by lazy { src("ui/aod/SpecialPatternFactory.kt") }

    @Test
    fun lockEffectPageExposesAreaMaskAndPattern() {
        assertTrue("锁屏效果页有作用范围入口", ui.contains("AodItem.SpecialArea("))
        assertTrue("锁屏效果页有蒙版编辑入口", ui.contains("AodItem.SpecialMask"))
        assertTrue("锁屏效果页有 D5 图案入口", ui.contains("AodItem.FlashPattern("))
        for (area in listOf("AREA_AUTO", "AREA_CUSTOM", "AREA_SUBJECT", "AREA_BACKGROUND", "AREA_FULL")) {
            assertTrue("作用范围缺 $area", ui.contains("EffectSettings.$area"))
        }
        assertTrue("范围只在液态/闪卡/光栅显示", ui.contains("EffectAreaPolicy.familyOf"))
    }

    @Test
    fun previewConsumesAreaAndSpecialAssets() {
        assertTrue("预览按同一判定取范围", preview.contains("EffectAreaPolicy.kindOf(lockSpecialArea"))
        assertTrue("自定义蒙版走共享解码", preview.contains("SpecialAssetLoader.mask(effectMaskText"))
        assertTrue("闪卡/光栅逐像素回混", preview.contains("blendAreaMask(wallBase, result, effectiveMask)"))
        assertTrue("D5 传图案纹理", preview.contains("SpecialAssetLoader.pattern(effectPatternText)"))
        assertTrue("图案参数下传渲染器", preview.contains("pattern = pattern?.pixels"))
        assertTrue("范围/素材参与重建键", preview.contains("|ar=\$lockSpecialArea|mk="))
    }

    @Test
    fun controllerFeedsPreviewAndReadsAssetPrefs() {
        assertTrue("预览拿到 specialArea", controller.contains("preview.lockSpecialArea = effects.specialArea"))
        assertTrue("预览读蒙版 prefs", controller.contains("Prefs.KEY_EFFECT_SPECIAL_MASK"))
        assertTrue("预览读图案 prefs", controller.contains("Prefs.KEY_EFFECT_SPECIAL_PATTERN"))
    }

    @Test
    fun maskSaveGoesThroughSharedRepository() {
        assertTrue("画笔页保存走仓库", editor.contains("SpecialAssetRepository.writeMask"))
        assertTrue("初始蒙版走仓库", editor.contains("SpecialAssetRepository.readMask"))
        assertTrue("仓库写蒙版键", repository.contains("Prefs.KEY_EFFECT_SPECIAL_MASK"))
        assertTrue("仓库写图案键", repository.contains("Prefs.KEY_EFFECT_SPECIAL_PATTERN"))
        assertTrue("蒙版导出不透明灰度", repository.contains("forceOpaque = true"))
        assertTrue("双写本地与框架", repository.contains("Prefs.remote(service)"))
        assertTrue("已保存蒙版可清除", ui.contains("SpecialAssetRepository.clearMask(context)"))
    }

    @Test
    fun reservedSwitchIsDisabledNotDead() {
        assertTrue("预留开关显式禁用", ui.contains("enabled = false"))
        assertTrue("禁用原因可见", ui.contains("settings_aod_home_aod_independent_unimplemented"))
    }

    @Test
    fun patternsAreSelfDrawnNotVendorAssets() {
        for (token in listOf("self_dot", "self_star", "self_heart", "self_ring")) {
            assertTrue("内置图案缺 $token", factory.contains(token))
        }
        assertFalse("不得引用官方 d5 图案名", factory.contains("d5_pattern_"))
        assertTrue("图案上传走仓库", ui.contains("SpecialAssetRepository.writePattern"))
    }
}
