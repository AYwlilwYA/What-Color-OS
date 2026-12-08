package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.EffectAreaPolicy
import com.coloros16.liquidglass.engine.effect.EffectCatalog
import com.coloros16.liquidglass.engine.effect.EffectSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 特殊效果作用范围：auto 按族默认，显式值优先，自定义缺失退整屏。 */
class EffectAreaPolicyTest {

    @Test
    fun familyOfMapsSpecialIds() {
        assertEquals(EffectAreaPolicy.Family.LIQUID, EffectAreaPolicy.familyOf(EffectCatalog.LOCK_SP_LIQUID))
        assertEquals(EffectAreaPolicy.Family.RASTER, EffectAreaPolicy.familyOf(EffectCatalog.LOCK_SP_LENTICULAR))
        for (id in listOf(
            EffectCatalog.LOCK_SP_FLASH_CARD,
            EffectCatalog.LOCK_SP_FLASH_CARD_D2,
            EffectCatalog.LOCK_SP_FLASH_CARD_D3,
            EffectCatalog.LOCK_SP_FLASH_CARD_D4,
            EffectCatalog.LOCK_SP_FLASH_CARD_D5,
        )) {
            assertEquals(EffectAreaPolicy.Family.FLASH, EffectAreaPolicy.familyOf(id))
        }
        assertEquals(EffectAreaPolicy.Family.OTHER, EffectAreaPolicy.familyOf(null))
        assertEquals(EffectAreaPolicy.Family.OTHER, EffectAreaPolicy.familyOf(EffectCatalog.LOCK_SP_BOKEH))
    }

    @Test
    fun autoUsesFamilyDefaults() {
        assertEquals(
            EffectAreaPolicy.Kind.SUBJECT,
            EffectAreaPolicy.kindOf(EffectSettings.AREA_AUTO, EffectAreaPolicy.Family.LIQUID),
        )
        assertEquals(
            EffectAreaPolicy.Kind.CUSTOM,
            EffectAreaPolicy.kindOf(EffectSettings.AREA_AUTO, EffectAreaPolicy.Family.FLASH),
        )
        assertEquals(
            EffectAreaPolicy.Kind.FULL,
            EffectAreaPolicy.kindOf(EffectSettings.AREA_AUTO, EffectAreaPolicy.Family.RASTER),
        )
        assertEquals(
            EffectAreaPolicy.Kind.FULL,
            EffectAreaPolicy.kindOf(EffectSettings.AREA_AUTO, EffectAreaPolicy.Family.OTHER),
        )
    }

    @Test
    fun explicitAreaWinsOverFamilyDefault() {
        assertEquals(
            EffectAreaPolicy.Kind.BACKGROUND,
            EffectAreaPolicy.kindOf(EffectSettings.AREA_BACKGROUND, EffectAreaPolicy.Family.LIQUID),
        )
        assertEquals(
            EffectAreaPolicy.Kind.FULL,
            EffectAreaPolicy.kindOf(EffectSettings.AREA_FULL, EffectAreaPolicy.Family.FLASH),
        )
        assertEquals(
            EffectAreaPolicy.Kind.SUBJECT,
            EffectAreaPolicy.kindOf(EffectSettings.AREA_SUBJECT, EffectAreaPolicy.Family.RASTER),
        )
    }

    @Test
    fun unknownAreaFallsBackToFamilyDefault() {
        assertEquals(
            EffectAreaPolicy.Kind.SUBJECT,
            EffectAreaPolicy.kindOf("diagonal", EffectAreaPolicy.Family.LIQUID),
        )
        assertEquals(
            EffectAreaPolicy.Kind.FULL,
            EffectAreaPolicy.kindOf(null, EffectAreaPolicy.Family.OTHER),
        )
    }

    @Test
    fun needsMaskOnlyForNonFull() {
        assertTrue(EffectAreaPolicy.needsMask(EffectSettings.AREA_SUBJECT, EffectAreaPolicy.Family.OTHER))
        assertTrue(EffectAreaPolicy.needsMask(EffectSettings.AREA_BACKGROUND, EffectAreaPolicy.Family.OTHER))
        assertTrue(EffectAreaPolicy.needsMask(EffectSettings.AREA_CUSTOM, EffectAreaPolicy.Family.OTHER))
        assertFalse(EffectAreaPolicy.needsMask(EffectSettings.AREA_FULL, EffectAreaPolicy.Family.OTHER))
        assertFalse(EffectAreaPolicy.needsMask(EffectSettings.AREA_AUTO, EffectAreaPolicy.Family.RASTER))
    }

    @Test
    fun customWithoutAssetFallsBackToFull() {
        assertEquals(
            EffectAreaPolicy.Kind.FULL,
            EffectAreaPolicy.effectiveKind(EffectSettings.AREA_CUSTOM, EffectAreaPolicy.Family.FLASH, false),
        )
        assertEquals(
            EffectAreaPolicy.Kind.CUSTOM,
            EffectAreaPolicy.effectiveKind(EffectSettings.AREA_CUSTOM, EffectAreaPolicy.Family.FLASH, true),
        )
        // auto 闪卡默认 custom，同样遵守「无蒙版退整屏」。
        assertEquals(
            EffectAreaPolicy.Kind.FULL,
            EffectAreaPolicy.effectiveKind(EffectSettings.AREA_AUTO, EffectAreaPolicy.Family.FLASH, false),
        )
    }

    @Test
    fun legacyOverloadsUseOtherFamily() {
        assertEquals(EffectAreaPolicy.Kind.SUBJECT, EffectAreaPolicy.kindOf(EffectSettings.AREA_SUBJECT))
        assertEquals(EffectAreaPolicy.Kind.FULL, EffectAreaPolicy.kindOf(EffectSettings.AREA_AUTO))
        assertFalse(EffectAreaPolicy.needsMask(EffectSettings.AREA_AUTO))
        assertEquals(EffectAreaPolicy.Kind.FULL, EffectAreaPolicy.effectiveKind(EffectSettings.AREA_CUSTOM, false))
    }
}
