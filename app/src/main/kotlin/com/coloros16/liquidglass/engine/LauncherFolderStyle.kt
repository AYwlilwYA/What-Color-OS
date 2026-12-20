package com.coloros16.liquidglass.engine

import kotlin.math.abs
import kotlin.math.roundToInt

internal object LauncherFolderStyle {
    const val COLUMNS = 3
    const val ROWS = 3
    const val PER_PAGE = COLUMNS * ROWS

    // 按本次拖动的起点换算跨度，保留起点前已被占用的区域。
    class DragAxis private constructor(
        private val span: Int, private val baseline: Int, private val pitch: Int, private val limit: Int,
    ) {
        private var last = span
        private var earlyStep = false

        fun target(point: Int, accepted: Int = last): Int {
            val position = span + (point - baseline).toFloat() / pitch
            val current = accepted.takeIf { it in 1..limit } ?: last
            // 原生弹簧已切换时保留新尺寸，直到手指明确跨过相邻格的边界。
            if (current != last) earlyStep = abs(current - span) == 1
            if (abs(position - span) >= 0.5f) earlyStep = false
            val margin = if (earlyStep) 0.84f else 0.60f
            last = if (abs(position - current) < margin) current else position.roundToInt().coerceIn(1, limit)
            if (last != current) earlyStep = false
            return last
        }

        companion object {
            fun start(count: Int, cell: Int, span: Int, baseline: Int, pitch: Int): DragAxis? {
                if (cell !in 0 until count || span !in 1..(count - cell) || pitch <= 0 || baseline <= 0) return null
                return DragAxis(span, baseline, pitch, count - cell)
            }
        }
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
