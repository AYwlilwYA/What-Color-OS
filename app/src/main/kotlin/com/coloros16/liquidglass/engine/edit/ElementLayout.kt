package com.coloros16.liquidglass.engine.edit

import java.util.Locale

/**
 * 局部编辑器的可动元素几何（归一化：中心与尺寸都按屏幕宽/高比例）。
 *
 * 注册表按「编辑面 + 样式」给出元素清单，UI 不硬编码元素；hook 与预览读同一份，
 * 偏移只叠加在最终位置上，不替换场景/时钟的基值。
 */
data class ElementSpec(
    val id: String,
    val label: String,
    val defaultCx: Float,
    val defaultCy: Float,
    val defaultW: Float,
    val defaultH: Float,
) {
    /** 中心横向可移动区间：按元素半宽与屏边距收口，保证拖到极限也不出屏。 */
    val minCx: Float get() = (defaultW * 0.5f + ElementLayout.EDGE_MARGIN).coerceIn(0f, 0.5f)
    val maxCx: Float get() = 1f - minCx
    val minCy: Float get() = (defaultH * 0.5f + ElementLayout.EDGE_MARGIN).coerceIn(0f, 0.5f)
    val maxCy: Float get() = 1f - minCy
}

/** 元素相对屏幕的归一化偏移；缺省 0 = 保持场景基值。 */
data class ElementOffset(val dx: Float = 0f, val dy: Float = 0f) {
    val isZero: Boolean get() = dx == 0f && dy == 0f

    fun sanitized(): ElementOffset = ElementOffset(
        dx.coerceIn(-MAX, MAX),
        dy.coerceIn(-MAX, MAX),
    )

    companion object {
        /** 单轴偏移上限：超过半屏的偏移没有意义，也防脏数据把元素甩出画面。 */
        const val MAX = 0.5f
        val ZERO = ElementOffset()
    }
}

/**
 * 元素注册表与偏移口径。
 *
 * 键空间：`aod.<styleId>.elem.<elementId>.dx|dy` 与 `lock.<styleId>.elem.<elementId>.dx|dy`，
 * 值为归一化偏移（相对屏幕宽/高）。读取缺省 0，写入方只写偏移。
 */
object ElementLayout {

    const val EDGE_MARGIN = 0.02f

    const val CLOCK = "clock"
    const val LENS = "lens"
    const val PHOTO = "photo"
    const val PAINT = "paint"
    const val SUBJECT = "subject"
    const val TEXT = "text"

    private const val STYLE_SAIL = "aod.sail"
    private const val STYLE_FULLSCREEN = "aod.fullscreen"
    private const val STYLE_HANDPAINT = "aod.handpaint"
    private const val STYLE_PORTRAIT = "aod.portrait"
    private const val STYLE_TEXT = "aod.text"
    private const val STYLE_WALLPAPER = "aod.wallpaper"

    private val PHOTO_STYLES = setOf(
        "aod.leave_light", "aod.starmoon", "aod.door", "aod.mountain", "aod.galaxy",
    )

    /** 息屏时钟块默认几何：大钟居中偏上，与编辑页默认落点一致。 */
    private val AOD_CLOCK = ElementSpec(
        CLOCK, "时钟", 0.5f, LockLayoutSettings.AOD_DEFAULT_CLOCK_Y, 0.72f, 0.14f,
    )

    private val LOCK_CLOCK = ElementSpec(
        CLOCK, "时钟", 0.5f, LockLayoutSettings.LOCK_DEFAULT_CLOCK_Y, 0.72f, 0.14f,
    )

    /** 启航镜片：半径 0.22 屏宽 ⇒ 直径 0.44；默认圆心跟随时钟锚点，注册表给静止初值。 */
    private val SAIL_LENS = ElementSpec(LENS, "圆球", 0.5f, 0.435f, 0.44f, 0.44f)

    /** 照片网格基位=内容锚点（[WorldCenterPolicy.photoCenter]，照片款锚点 0.50/0.435）。 */
    private val PHOTO_BODY = ElementSpec(PHOTO, "照片", 0.5f, 0.435f, 0.9f, 0.5f)
    /** 笔迹基位=官方画布中心比例（[HandPaintLayout.CANVAS_CENTER_Y]），尺寸按 180dp 见方折算。 */
    private val PAINT_CANVAS = ElementSpec(PAINT, "笔迹", 0.5f, 0.2955f, 0.5f, 0.23f)
    private val PORTRAIT_SUBJECT = ElementSpec(SUBJECT, "人像", 0.5f, 0.5f, 0.7f, 0.7f)
    /** 文字基位=息屏问候语落点（屏高 0.34），高度按 17sp 一行留余量。 */
    private val TEXT_BODY = ElementSpec(TEXT, "文字", 0.5f, 0.34f, 0.6f, 0.08f)

    /** 按编辑面与样式返回可动元素；未知样式只给时钟。 */
    fun elements(surface: EditSurface, styleId: String): List<ElementSpec> = when (surface) {
        EditSurface.LOCK -> listOf(LOCK_CLOCK)
        EditSurface.AOD -> when {
            styleId == STYLE_SAIL -> listOf(AOD_CLOCK, SAIL_LENS)
            styleId in PHOTO_STYLES -> listOf(AOD_CLOCK, PHOTO_BODY)
            styleId == STYLE_HANDPAINT -> listOf(AOD_CLOCK, PAINT_CANVAS)
            styleId == STYLE_PORTRAIT -> listOf(AOD_CLOCK, PORTRAIT_SUBJECT)
            styleId == STYLE_TEXT -> listOf(AOD_CLOCK, TEXT_BODY)
            styleId == STYLE_FULLSCREEN || styleId == STYLE_WALLPAPER ||
                com.coloros16.liquidglass.engine.Scene3DKind.fromStyle(styleId) != null -> listOf(AOD_CLOCK)
            else -> listOf(AOD_CLOCK)
        }
    }

    fun spec(surface: EditSurface, styleId: String, elementId: String): ElementSpec? =
        elements(surface, styleId).firstOrNull { it.id == elementId }

    /** 偏移键名；[axis] 取 'x' 或 'y'。 */
    fun key(surface: EditSurface, styleId: String, elementId: String, axis: Char): String {
        val surfaceKey = if (surface == EditSurface.AOD) "aod" else "lock"
        val ax = if (axis == 'y') "dy" else "dx"
        return "$surfaceKey.${styleId.lowercase(Locale.ROOT)}.elem.${elementId.lowercase(Locale.ROOT)}.$ax"
    }

    /**
     * 夹取：把「基值中心 + 偏移」收进元素可移动区间，返回可用偏移。
     *
     * UI 拖拽与渲染读取共用同一夹取，避免 UI 能拖到的位置在渲染侧被二次收口。
     */
    fun clampOffset(spec: ElementSpec, offset: ElementOffset): ElementOffset {
        val s = offset.sanitized()
        val cx = (spec.defaultCx + s.dx).coerceIn(spec.minCx, spec.maxCx)
        val cy = (spec.defaultCy + s.dy).coerceIn(spec.minCy, spec.maxCy)
        return ElementOffset(cx - spec.defaultCx, cy - spec.defaultCy)
    }
}
