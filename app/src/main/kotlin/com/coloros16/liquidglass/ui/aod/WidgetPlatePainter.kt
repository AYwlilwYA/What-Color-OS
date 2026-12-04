package com.coloros16.liquidglass.ui.aod

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.coloros16.liquidglass.engine.edit.WidgetFace
import kotlin.math.min

/**
 * 编辑画布上小组件卡片的唯一绘制实现：圆角底板 + 描边 + 内容。
 *
 * 内容有两种落法：有 [WidgetFace] 时按图标块 / 主值 / 副行 / 进度条排版，
 * 没有则退回居中名牌；两套编辑画布与预览都走这一份，避免各画一套而漂移。
 */
object WidgetPlatePainter {

    /** 卡片圆角（dp）。 */
    const val CORNER_DP = 12f

    /** 名牌基准字号（dp）。 */
    const val NAME_TEXT_DP = 10.5f

    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xEBFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        isSubpixelText = true
    }
    private val primaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xF0FFFFFF.toInt()
        isSubpixelText = true
    }
    private val secondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xBEFFFFFF.toInt()
        isSubpixelText = true
    }
    private val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x30FFFFFF
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x3CFFFFFF
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xE6FFFFFF.toInt()
    }
    private val iconRect = RectF()
    private val barRect = RectF()

    /** 画卡片底板与内容；[face] 为空时只画名牌，[name] 为空则不画文字。 */
    fun draw(
        canvas: Canvas,
        rect: RectF,
        name: String,
        density: Float,
        plate: Paint,
        stroke: Paint,
        text: Paint,
        face: WidgetFace? = null,
    ) {
        if (density <= 0f || rect.width() <= 0f || rect.height() <= 0f) return
        val radius = CORNER_DP * density
        canvas.drawRoundRect(rect, radius, radius, plate)
        canvas.drawRoundRect(rect, radius, radius, stroke)
        if (face != null) {
            drawFace(canvas, rect, face, density)
            return
        }
        if (name.isEmpty()) return
        val label = Paint(text)
        label.textAlign = Paint.Align.CENTER
        label.textSize = nameSizePx(rect.width(), name.length, density)
        canvas.drawText(name, rect.centerX(), rect.centerY() + label.textSize * 0.35f, label)
    }

    /** 内容排版：窄卡竖排（图标 / 主值 / 副行），宽卡横排（图标 + 文字块）。 */
    private fun drawFace(canvas: Canvas, box: RectF, face: WidgetFace, density: Float) {
        val pad = maxOf(box.width() * 0.09f, 6f * density)
        val wide = box.width() > box.height() * 1.5f
        val iconSize = if (wide) {
            (box.height() - pad * 2f).coerceIn(14f * density, 34f * density)
        } else {
            (box.height() * 0.30f).coerceIn(13f * density, 26f * density)
        }
        val primarySize = if (wide) {
            (box.height() * 0.30f).coerceIn(11f * density, 24f * density)
        } else {
            (box.height() * 0.30f).coerceIn(12f * density, 26f * density)
        }
        val secondarySize = (primarySize * 0.58f).coerceAtLeast(8f * density)
        val hasBar = face.progress >= 0f
        val barH = 2.5f * density
        val bottomRoom = if (hasBar) barH + pad * 0.7f else 0f

        val textLeft: Float
        val primaryBaseline: Float
        val secondaryBaseline: Float
        if (wide) {
            iconRect.set(box.left + pad, box.centerY() - iconSize / 2f, box.left + pad + iconSize, box.centerY() + iconSize / 2f)
            textLeft = iconRect.right + pad * 0.8f
            val textCenter = box.centerY() - bottomRoom / 2f
            primaryBaseline = textCenter - (primaryPaint.fontMetrics.ascent + primaryPaint.fontMetrics.descent) / 2f - secondarySize * 0.34f
            secondaryBaseline = primaryBaseline + secondarySize * 1.25f
        } else {
            iconRect.set(box.left + pad, box.top + pad, box.left + pad + iconSize, box.top + pad + iconSize)
            textLeft = box.left + pad
            val blockTop = iconRect.bottom + pad * 0.6f
            val blockHeight = primarySize * 1.02f + secondarySize * 1.35f
            primaryBaseline = if (blockTop + blockHeight <= box.bottom - pad - bottomRoom) {
                blockTop + primarySize * 0.86f
            } else {
                box.bottom - pad - bottomRoom - secondarySize * 1.35f
            }
            secondaryBaseline = primaryBaseline + secondarySize * 1.35f
        }

        canvas.drawRoundRect(iconRect, iconSize * 0.32f, iconSize * 0.32f, tilePaint)
        val shadowRadius = 3.5f * density
        val shadowDy = 1f * density
        val shadowColor = 0x66000000
        glyphPaint.setShadowLayer(shadowRadius, 0f, shadowDy, shadowColor)
        primaryPaint.setShadowLayer(shadowRadius, 0f, shadowDy, shadowColor)
        secondaryPaint.setShadowLayer(shadowRadius, 0f, shadowDy, shadowColor)
        if (face.glyph.isNotEmpty()) {
            glyphPaint.textSize = iconSize * 0.56f
            val gm = glyphPaint.fontMetrics
            canvas.drawText(face.glyph, iconRect.centerX(), iconRect.centerY() - (gm.ascent + gm.descent) / 2f, glyphPaint)
        }

        val maxText = box.right - pad - textLeft
        primaryPaint.textSize = primarySize
        primaryPaint.textAlign = Paint.Align.LEFT
        fitSize(primaryPaint, face.primary, maxText, primarySize * 0.62f)
        canvas.drawText(
            ellipsize(face.primary, primaryPaint, maxText),
            textLeft, primaryBaseline, primaryPaint,
        )
        val sub = face.secondary
        if (!sub.isNullOrBlank()) {
            secondaryPaint.textSize = secondarySize
            secondaryPaint.textAlign = Paint.Align.LEFT
            fitSize(secondaryPaint, sub, maxText, secondarySize * 0.72f)
            canvas.drawText(
                ellipsize(sub, secondaryPaint, maxText),
                textLeft, secondaryBaseline, secondaryPaint,
            )
        }

        if (hasBar) {
            val top = box.bottom - pad * 0.55f - barH
            barRect.set(box.left + pad, top, box.right - pad, top + barH)
            canvas.drawRoundRect(barRect, barH / 2f, barH / 2f, trackPaint)
            barRect.right = barRect.left + barRect.width() * face.progress.coerceIn(0f, 1f)
            if (barRect.right > barRect.left + barH) {
                canvas.drawRoundRect(barRect, barH / 2f, barH / 2f, fillPaint)
            }
        }
    }

    /** 先缩字号再谈截断：常见短值（如 100%）一律完整显示。 */
    private fun fitSize(paint: Paint, text: String, maxWidth: Float, floor: Float) {
        if (maxWidth <= 0f) return
        var size = paint.textSize
        while (size > floor && paint.measureText(text) > maxWidth) {
            size *= 0.94f
            paint.textSize = size
        }
    }

    /** 超宽文本按可用宽度截断并加省略号。 */
    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (maxWidth <= 0f) return text
        if (paint.measureText(text) <= maxWidth) return text
        val dots = "…"
        var end = text.length
        while (end > 1 && paint.measureText(text, 0, end) + paint.measureText(dots) > maxWidth) {
            end--
        }
        return text.substring(0, end) + dots
    }

    /** 名牌字号：基准字号与「卡片宽 / (字数+1)」取小，长名字自动缩到不溢出。 */
    fun nameSizePx(widthPx: Float, nameLength: Int, density: Float): Float {
        if (widthPx <= 0f || density <= 0f) return 0f
        return min(NAME_TEXT_DP * density, widthPx / (nameLength + 1f))
    }
}
