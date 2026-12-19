package com.coloros16.liquidglass.engine

import kotlin.math.abs

internal object LauncherFolderStyle {
    const val COLUMNS = 3
    const val ROWS = 3
    const val PER_PAGE = COLUMNS * ROWS

    data class Cells(val x: Int, val y: Int, val w: Int, val h: Int) {
        val endX get() = x + w
        val endY get() = y + h
        fun contains(col: Int, row: Int) = col in x until endX && row in y until endY
        fun fits(cols: Int, rows: Int) = w in 1..cols && h in 1..rows && x in 0..cols - w && y in 0..rows - h
    }

    // 优先向右下扩展，受阻时寻找仍覆盖原区域且移动最少的连续空格。
    fun place(
        original: Cells, cols: Int, rows: Int, requestedX: Int, requestedY: Int,
        blocked: (Int, Int) -> Boolean,
    ): Cells {
        if (!original.fits(cols, rows) || original.w == 1 && original.h == 1) return original
        val w = requestedX.coerceIn(original.w, cols)
        val h = requestedY.coerceIn(original.h, rows)
        if (w == original.w && h == original.h) return original
        var best = original
        var distance = Int.MAX_VALUE
        for (y in minOf(original.y, rows - h) downTo maxOf(0, original.endY - h)) {
            candidate@ for (x in minOf(original.x, cols - w) downTo maxOf(0, original.endX - w)) {
                val cost = abs(original.x - x) + abs(original.y - y)
                if (cost >= distance) continue
                for (row in y until y + h) for (col in x until x + w) {
                    if (!original.contains(col, row) && blocked(col, row)) continue@candidate
                }
                best = Cells(x, y, w, h)
                distance = cost
                if (cost == 0) return best
            }
        }
        return best
    }

    data class Frame(val left: Float, val top: Float, val right: Float, val bottom: Float, val radius: Float)

    // 两端精确落位，反向时可以从当前矩形继续。
    fun frame(from: Frame, to: Frame, progress: Float): Frame {
        if (progress <= 0f) return from
        if (progress >= 1f) return to
        val u = 1f - progress
        val t = 1f - u * u * u
        fun mix(start: Float, end: Float) = start + (end - start) * t
        return Frame(mix(from.left, to.left), mix(from.top, to.top),
            mix(from.right, to.right), mix(from.bottom, to.bottom), mix(from.radius, to.radius))
    }
}
