package com.coloros16.liquidglass.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

// 以球体相同的垂直视角把局部顶点投到画布
internal class AodSuperProjection {
    private var focal = 0f
    private var halfW = 0f
    private var halfH = 0f
    private var cx = 0f
    private var cy = 0f
    private var depth = 0f
    private var lastFov = 0f
    var revision = 0L
        private set

    fun set(w: Float, h: Float, center: FloatArray, fov: Float): Boolean {
        if (!w.isFinite() || !h.isFinite() || w <= 0f || h <= 0f || fov !in 1f..175f || center.size < 3) return false
        val z = center[2] - MoonSceneCamera.CAMERA_Z
        if (!center[0].isFinite() || !center[1].isFinite() || !z.isFinite() || z <= 2.2f) return false
        if (cx == center[0] && cy == center[1] && depth == z && lastFov == fov &&
            halfW == w * .5f && halfH == h * .5f) return true
        cx = center[0]
        cy = center[1]
        depth = z
        lastFov = fov
        halfW = w * .5f
        halfH = h * .5f
        focal = halfH / tan(fov * (PI / 360.0)).toFloat()
        revision++
        return true
    }

    fun project(x: Float, y: Float, z: Float, xy: FloatArray, offset: Int) {
        val scale = focal / (depth + z)
        xy[offset] = halfW - (cx + x) * scale
        xy[offset + 1] = halfH - (cy + y) * scale
    }

    // 纹理横轴沿半径，纵轴绕半圈，近侧在负 Z
    fun ring(front: Boolean, xy: FloatArray) {
        var out = 0
        for (i in 0..ARCS) {
            val sx = arcX[i]
            val sz = if (front) -arcZ[i] else arcZ[i]
            for (j in 0..BANDS) {
                val r = radii[j]
                project(sx * r, -sz * tiltSin * r, sz * tiltCos * r, xy, out)
                out += 2
            }
        }
    }

    companion object {
        const val BANDS = 6
        const val ARCS = 128
        const val RING_FLOATS = (BANDS + 1) * (ARCS + 1) * 2
        private val tiltSin = sin(26.7 * PI / 180.0).toFloat()
        private val tiltCos = cos(26.7 * PI / 180.0).toFloat()
        private val arcX = FloatArray(ARCS + 1) { cos(PI * it / ARCS).toFloat() }
        private val arcZ = FloatArray(ARCS + 1) { if (it == ARCS) 0f else sin(PI * it / ARCS).toFloat() }
        private val radii = FloatArray(BANDS + 1) {
            Scene3DKind.SATURN.radius * (1.35f + (Scene3DKind.SATURN.fitExtent - 1.35f) * it / BANDS)
        }

        fun progress(center: FloatArray, fov: Float): Float {
            if (center.size > 3 && center[3].isFinite()) return center[3].coerceIn(0f, 1f)
            if (!fov.isFinite()) return 0f
            val mid = MoonSceneCamera.FOV_LOCK
            val state = if (fov >= mid) {
                (MoonSceneCamera.FOV_AOD - fov) / (MoonSceneCamera.FOV_AOD - mid) * .5f
            } else .5f + (mid - fov) / (mid - MoonSceneCamera.FOV_HOME) * .5f
            return state.coerceIn(0f, 1f)
        }
    }
}

// 缓存投影坐标、顶点颜色与按深度绘制的三角形索引
internal class AodSuperMesh(vertices: Int, triangles: Int) {
    val xy = FloatArray(vertices * 2)
    val colors = IntArray(vertices)
    val indices = ShortArray(triangles * 3)
    var count = 0

    fun triangle(a: Int, b: Int, c: Int) {
        indices[count++] = a.toShort()
        indices[count++] = b.toShort()
        indices[count++] = c.toShort()
    }

    fun rgb(r: Float, g: Float, b: Float): Int =
        -0x1000000 or (r.toInt().coerceIn(0, 255) shl 16) or
            (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)
}
