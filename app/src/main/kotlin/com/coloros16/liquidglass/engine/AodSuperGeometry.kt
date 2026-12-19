package com.coloros16.liquidglass.engine

import java.util.Arrays
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// 将圆环和三个立方体一起投影，按可见面深度合并成一次绘制
internal class AodSuperGeometry {
    private val model = FloatArray(VERTICES * 6)
    private val faces = ShortArray(TRIANGLES * 3)
    private val depth = FloatArray(VERTICES)
    private val order = LongArray(TRIANGLES)
    private val euler = floatArrayOf(24f, 0f, 0f)
    private val rotation = FloatArray(9)
    private val mesh = AodSuperMesh(VERTICES, TRIANGLES)
    private var vertexCount = 0
    private var faceSize = 0
    private var lastCamera: AodSuperProjection? = null
    private var lastRevision = -1L
    private var lastState = Float.NaN

    init {
        for (i in 0 until SEGMENTS) {
            val u = 2.0 * PI * i / SEGMENTS
            val cu = cos(u).toFloat()
            val su = sin(u).toFloat()
            for (j in 0 until TUBE) {
                val v = 2.0 * PI * j / TUBE
                val cv = cos(v).toFloat()
                val sv = sin(v).toFloat()
                val radius = 1f + .1f * cv
                vertex(cu * radius, .1f * sv, su * radius, cu * cv, sv, su * cv)
                val a = i * TUBE
                val b = (i + 1) % SEGMENTS * TUBE
                val k = (j + 1) % TUBE
                quad(a + j, a + k, b + k, b + j)
            }
        }
        cube(-.46f, .30f, .24f, .17f)
        cube(.55f, -.20f, -.28f, .13f)
        cube(.06f, .46f, .52f, .10f)
    }

    private fun vertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) {
        val offset = vertexCount++ * 6
        model[offset] = x
        model[offset + 1] = y
        model[offset + 2] = z
        model[offset + 3] = nx
        model[offset + 4] = ny
        model[offset + 5] = nz
    }

    private fun quad(a: Int, b: Int, c: Int, d: Int) {
        faces[faceSize++] = a.toShort()
        faces[faceSize++] = b.toShort()
        faces[faceSize++] = c.toShort()
        faces[faceSize++] = a.toShort()
        faces[faceSize++] = c.toShort()
        faces[faceSize++] = d.toShort()
    }

    private fun cube(x: Float, y: Float, z: Float, size: Float) {
        val p = FloatArray(3)
        val n = FloatArray(3)
        for (axis in 0..2) for (side in -1..1 step 2) {
            val start = vertexCount
            n.fill(0f)
            n[axis] = side.toFloat()
            p[axis] = size * side
            for (corner in 0..3) {
                p[(axis + 1) % 3] = if (corner == 0 || corner == 3) -size else size
                p[(axis + 2) % 3] = if (corner < 2) -size * side else size * side
                vertex(x + p[0], y + p[1], z + p[2], n[0], n[1], n[2])
            }
            quad(start, start + 1, start + 2, start + 3)
        }
    }

    fun sample(camera: AodSuperProjection, state: Float): AodSuperMesh {
        if (lastCamera === camera && lastRevision == camera.revision && lastState == state) return mesh
        euler[1] = 10f * SceneCameraLerp.SETTLE_SECONDS * state
        MoonSceneLanding.rotationYXZ(euler, rotation)
        val r = Scene3DKind.GEOMETRY.radius
        for (i in 0 until vertexCount) {
            val k = i * 6
            val x = dot(0, k) * r
            val y = dot(3, k) * r
            val z = dot(6, k) * r
            camera.project(x, y, z, mesh.xy, i * 2)
            depth[i] = z
            val nx = dot(0, k + 3)
            val ny = dot(3, k + 3)
            val nz = dot(6, k + 3)
            val lit = (-.7255f * nx + .6561f * ny + .208f * nz).coerceIn(0f, 1f)
            val edge = 1f - (-nz).coerceIn(0f, 1f)
            val glint = (-.577f * nx + .522f * ny - .629f * nz).coerceIn(0f, 1f)
            val s2 = glint * glint
            val s8 = s2 * s2 * s2 * s2
            val sheen = s8 * s8 * s8 * 120f
            val base = 255f * (.12f + .88f * lit)
            val rim = 76.5f * edge * edge
            mesh.colors[i] = mesh.rgb(.70f * base + .45f * rim + sheen,
                .64f * base + .55f * rim + sheen, .50f * base + .70f * rim + sheen)
        }
        val xy = mesh.xy
        var visible = 0
        for (f in 0 until faceSize step 3) {
            val a = faces[f].toInt() * 2
            val b = faces[f + 1].toInt() * 2
            val c = faces[f + 2].toInt() * 2
            val signed = (xy[b] - xy[a]) * (xy[c + 1] - xy[a + 1]) - (xy[c] - xy[a]) * (xy[b + 1] - xy[a + 1])
            if (signed >= 0f) continue
            val z = depth[a / 2] + depth[b / 2] + depth[c / 2]
            order[visible++] = ((-z * 100000f).toLong() shl 16) or f.toLong()
        }
        Arrays.sort(order, 0, visible)
        mesh.count = 0
        for (i in 0 until visible) {
            val f = order[i].toInt() and 0xffff
            mesh.triangle(faces[f].toInt(), faces[f + 1].toInt(), faces[f + 2].toInt())
        }
        lastCamera = camera
        lastRevision = camera.revision
        lastState = state
        return mesh
    }

    private fun dot(row: Int, k: Int): Float =
        rotation[row] * model[k] + rotation[row + 1] * model[k + 1] + rotation[row + 2] * model[k + 2]

    private companion object {
        const val SEGMENTS = 96
        const val TUBE = 20
        const val VERTICES = SEGMENTS * TUBE + 3 * 6 * 4
        const val TRIANGLES = SEGMENTS * TUBE * 2 + 3 * 6 * 2
    }
}
