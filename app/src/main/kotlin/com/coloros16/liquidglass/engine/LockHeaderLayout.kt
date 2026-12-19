package com.coloros16.liquidglass.engine

import com.coloros16.liquidglass.engine.PaintOccupancy.Box

// 在时钟和通知之间排放小组件，按配置顺序消除重复占位。
object LockHeaderLayout {
    data class Slot(val index: Int, val box: Box)
    data class Layout(val slots: List<Slot>, val bottom: Float)

    // 通知顶部比时钟本身还低时等比收小，避免整颗钟被推到屏外。
    fun clockScale(halfHeight: Float, safeTop: Float): Float {
        if (!halfHeight.isFinite() || !safeTop.isFinite() || halfHeight <= 0f || safeTop <= 0f) return 1f
        return (safeTop / (2f * halfHeight)).coerceAtMost(1f)
    }

    fun solve(
        boxes: List<Box>,
        width: Float,
        height: Float,
        clockBottom: Float,
        notificationTop: Float = 0f,
        superScene: Boolean = false,
    ): Layout {
        val bottom = clockBottom.takeIf { it.isFinite() && it > 0f } ?: 0f
        val empty = Layout(emptyList(), bottom)
        if (boxes.isEmpty() || !width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) return empty
        val gap = minOf(width, height) * 0.022f
        val top = bottom + gap
        val limit = minOf(height * (if (superScene) 0.92f else 0.72f), notificationTop.takeIf { it > 0f } ?: height) - gap
        if (limit <= top) return empty
        val valid = boxes.map {
            if (it.left >= 0f && it.top >= 0f && it.right <= width + 0.5f && it.bottom <= height + 0.5f) it
            else Box(0f, 0f, 0f, 0f)
        }
        val kept = PaintOccupancy.accept(valid)
        if (kept.isEmpty()) return empty
        val start = kept.minOf { boxes[it].top }
        val end = kept.maxOf { boxes[it].bottom }
        val span = end - start
        val scale = ((limit - top) / span).coerceIn(0.68f, 1f)
        val origin = start.coerceIn(top, maxOf(top, limit - span * scale))
        val slots = kept.asList().mapNotNull { index ->
            val box = boxes[index]
            val y = origin + (box.top - start) * scale
            val h = box.height * scale
            if (y + h > limit + 0.5f) null
            else Slot(index, Box(box.left, y, box.width, h))
        }
        return Layout(slots, slots.maxOfOrNull { it.box.bottom + gap } ?: bottom)
    }
}
