package com.coloros16.liquidglass.hook.aod

import android.graphics.Bitmap
import android.graphics.Typeface
import com.coloros16.liquidglass.engine.edit.ClockInfo
import com.coloros16.liquidglass.ui.aod.ClockGlyphPainter

/**
 * 息屏自绘时钟的一帧输入。
 *
 * 位置/缩放/透明度/旋转/拉伸全部来自时钟状态机（与系统时钟同一路锚点），
 * 文字口径与字型来自 `aod_layout_config`；本类只装值，不做换算。
 * 玻璃开关打开时附带字面取样用的底图，着色器由绘制方按画布尺寸生成。
 */
class SelfDrawnClock(
    val centerX: Float,
    val centerY: Float,
    val scale: Float,
    val alpha: Float,
    val rotationDeg: Float,
    val stretchX: Float,
    val stretchY: Float,
    val tiltX: Float,
    val tiltY: Float,
    val perspective: Float,
    val color: Int,
    val letterSpacing: Float,
    val info: ClockInfo,
    val timeTypeface: Typeface,
    val dateTypeface: Typeface,
    val otherFace: Typeface? = null,
    val otherWeight: Float = 0f,
    val glassBackdrop: Bitmap? = null,
    val glassTint: Boolean = false,
    val handPaint: ClockGlyphPainter.HandPaintRows? = null,
) {

    /** 与上一帧是否不同：位置类逐帧变，字型/底图类只在换配置或换底图时变。 */
    fun differs(other: SelfDrawnClock?): Boolean =
        other == null || centerX != other.centerX || centerY != other.centerY ||
            scale != other.scale || alpha != other.alpha || rotationDeg != other.rotationDeg ||
            stretchX != other.stretchX || stretchY != other.stretchY || color != other.color ||
            tiltX != other.tiltX || tiltY != other.tiltY || perspective != other.perspective ||
            letterSpacing != other.letterSpacing || info != other.info ||
            timeTypeface !== other.timeTypeface || otherFace !== other.otherFace || otherWeight != other.otherWeight ||
            glassBackdrop !== other.glassBackdrop || glassTint != other.glassTint ||
            handPaint != other.handPaint
}
