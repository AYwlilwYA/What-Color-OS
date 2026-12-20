package com.coloros16.liquidglass.engine

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object AodSketchInk {
    data class Shape(val mirror: Boolean, val rotations: Int, val spirals: Int)
    data class Tint(val base: Int, val light: Int)

    val shapes = listOf(
        Shape(true, 5, 1), Shape(false, 6, 1), Shape(false, 3, 1), Shape(true, 1, 1),
        Shape(false, 1, 1), Shape(false, 6, 2), Shape(false, 4, 4), Shape(true, 3, 3),
        Shape(false, 6, 3), Shape(true, 6, 2),
    )

    val palette = listOf(
        Tint(0xFFFFFF, 0xFFFFFF), Tint(0xEC14FF, 0xFF5F05), Tint(0xFF5F05, 0xFFA41D),
        Tint(0xFFA41D, 0xFAFF00), Tint(0xFAFF00, 0x00FCBF), Tint(0x00FCBF, 0x00A3FF),
        Tint(0x00A3FF, 0xB072FF), Tint(0xB072FF, 0x7E8FAF), Tint(0x7E8FAF, 0xBBC0CB),
    )

    private const val CENTER = AodSketch.SIDE / 2f
    private const val STRANDS = 6

    // 笔尖沿触点前进，各根丝线以不同的惯性追随笔尖。
    class Pen(pattern: Int, color: Int, width: Int) {
        private val shape = shapes[pattern - 1]
        private val tint = palette[color]
        private val strands = List(STRANDS) { mutableListOf<HandPaintPoint>() }
        private val vx = FloatArray(STRANDS)
        private val vy = FloatArray(STRANDS)
        private val first = strands.first()
        private val live = HandPaintSilk(0, true, shape.mirror, shape.rotations, shape.spirals,
            1f + width * .85f, CENTER, CENTER, first, trails = strands.drop(1))
        private val phase = Math.toRadians(-HandPaintMotion.copyAngleDeg(live, 0).toDouble())
        private val c = cos(phase).toFloat()
        private val s = sin(phase).toFloat()
        private var distance = 0f

        fun current(): HandPaintSilk = live

        // 反向抵消奇数旋转的初始相位，第一根丝线始终落在指尖。
        fun add(dot: AodSketch.Dot) {
            val x = dot.x - CENTER
            val y = dot.y - CENTER
            sample(CENTER + x * c - y * s, CENTER + x * s + y * c)
        }

        private fun sample(x: Float, y: Float) {
            val last = first.lastOrNull()
            if (last != null) {
                val dx = x - last.x
                val dy = y - last.y
                distance += sqrt(dx * dx + dy * dy)
            }
            val phase = (distance / 22f).toInt() % 40
            val glow = minOf(phase, 40 - phase) / 20f
            for (i in strands.indices) {
                val chain = strands[i]
                val previous = chain.lastOrNull()
                val t = i.toFloat() / (STRANDS - 1)
                var px = x
                var py = y
                if (previous != null && i > 0) {
                    val stiffness = .64f - .52f * t
                    val inertia = .16f + .55f * t
                    vx[i] = inertia * vx[i] + (x - previous.x) * stiffness
                    vy[i] = inertia * vy[i] + (y - previous.y) * stiffness
                    px = previous.x + vx[i]
                    py = previous.y + vy[i]
                }
                val blend = (glow * .65f + (1f - t) * .35f)
                fun channel(shift: Int): Float {
                    val base = tint.base shr shift and 255
                    val light = tint.light shr shift and 255
                    return (base + (light - base) * blend) / 255f
                }
                chain.add(HandPaintPoint(px, py, channel(16), channel(8), channel(0), .56f - .36f * t))
            }
        }

        // 离笔后让各根尾丝逐步收束，单击也留下圆头短线。
        fun finish(index: Int, stride: Int): HandPaintSilk {
            val end = first.last()
            if (first.size == 1) sample(end.x + .5f, end.y)
            else repeat(8) { sample(end.x, end.y) }
            val frames = (first.size / maxOf(2, stride / 3)).coerceAtLeast(1)
            return live.copy(id = index, totalFrames = frames)
        }
    }
}
