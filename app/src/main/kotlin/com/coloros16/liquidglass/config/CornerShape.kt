package com.coloros16.liquidglass.config

import kotlin.math.roundToInt

/**
 * 四角圆角半径（px），顺序：左上、右上、右下、左下。
 *
 * 与宿主 `BlurConfig.cornerRadiusFloatArray()` / `Path.addRoundRect` 的 8 值顺序
 * `[TL,TL,TR,TR,BR,BR,BL,BL]` 通过 [toArray8] 互转。
 */
data class CornerRadii(
    val leftTop: Float,
    val rightTop: Float,
    val rightBottom: Float,
    val leftBottom: Float,
) {
    val maxRadius: Float get() = maxOf(leftTop, rightTop, rightBottom, leftBottom)

    val minRadius: Float get() = minOf(leftTop, rightTop, rightBottom, leftBottom)

    val isUniform: Boolean
        get() = leftTop == rightTop && rightTop == rightBottom && rightBottom == leftBottom

    /** 四角统一封顶（宿主短边一半）。 */
    fun clamped(maxRadius: Float): CornerRadii = CornerRadii(
        leftTop.coerceIn(0f, maxRadius),
        rightTop.coerceIn(0f, maxRadius),
        rightBottom.coerceIn(0f, maxRadius),
        leftBottom.coerceIn(0f, maxRadius),
    )

    fun scaled(scale: Float): CornerRadii = CornerRadii(
        leftTop * scale,
        rightTop * scale,
        rightBottom * scale,
        leftBottom * scale,
    )

    fun roundedToInt(): CornerRadii = CornerRadii(
        leftTop.roundToInt().toFloat(),
        rightTop.roundToInt().toFloat(),
        rightBottom.roundToInt().toFloat(),
        leftBottom.roundToInt().toFloat(),
    )

    /** Path / GradientDrawable 的 8 值顺序。 */
    fun toArray8(): FloatArray = floatArrayOf(
        leftTop, leftTop,
        rightTop, rightTop,
        rightBottom, rightBottom,
        leftBottom, leftBottom,
    )

    fun serialize(): String =
        "${leftTop.roundToInt()},${rightTop.roundToInt()},${rightBottom.roundToInt()},${leftBottom.roundToInt()}"

    companion object {
        val ZERO = CornerRadii(0f, 0f, 0f, 0f)

        fun uniform(radius: Float): CornerRadii = CornerRadii(radius, radius, radius, radius)

        /** 解析 `"tl,tr,br,bl"`；格式不符返回 [fallback]。 */
        fun parse(text: String?, fallback: CornerRadii): CornerRadii {
            val parts = text?.split(',') ?: return fallback
            if (parts.size != 4) return fallback
            val values = ArrayList<Float>(4)
            for (part in parts) {
                val v = part.trim().toFloatOrNull() ?: return fallback
                if (!v.isFinite()) return fallback
                values.add(v)
            }
            return CornerRadii(values[0], values[1], values[2], values[3])
        }
    }
}

/**
 * 四角圆角预设。数值 = 短边千分比（0..500，500 = 短边一半 = 全圆）。
 *
 * 系统六种快捷开关形状是 SVG 路径（含多边形 / 花形），这里只复刻「四角半径」可表达的部分：
 * 方形 / 润方 / 圆方 = 统一半径档位，窗形 / 菱形 = 对角差异化。
 */
enum class CornerShapePreset(val id: String, val radiiPermille: CornerRadii) {
    DEFAULT("default", CornerRadii(273f, 273f, 273f, 273f)),
    WINDOW("window", CornerRadii(500f, 500f, 0f, 0f)),
    DIAMOND("diamond", CornerRadii(500f, 0f, 500f, 0f)),
    SQUARE("square", CornerRadii(91f, 91f, 91f, 91f)),
    SMOOTH("smooth", CornerRadii(180f, 180f, 180f, 180f)),
    ROUND("round", CornerRadii(420f, 420f, 420f, 420f));

    companion object {
        fun fromIdOrNull(id: String?): CornerShapePreset? = entries.firstOrNull { it.id == id }

        fun fromId(id: String?): CornerShapePreset = fromIdOrNull(id) ?: DEFAULT
    }
}

object CornerShape {
    /** 千分比上限（= 短边一半）。 */
    const val PERMILLE_MAX = 500f

    /** 千分比 → 元素 px 半径；按元素短边缩放，四角各自封顶短边一半。 */
    fun radiiPx(permille: CornerRadii, width: Float, height: Float): CornerRadii {
        val minSide = minOf(width, height)
        if (minSide <= 0f) return CornerRadii.ZERO
        val cap = minSide * 0.5f
        fun px(v: Float): Float = (v.coerceIn(0f, PERMILLE_MAX) / 1000f * minSide).coerceAtMost(cap)
        return CornerRadii(px(permille.leftTop), px(permille.rightTop), px(permille.rightBottom), px(permille.leftBottom))
    }

    /** 预设 id → 千分比；未知 id 回落默认。 */
    fun presetPermille(id: String?): CornerRadii = CornerShapePreset.fromId(id).radiiPermille
}
