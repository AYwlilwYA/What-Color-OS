package com.coloros16.liquidglass.engine

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal object SidebarMotion {
    data class Pose(val panel: Float = 0f, val drawer: Float = 0f)

    data class Frame(
        val width: Int,
        val inset: Int,
        val alpha: Float,
        val railShift: Float,
        val drawerShift: Float,
        val drawerAlpha: Float,
        val drawerScale: Float,
    )

    // 从最后呈现的一帧接续过渡，退出时保留抽屉的展开程度。
    class Transition(private val start: Pose, show: Boolean, expanded: Boolean) {
        val end = Pose(if (show) 1f else 0f, if (!show) start.drawer else if (expanded) 1f else 0f)
        private val panelDelta = end.panel - start.panel
        private val drawerDelta = end.drawer - start.drawer
        val durationMs = maxOf(
            duration(panelDelta, if (show) 260 else 156),
            duration(drawerDelta, if (expanded) 320 else 244),
        )

        private fun duration(delta: Float, base: Int): Long =
            if (delta == 0f) 0L else (base * sqrt(abs(delta))).roundToInt().coerceAtLeast(72).toLong()

        fun at(fraction: Float): Pose {
            if (fraction <= 0f) return start
            if (fraction >= 1f) return end
            val t = fraction
            val remaining = 1f - t
            val eased = if (end.panel == 0f) t * t * (2.1f - 1.1f * t)
                else 1f - remaining * remaining * remaining * (1f + 2.2f * t)
            return Pose(start.panel + panelDelta * eased, start.drawer + drawerDelta * eased)
        }
    }

    // 窗口从锚定的一侧增长，子视图向同侧收拢。
    fun frame(pose: Pose, left: Boolean, rail: Int, full: Int, edge: Int): Frame {
        val panel = pose.panel.coerceIn(0f, 1f)
        val drawer = pose.drawer.coerceIn(0f, 1f)
        val side = if (left) -1f else 1f
        val folded = (1f - panel) * rail
        val width = rail + (full - rail) * drawer - folded * .18f
        val reveal = ((drawer - .12f) / .72f).coerceIn(0f, 1f)
        return Frame(
            width.roundToInt().coerceIn(1, full),
            (edge * panel).roundToInt(),
            panel,
            side * folded * .14f,
            side * rail * .25f * (1f - drawer),
            reveal * reveal * (3f - 2f * reveal),
            .955f + .045f * drawer,
        )
    }
}
