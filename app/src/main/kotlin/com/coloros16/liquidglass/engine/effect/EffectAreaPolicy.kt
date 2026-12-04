package com.coloros16.liquidglass.engine.effect

/**
 * 特殊效果作用范围：把配置里的 `special_area` 翻成渲染侧要用的掩码口径。
 *
 * - `full`：整屏生效，不取掩码；
 * - `subject`：只在主体（抠图白色区）生效；
 * - `background`：主体取反；
 * - `custom`：用户手绘/框选的蒙版文件，缺失时退整屏。
 */
object EffectAreaPolicy {

    enum class Kind { FULL, SUBJECT, BACKGROUND, CUSTOM }

    fun kindOf(area: String?): Kind = when (area) {
        EffectSettings.AREA_SUBJECT -> Kind.SUBJECT
        EffectSettings.AREA_BACKGROUND -> Kind.BACKGROUND
        EffectSettings.AREA_CUSTOM -> Kind.CUSTOM
        else -> Kind.FULL
    }

    /** 范围是否需要掩码；`full` 不需要，其它都要。 */
    fun needsMask(area: String?): Boolean = kindOf(area) != Kind.FULL

    /** 自定义蒙版缺失（文件为空或读不到）时退回整屏，避免效果整块消失。 */
    fun effectiveKind(area: String?, customMaskAvailable: Boolean): Kind {
        val kind = kindOf(area)
        return if (kind == Kind.CUSTOM && !customMaskAvailable) Kind.FULL else kind
    }
}
