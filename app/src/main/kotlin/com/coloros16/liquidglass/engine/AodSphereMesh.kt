package com.coloros16.liquidglass.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

// 仅在软件画布上投影朝向镜头的贴图网格。
internal class AodSphereMesh(textureWidth: Int, textureHeight: Int) {
    private val stride = 49
    private val rows = 24
    private val size = stride * (rows + 1)
    private val normals = FloatArray(size * 3)
    private val front = BooleanArray(size)
    val mesh = AodSuperMesh(size, (stride - 1) * rows * 2)
    val uv = FloatArray(size * 2)

    init {
        for (j in 0..rows) {
            val v = j.toDouble() / rows
            val lat = (0.5 - v) * PI
            for (i in 0 until stride) {
                val u = i.toDouble() / (stride - 1)
                val lon = (u - 0.5) * PI * 2
                val k = j * stride + i
                normals[k * 3] = (cos(lat) * cos(lon)).toFloat()
                normals[k * 3 + 1] = sin(lat).toFloat()
                normals[k * 3 + 2] = (cos(lat) * sin(lon)).toFloat()
                uv[k * 2] = (u * textureWidth).toFloat()
                uv[k * 2 + 1] = (v * textureHeight).toFloat()
            }
        }
    }

    fun project(
        w: Float, h: Float, center: FloatArray, radius: Float, fov: Float,
        rot: FloatArray, light: FloatArray, ambient: Float, alpha: Float,
    ) {
        val focal = h * .5f / tan(fov * PI / 360).toFloat()
        val z = center[2] - MoonSceneCamera.CAMERA_Z
        mesh.count = 0
        for (k in 0 until size) {
            val x = normals[k * 3]
            val y = normals[k * 3 + 1]
            val v = normals[k * 3 + 2]
            val nx = rot[0] * x + rot[1] * y + rot[2] * v
            val ny = rot[3] * x + rot[4] * y + rot[5] * v
            val nz = rot[6] * x + rot[7] * y + rot[8] * v
            val scale = focal / (z + radius * nz).coerceAtLeast(.001f)
            mesh.xy[k * 2] = w * .5f - (center[0] + radius * nx) * scale
            mesh.xy[k * 2 + 1] = h * .5f - (center[1] + radius * ny) * scale
            front[k] = center[0] * nx + center[1] * ny + z * nz < -radius
            val dot = (nx * light[0] + ny * light[1] + nz * light[2]).coerceIn(0f, 1f)
            val gray = ((ambient + (1f - ambient) * dot) * 255f).toInt()
            mesh.colors[k] = ((alpha * 255).toInt() shl 24) or (gray * 0x010101)
            if (k >= stride && k % stride != 0) {
                val a = k - stride - 1
                if (front[a] || front[a + 1] || front[k]) mesh.triangle(a, a + 1, k)
                if (front[a] || front[k - 1] || front[k]) mesh.triangle(a, k, k - 1)
            }
        }
    }
}
