package com.coloros16.liquidglass.engine.effect

import com.coloros16.liquidglass.engine.ContentLayerConfig
import com.coloros16.liquidglass.engine.Easing
import com.coloros16.liquidglass.engine.MaskLayerConfig
import com.coloros16.liquidglass.engine.SceneLayerConfig
import com.coloros16.liquidglass.engine.SlideDirection
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.TransitionProfile

class IconEntranceState {
    var scale: Float = 1f
    var alpha: Float = 1f
    var rotationDeg: Float = 0f
}

/** 桌面过渡和图标组姿态求值。 */
object HomeMotion {

    /** 前景深度：起点在屏幕前方（离观众近）故放大，落位收回原样。 */
    const val FOREGROUND_DEPTH = 0.85f

    /** 后景深度：起点在屏幕后方（离观众远）故缩小，落位放大到原样。 */
    const val BACKGROUND_DEPTH = 0.52f

    /** 整组网格转正前的起始角。 */
    const val ROTATE_FLY_DEG = 100f

    /** 整组网格旋转入场时的起始缩放。 */
    const val ROTATE_FLY_START_SCALE = 0.3f

    /**
     * 过渡选择：
     * - `AOD_TO_HOME` 按需求「aod 直接进桌面就用 aod 那边样式」，返回息屏样式 id；
     * - 其余边按桌面设置（`home.transition.none` = 不接管，保持系统）。
     */
    fun transitionForEdge(edge: TransitionEdge, settings: EffectSettings): String = when (edge) {
        TransitionEdge.AOD_TO_HOME -> settings.aodStyleId
        else -> settings.homeTransition
    }

    /**
     * 桌面过渡配方：`none` 返回 null（不接管）；`crossfade` 用内容层淡出淡入。
     * 时长不写进配方，由调用方的转场时钟按 `home.transition.duration_ms` 使用。
     */
    fun profileFor(transitionId: String): TransitionProfile? = when (transitionId) {
        EffectCatalog.HOME_TRANSITION_CROSSFADE -> TransitionProfile(
            scene = SceneLayerConfig(enabled = false),
            mask = MaskLayerConfig(enabled = false),
            content = ContentLayerConfig(
                enabled = true,
                easing = Easing.STANDARD,
                direction = SlideDirection.NONE,
                slideFraction = 0f,
            ),
        )
        else -> null
    }

    /** 图标组围绕画布中心做空间变换。 */
    fun iconEntrance(
        effectId: String,
        elapsedMs: Long,
        durationMs: Float,
        travelPercent: Float,
        out: IconEntranceState,
    ) {
        val progress = (elapsedMs / durationMs.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val remaining = 1f - Easing.STANDARD.map(progress)
        val depth = (travelPercent / 100f).coerceIn(0f, 1f)
        out.alpha = Easing.DECELERATE.map(progress)
        out.rotationDeg = 0f
        out.scale = when (effectId) {
            EffectCatalog.HOME_ICON_FOREGROUND_FLY -> 1f + FOREGROUND_DEPTH * depth * remaining
            EffectCatalog.HOME_ICON_BACKGROUND_FLY -> 1f - BACKGROUND_DEPTH * depth * remaining
            EffectCatalog.HOME_ICON_ROTATE_FLY -> {
                out.rotationDeg = -ROTATE_FLY_DEG * remaining
                1f - (1f - ROTATE_FLY_START_SCALE) * remaining
            }
            else -> 1f
        }
    }
}
