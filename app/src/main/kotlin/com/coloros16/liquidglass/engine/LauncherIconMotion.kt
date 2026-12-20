package com.coloros16.liquidglass.engine

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

object LauncherIconMotion {
    // 在当前滚动位置两侧选择相邻页，系统尚未生成页锚时采用已布局页的实际间距。
    class PageSpan {
        var left = -1
            private set
        var right = -1
            private set
        var lo = Int.MIN_VALUE
            private set
        var hi = Int.MAX_VALUE
            private set
        var fromLayout = false
            private set

        fun locate(x: Int, count: Int, anchor: (Int) -> Int, laidOutLeft: (Int) -> Int?): Boolean {
            left = -1
            right = -1
            lo = Int.MIN_VALUE
            hi = Int.MAX_VALUE
            fromLayout = false
            if (count < 2) return false
            var zeroes = true
            for (index in 0 until count) {
                val pos = anchor(index)
                if (x == pos) return false
                if (pos != 0) zeroes = false
                include(index, pos, x)
            }
            if (zeroes) {
                var start = Int.MAX_VALUE
                for (index in 0 until count) {
                    start = minOf(start, laidOutLeft(index) ?: continue)
                }
                if (start == Int.MAX_VALUE) return false
                fromLayout = true
                left = -1
                right = -1
                lo = Int.MIN_VALUE
                hi = Int.MAX_VALUE
                for (index in 0 until count) {
                    val pos = (laidOutLeft(index) ?: continue) - start
                    if (x == pos) return false
                    include(index, pos, x)
                }
            }
            return left >= 0 && right >= 0
        }

        private fun include(index: Int, pos: Int, x: Int) {
            if (pos < x && pos > lo) {
                lo = pos
                left = index
            }
            if (pos > x && pos < hi) {
                hi = pos
                right = index
            }
        }
    }

    class Shake {
        private var start = -1L
        private var last = -1L
        private var count = 0
        private var x = 0f
        private var y = 0f
        private var z = 0f
        private var cooldown = 0L
        var accepted = false
            private set

        // 连续三次方向相反的强加速度脉冲触发一次。
        fun sample(ms: Long, ax: Float, ay: Float, az: Float): Boolean {
            accepted = false
            val power = ax * ax + ay * ay + az * az
            if (!power.isFinite() || power < 10.5f * 10.5f || ms < cooldown) return false
            if (count == 0 || ms - start > 760L || ms - last > 410L) {
                start = ms
                count = 0
            } else {
                val dot = x * ax + y * ay + z * az
                if (ms - last < 50L || dot >= 0f || dot * dot < power * (x*x + y*y + z*z) * 0.12f) return false
            }
            x = ax
            y = ay
            z = az
            last = ms
            accepted = true
            if (++count < 3) return false
            count = 0
            cooldown = ms + 1200L
            return true
        }
    }

    data class Offset(val x: Float, val y: Float, val degrees: Float, val scale: Float = 1f)

    // 根据有符号页距旋转图标中心并在翻页中段向内收拢。
    fun orbit(x: Float, y: Float, pageOffset: Float, stride: Float, radius: Float, index: Int, count: Int): Offset {
        if (!pageOffset.isFinite() || abs(pageOffset) >= 1f || pageOffset == 0f || count < 1) return Offset(0f, 0f, 0f)
        val distance = abs(pageOffset)
        val t = (min(distance, 1f - distance) / 0.41f).coerceIn(0f, 1f)
        val weight = t * t * (3f - 2f * t)
        val ringScale = (6f / count).coerceIn(0.28f, 0.72f)
        // 图标沿当前页的可见弧均匀排布，弧端跟随分页线。
        val seam = ((0.5f - distance) * stride / radius.coerceAtLeast(1f)).coerceIn(-0.7f, 0.7f)
        val halfArc = acos(-seam)
        val center = if (pageOffset < 0f) Math.PI.toFloat() else 0f
        val angle = center + ((2f * index + 1f) / count - 1f) * halfArc
        return Offset(
            (radius * cos(angle) - x - pageOffset * stride) * weight,
            (radius * sin(angle) - y) * weight,
            -360f * pageOffset,
            1f - (1f - ringScale) * weight,
        )
    }

    // 图标以中心和碰撞盒半边长表示。
    class Body(
        val originX: Float, val originY: Float, val halfWidth: Float, val halfHeight: Float,
        var vx: Float = 0f, var vy: Float = 0f,
    ) {
        var x = originX
        var y = originY
        var degrees = 0f
        var spin = vx * 0.5f
    }

    class Gravity(private val width: Float, private val height: Float, val bodies: List<Body>) {
        private var elapsed = 0f
        private var quiet = 0f
        private var remaining = 0f
        private var gx = 0f
        private var gy = 1f

        // 只在倾斜明显改变时唤醒已落稳的图标。
        fun tilt(x: Float, y: Float): Boolean {
            if (!x.isFinite() || !y.isFinite()) return false
            val nx = x.coerceIn(-1f, 1f)
            val ny = y.coerceIn(-1f, 1f)
            if (abs(nx - gx) + abs(ny - gy) < 0.12f) return false
            gx = nx
            gy = ny
            elapsed = 0f
            quiet = 0f
            return true
        }

        // 以固定时间步推进并在静止或达到时长上限时停止申请帧。
        fun advance(seconds: Float): Boolean {
            if (bodies.isEmpty() || elapsed >= 5f || quiet >= 0.28f) return false
            if (!seconds.isFinite() || seconds <= 0f) return true
            val dt = 1f / 120f
            remaining += min(seconds, 0.08f)
            while (remaining >= dt) {
                remaining -= dt
                elapsed += dt
                for (body in bodies) {
                    body.vx += gx * height * 3.8f * dt
                    body.vy += gy * height * 3.8f * dt
                    body.y += body.vy * dt
                    body.x += body.vx * dt
                    body.degrees = (body.degrees + body.spin * dt).coerceIn(-23f, 23f)
                    confine(body)
                }
                repeat(6) {
                    for (i in bodies.indices.reversed()) {
                        val b = bodies[i]
                        for (j in i + 1 until bodies.size) collide(b, bodies[j])
                        confine(b)
                    }
                }
                quiet = if (bodies.all { abs(it.vx) + abs(it.vy) < height * 0.055f }) quiet + dt else 0f
            }
            return elapsed < 5f && quiet < 0.28f
        }

        private fun confine(b: Body) {
            val hw = min(b.halfWidth, width * 0.5f)
            val hh = min(b.halfHeight, height * 0.5f)
            val x = b.x.coerceIn(hw, width - hw)
            val y = b.y.coerceIn(hh, height - hh)
            if (x != b.x) {
                if ((b.x - x) * b.vx > 0f) b.vx *= -0.45f
                b.vy *= 0.88f
                b.spin *= 0.8f
                b.x = x
            }
            if (y != b.y) {
                if ((b.y - y) * b.vy > 0f) b.vy = if (abs(b.vy) > height * 0.12f) -b.vy * 0.31f else 0f
                b.vx *= 0.88f
                b.spin *= 0.8f
                b.y = y
            }
        }

        // 沿最小穿透轴分离图标，并交换法线方向的冲量。
        private fun collide(a: Body, b: Body) {
            val dx = b.x - a.x
            val overlapX = a.halfWidth + b.halfWidth - abs(dx)
            if (overlapX <= 0f) return
            val dy = b.y - a.y
            val overlapY = a.halfHeight + b.halfHeight - abs(dy)
            if (overlapY <= 0f) return
            if (overlapX < overlapY) {
                val sign = if (dx < 0f) -1f else 1f
                a.x -= sign * overlapX * 0.5f
                b.x += sign * overlapX * 0.5f
                val impulse = ((a.vx - b.vx) * sign).coerceAtLeast(0f) * 0.65f * sign
                a.vx -= impulse
                b.vx += impulse
            } else {
                val sign = if (dy < 0f) -1f else 1f
                a.y -= sign * overlapY * 0.5f
                b.y += sign * overlapY * 0.5f
                val impulse = ((a.vy - b.vy) * sign).coerceAtLeast(0f) * 0.6f * sign
                a.vy -= impulse
                b.vy += impulse
                a.vx *= 0.96f
                b.vx *= 0.96f
                a.spin *= 0.95f
                b.spin *= 0.95f
            }
        }
    }
}
