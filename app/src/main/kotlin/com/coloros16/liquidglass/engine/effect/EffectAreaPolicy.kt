package com.coloros16.liquidglass.engine.effect

import java.util.Locale

/**
 * 特殊效果作用范围：把配置里的 `special_area` 翻成渲染侧要用的掩码口径。
 *
 * - `auto`：按效果族默认（液态主体 / 闪卡自定义 / 光栅全图），与原版族默认一致；
 * - `full`：整屏生效，不取掩码；
 * - `subject`：只在主体（抠图白色区）生效；
 * - `background`：主体取反；
 * - `custom`：用户手绘/框选的蒙版，缺失时退整屏。
 */
object EffectAreaPolicy {

    enum class Kind { FULL, SUBJECT, BACKGROUND, CUSTOM }

    /** 效果族：决定 `auto` 的默认范围。 */
    enum class Family { LIQUID, FLASH, RASTER, OTHER }

    fun familyOf(specialId: String?): Family = when (specialId) {
        EffectCatalog.LOCK_SP_LIQUID -> Family.LIQUID
        EffectCatalog.LOCK_SP_LENTICULAR -> Family.RASTER
        EffectCatalog.LOCK_SP_FLASH_CARD,
        EffectCatalog.LOCK_SP_FLASH_CARD_D2,
        EffectCatalog.LOCK_SP_FLASH_CARD_D3,
        EffectCatalog.LOCK_SP_FLASH_CARD_D4,
        EffectCatalog.LOCK_SP_FLASH_CARD_D5,
        -> Family.FLASH
        else -> Family.OTHER
    }

    /** 原版族默认：液态=主体、闪卡=自定义、光栅=全图（`VivoOptions.area`）。 */
    fun defaultKind(family: Family): Kind = when (family) {
        Family.LIQUID -> Kind.SUBJECT
        Family.FLASH -> Kind.CUSTOM
        Family.RASTER, Family.OTHER -> Kind.FULL
    }

    fun kindOf(area: String?, family: Family): Kind = when (area?.lowercase(Locale.ROOT)) {
        EffectSettings.AREA_SUBJECT -> Kind.SUBJECT
        EffectSettings.AREA_BACKGROUND -> Kind.BACKGROUND
        EffectSettings.AREA_CUSTOM -> Kind.CUSTOM
        EffectSettings.AREA_FULL -> Kind.FULL
        else -> defaultKind(family)
    }

    fun kindOf(area: String?): Kind = kindOf(area, Family.OTHER)

    /** 范围是否需要掩码；`full` 不需要，其它都要。 */
    fun needsMask(area: String?, family: Family): Boolean = kindOf(area, family) != Kind.FULL

    fun needsMask(area: String?): Boolean = needsMask(area, Family.OTHER)

    /** 自定义蒙版缺失（无素材或解码失败）时退回整屏，避免效果整块消失。 */
    fun effectiveKind(area: String?, family: Family, customMaskAvailable: Boolean): Kind {
        val kind = kindOf(area, family)
        return if (kind == Kind.CUSTOM && !customMaskAvailable) Kind.FULL else kind
    }

    fun effectiveKind(area: String?, customMaskAvailable: Boolean): Kind =
        effectiveKind(area, Family.OTHER, customMaskAvailable)
}
