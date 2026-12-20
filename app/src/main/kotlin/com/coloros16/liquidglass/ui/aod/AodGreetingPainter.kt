package com.coloros16.liquidglass.ui.aod

import android.graphics.Canvas
import android.graphics.Paint
import com.coloros16.liquidglass.engine.AodGreeting

internal class AodGreetingPainter {
    private var value = AodGreeting.DEFAULT
    private var lines = listOf(value)

    fun set(raw: String) {
        if (raw == value) return
        value = AodGreeting.display(raw)
        lines = value.lines()
    }

    fun draw(canvas: Canvas, paint: Paint, width: Float, x: Float, y: Float) {
        val size = paint.textSize
        val longest = lines.maxOf { paint.measureText(it) }
        if (longest > width * 0.88f && width > 0f) paint.textSize = size * width * 0.88f / longest
        val step = paint.fontSpacing
        val top = y - (lines.size - 1) * step / 2f
        lines.forEachIndexed { i, line -> canvas.drawText(line, x, top + i * step, paint) }
        paint.textSize = size
    }
}
