package com.coloros16.liquidglass.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import com.coloros16.liquidglass.engine.SeedlingActivity
import com.coloros16.liquidglass.engine.SeedlingCapsuleStyle
import com.coloros16.liquidglass.engine.SeedlingCapsuleStyle.Content
import com.coloros16.liquidglass.engine.SeedlingCapsuleStyle.Icon
import com.coloros16.liquidglass.engine.SeedlingCapsuleStyle.Tail
import com.coloros16.liquidglass.engine.SeedlingCutoutGeometry.Hole
import com.coloros16.liquidglass.engine.SeedlingLayoutParams

class SeedlingCapsulePainter {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val font = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private var lastAct: SeedlingActivity? = null
    private var lastTime = 0L
    private var lastContent = Content()

    private fun content(act: SeedlingActivity, now: Long): Content {
        if (lastAct !== act || (lastContent.mono && lastContent.tail != Tail.BATTERY && now != lastTime)) {
            lastAct = act
            lastTime = now
            lastContent = SeedlingCapsuleStyle.resolve(act, now)
        }
        return lastContent
    }

    private fun metrics(c: Content, params: SeedlingLayoutParams, d: Float): SeedlingCapsuleStyle.Metrics {
        font.textSize = params.capsuleTextSizePx(d)
        return SeedlingCapsuleStyle.metrics(c, params, d) { text, mono ->
            font.fontFeatureSettings = if (mono) "tnum" else null
            font.measureText(text)
        }
    }

    fun leadingWidth(act: SeedlingActivity, nowElapsedMs: Long, params: SeedlingLayoutParams, d: Float): Float =
        metrics(content(act, nowElapsedMs), params, d).lead

    private fun batteryContent(act: SeedlingActivity?): Content? {
        if (act == null) return null
        if (lastAct === act) return lastContent.takeIf { it.tail == Tail.BATTERY }
        if (!SeedlingCapsuleStyle.isCharging(act)) return null
        return content(act, 0L).takeIf { it.tail == Tail.BATTERY }
    }

    fun anchorPad(act: SeedlingActivity?, params: SeedlingLayoutParams, d: Float): Float =
        batteryContent(act)?.let { SeedlingCapsuleStyle.inset(it, params, d) } ?: params.padEndPx(d)

    fun naturalWidth(
        act: SeedlingActivity, nowElapsedMs: Long, params: SeedlingLayoutParams, d: Float, hole: Hole?,
    ): Float = kotlin.math.ceil(metrics(content(act, nowElapsedMs), params, d).width(hole)).coerceAtLeast(params.capsuleFloorPx(d))

    fun draw(
        canvas: Canvas, act: SeedlingActivity, nowElapsedMs: Long, params: SeedlingLayoutParams, d: Float,
        hole: Hole?, left: Float, top: Float, w: Float, h: Float, alpha: Float = 1f,
        drawIcon: (Float, Float, Float, Int) -> Unit,
        drawWave: (Float, Float, Float, Boolean) -> Unit,
        drawTailIcon: ((Float, Float, Float) -> Boolean)? = null,
    ) {
        if (w <= 0f || h <= 0f || alpha <= 0f) return
        val c = content(act, nowElapsedMs)
        val m = metrics(c, params, d)
        val s = m.place(left, w, hole)
        val cy = top + h * 0.5f
        val save = if (alpha >= 1f) canvas.save() else
            canvas.saveLayerAlpha(left, top, left + w, top + h, (255f * alpha).toInt().coerceIn(0, 255))
        try {
            canvas.clipRect(left, top, left + w, top + h)
            if (c.left.isNotEmpty()) {
                label(canvas, c.left, s.leadLeft, s.leadRight, cy, c.leftColor, false, Paint.Align.LEFT)
            } else {
                val size = minOf(s.leadRight - s.leadLeft, m.lead, h)
                if (size > 0f) {
                    val cx = s.leadLeft + size / 2f
                    if (c.icon == Icon.SOURCE) drawIcon(cx, cy, size, c.leftColor)
                    else drawGlyph(canvas, c.icon, cx, cy, size, c.leftColor)
                }
            }
            label(canvas, c.right, s.textLeft, s.textRight, cy, c.rightColor, c.mono, Paint.Align.RIGHT)
            val dim = minOf(h, s.tailRight - s.tailLeft)
            if (dim > 0f) {
                val cx = (s.tailLeft + s.tailRight) * 0.5f
                if (c.tail == Tail.BATTERY && dim < 12f * d) return
                if (c.tail != Tail.BATTERY && drawTailIcon?.invoke(cx, cy, dim) == true) return
                if (c.tail == Tail.WAVE) drawWave(cx, cy, dim / 2f, c.active)
                else drawTail(canvas, c, cx, cy, dim)
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    fun drawBattery(
        canvas: Canvas, act: SeedlingActivity, cx: Float, cy: Float, width: Float, alpha: Float = 1f,
    ): Boolean {
        val c = batteryContent(act) ?: return false
        if (width <= 0f || alpha <= 0f) return true
        if (alpha >= 1f) {
            drawTail(canvas, c, cx, cy, width)
        } else {
            val r = width * 0.5f
            val save = canvas.saveLayerAlpha(cx - r, cy - r, cx + r, cy + r, (255f * alpha).toInt())
            try {
                drawTail(canvas, c, cx, cy, width)
            } finally {
                canvas.restoreToCount(save)
            }
        }
        return true
    }

    private fun label(
        canvas: Canvas, text: String, l: Float, r: Float, cy: Float, color: Int, mono: Boolean, align: Paint.Align,
    ) {
        if (text.isBlank() || r <= l) return
        font.color = color
        font.textAlign = align
        font.fontFeatureSettings = if (mono) "tnum" else null
        val size = font.textSize
        val width = font.measureText(text)
        val available = r - l
        val preserve = mono || text.endsWith('%') || width - available <= 1f
        if (preserve && width > available) font.textSize = size * (available / width)
        val shown = if (preserve) text else
            TextUtils.ellipsize(text, font, r - l, TextUtils.TruncateAt.END).toString()
        canvas.drawText(shown, if (align == Paint.Align.LEFT) l else r, cy - (font.ascent() + font.descent()) / 2f, font)
        font.textSize = size
    }

    private fun drawGlyph(canvas: Canvas, icon: Icon, cx: Float, cy: Float, size: Float, color: Int) {
        val save = canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(size / 20f, size / 20f)
        ink.color = color
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = 2.3f
        path.rewind()
        when (icon) {
            Icon.DOT -> {
                ink.style = Paint.Style.FILL
                canvas.drawCircle(0f, 0f, 5f, ink)
            }
            Icon.RUN -> {
                ink.style = Paint.Style.FILL
                canvas.drawCircle(3f, -7f, 2f, ink)
                ink.style = Paint.Style.STROKE
                path.moveTo(-7f, -1f); path.lineTo(-3f, -5f); path.lineTo(1f, -4f)
                path.lineTo(5f, 0f); path.lineTo(8f, -2f)
                path.moveTo(1f, -4f); path.lineTo(-2f, 2f); path.lineTo(3f, 4f); path.lineTo(1f, 8f)
                path.moveTo(-2f, 2f); path.lineTo(-5f, 6f); path.lineTo(-8f, 6f)
            }
            Icon.STRAIGHT -> {
                path.moveTo(0f, 8f); path.lineTo(0f, -7f)
                path.moveTo(-5f, -2f); path.lineTo(0f, -7f); path.lineTo(5f, -2f)
            }
            Icon.LEFT, Icon.RIGHT -> {
                if (icon == Icon.RIGHT) canvas.scale(-1f, 1f)
                path.moveTo(5f, 8f); path.lineTo(5f, 0f); path.quadTo(5f, -4f, 1f, -4f)
                path.lineTo(-7f, -4f); path.moveTo(-3f, -8f); path.lineTo(-7f, -4f); path.lineTo(-3f, 0f)
            }
            Icon.TURN_BACK -> {
                path.moveTo(5f, 8f); path.lineTo(5f, -2f); path.cubicTo(5f, -9f, -5f, -9f, -5f, -2f)
                path.lineTo(-5f, 3f); path.moveTo(-9f, -1f); path.lineTo(-5f, 3f); path.lineTo(-1f, -1f)
            }
            Icon.SOURCE -> Unit
        }
        canvas.drawPath(path, ink)
        canvas.restoreToCount(save)
    }

    private fun drawTail(canvas: Canvas, c: Content, cx: Float, cy: Float, size: Float) {
        val save = canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(size / 20f, size / 20f)
        ink.color = c.tailColor
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = 1.9f
        path.rewind()
        when (c.tail) {
            Tail.BATTERY -> {
                ink.style = Paint.Style.FILL
                ink.color = 0x24FFFFFF
                canvas.drawRoundRect(-9.3f, -5.1f, 7.35f, 5.1f, 2.75f, 2.75f, ink)
                ink.style = Paint.Style.STROKE
                ink.strokeWidth = 1.05f
                ink.color = c.tailColor
                ink.alpha = 190
                canvas.drawRoundRect(-9.3f, -5.1f, 7.35f, 5.1f, 2.75f, 2.75f, ink)
                ink.style = Paint.Style.FILL
                canvas.drawRoundRect(8.6f, -1.95f, 9.95f, 1.95f, 0.65f, 0.65f, ink)
                ink.color = c.tailColor
                if (c.fraction > 0f) {
                    val fill = (13.85f * c.fraction).coerceIn(1.45f, 13.85f)
                    val radius = minOf(fill * 0.5f, 1.5f)
                    canvas.drawRoundRect(-7.9f, -3.65f, -7.9f + fill, 3.65f, radius, radius, ink)
                }
                if (c.fastCharge) {
                    path.moveTo(0.2f, -3.85f)
                    path.lineTo(-3.8f, 0.65f)
                    path.lineTo(-1.4f, 0.65f)
                    path.lineTo(-2.2f, 3.85f)
                    path.lineTo(1.8f, -0.65f)
                    path.lineTo(-0.6f, -0.65f)
                    path.close()
                    ink.color = 0x9C301100.toInt()
                    ink.strokeWidth = 0.85f
                    ink.style = Paint.Style.STROKE
                    canvas.drawPath(path, ink)
                    ink.style = Paint.Style.FILL
                    ink.color = 0xFFFFFFFF.toInt()
                }
            }
            Tail.RING -> {
                ink.color = 0x40FFFFFF
                canvas.drawCircle(0f, 0f, 8.5f, ink)
                ink.color = c.tailColor
                canvas.drawArc(-8.5f, -8.5f, 8.5f, 8.5f, -90f, 360f * c.fraction, false, ink)
            }
            Tail.ARROW -> {
                canvas.drawArc(-8f, -8f, 8f, 8f, 215f, 290f, false, ink)
                path.moveTo(-9f, 0f); path.lineTo(3f, 0f)
                path.moveTo(-1f, -4f); path.lineTo(3f, 0f); path.lineTo(-1f, 4f)
            }
            Tail.CHECK -> {
                canvas.drawCircle(0f, 0f, 8.5f, ink)
                path.moveTo(-4f, 0f); path.lineTo(-1f, 3f); path.lineTo(4f, -3f)
            }
            Tail.WARNING -> {
                canvas.drawCircle(0f, 0f, 8.5f, ink)
                canvas.drawLine(0f, -4f, 0f, 1f, ink)
                canvas.drawPoint(0f, 4f, ink)
            }
            Tail.NONE, Tail.WAVE -> Unit
        }
        canvas.drawPath(path, ink)
        canvas.restoreToCount(save)
    }
}
