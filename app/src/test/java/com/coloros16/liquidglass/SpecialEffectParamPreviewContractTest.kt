package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 特殊效果强度与陀螺仪灵敏度：预览侧独立消费，不再借壁纸强度。 */
class SpecialEffectParamPreviewContractTest {

    private fun src(path: String): String = File(path).readText()

    private val preview = src("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt")
    private val controller = src("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodDisplayController.kt")
    private val catalog = src("src/main/kotlin/com/coloros16/liquidglass/engine/effect/EffectCatalog.kt")

    @Test
    fun previewExposesSeparateIntensityAndGain() {
        assertTrue(preview.contains("var lockSpecialIntensity"))
        assertTrue(preview.contains("var lockSpecialGyroGain"))
        assertTrue(preview.contains("rasterMapper.gain = lockSpecialGyroGain"))
    }

    @Test
    fun specialRenderersConsumeSpecialIntensity() {
        assertTrue(preview.contains("val wpIntensity = lockWallpaperIntensity"))
        assertTrue(preview.contains("val spIntensity = effectiveSpecialIntensity()"))
        assertTrue(preview.contains("liquid -> LiquidEffectRenderer.render("))
        assertTrue(preview.contains("wallBase, tw, th, spIntensity,"))
        assertTrue(preview.contains("mask = effectiveMask"))
        assertTrue(preview.contains("EffectAreaPolicy.Kind.SUBJECT -> liquidMaskFor(wallBase, tw, th)"))
        assertTrue(preview.contains("source, tw, th, spIntensity,"))
        assertTrue(preview.contains("FlashCardEffectRenderer.renderD2(wallBase, tw, th, spIntensity)"))
        assertTrue(preview.contains("FlashCardEffectRenderer.renderD5("))
        assertTrue(preview.contains("MeizuGlassRenderer.render("))
        assertTrue(preview.contains("meizuBase, meizu, tw, th, wpIntensity"))
        assertTrue(preview.contains("|\$spIntensity|"))
    }

    @Test
    fun liquidMaskIsCachedByBackdrop() {
        assertTrue(preview.contains("if (key == liquidMaskKey) return liquidMaskCache"))
        assertTrue(preview.contains("liquidMaskKey = key"))
        assertTrue(preview.contains("AiunitMattingSource.ensureInstalled(context)"))
    }

    @Test
    fun controllerFeedsBothParams() {
        assertTrue(controller.contains("preview.lockSpecialIntensity ="))
        assertTrue(controller.contains("EffectParams.LOCK_SP_INTENSITY) / 100f"))
        assertTrue(controller.contains("preview.lockSpecialGyroGain ="))
        assertTrue(controller.contains("EffectParams.LOCK_SP_GYRO_GAIN) / 100f"))
    }

    @Test
    fun lenticularRequiresGyro() {
        val at = catalog.indexOf("LOCK_SP_LENTICULAR, EffectKind.LOCK_SPECIAL")
        assertTrue(at >= 0)
        val block = catalog.substring(at, catalog.indexOf("),", at) + 2)
        assertTrue(block.contains("requiresGyro = true"))
    }
}
