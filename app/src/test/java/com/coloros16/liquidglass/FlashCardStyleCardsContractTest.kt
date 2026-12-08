package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 闪卡 d2/d3/d4/d5 字符串、缩略图与预览分派契约。 */
class FlashCardStyleCardsContractTest {

    private fun src(path: String): String = File(path).readText()

    private val strings = src("src/main/res/values/strings.xml")
    private val thumb = src("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodEffectThumbView.kt")
    private val preview = src("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt")

    @Test
    fun catalogStyleNamesAreDeclared() {
        for (key in listOf(
            "effect_lock_sp_flash_card_d2",
            "effect_lock_sp_flash_card_d3",
            "effect_lock_sp_flash_card_d4",
            "effect_lock_sp_flash_card_d5",
        )) {
            assertTrue("缺字符串 $key", strings.contains("name=\"$key\""))
        }
    }

    @Test
    fun thumbnailsCoverImplementedStyles() {
        assertTrue(thumb.contains("EffectCatalog.LOCK_SP_FLASH_CARD_D2 -> flashGlow(canvas, w, h)"))
        assertTrue(thumb.contains("EffectCatalog.LOCK_SP_FLASH_CARD_D3 -> flashBeam(canvas, w, h)"))
        assertTrue(thumb.contains("EffectCatalog.LOCK_SP_FLASH_CARD_D4 -> flashParticles(canvas, w, h)"))
        assertTrue(thumb.contains("EffectCatalog.LOCK_SP_FLASH_CARD_D5 -> flashSpot(canvas, w, h)"))
    }

    @Test
    fun previewDispatchesEachRenderer() {
        assertTrue(preview.contains("FlashCardEffectRenderer.renderD2(wallBase, tw, th, spIntensity)"))
        assertTrue(preview.contains("FlashCardEffectRenderer.renderD3(wallBase, tw, th, spIntensity)"))
        assertTrue(preview.contains("FlashCardEffectRenderer.renderD4(wallBase, tw, th, spIntensity)"))
        assertTrue(preview.contains("FlashCardEffectRenderer.renderD5("))
        assertTrue(preview.contains("wallBase, tw, th, spIntensity,"))
        for (id in listOf("D2", "D3", "D4", "D5")) {
            assertTrue("守卫缺 $id", preview.contains("sp == EffectCatalog.LOCK_SP_FLASH_CARD_$id"))
        }
    }

    @Test
    fun implementedD4IsWired() {
        assertTrue(preview.contains("LOCK_SP_FLASH_CARD_D4"))
        assertTrue(thumb.contains("LOCK_SP_FLASH_CARD_D4"))
        assertTrue(strings.contains("name=\"effect_lock_sp_flash_card_d4\""))
    }
}
