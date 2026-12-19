package com.coloros16.liquidglass.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// 从同一世界坐标投影三层山脊和积雪，推镜时近景视差更大
internal class AodSuperSnow {
    private val mesh = AodSuperMesh(LAYERS * ROWS * COLS, LAYERS * (COLS - 1) * (ROWS - 1) * 2)
    private val xyz = FloatArray(mesh.colors.size * 3)
    private val day = IntArray(mesh.colors.size)
    private val night = IntArray(mesh.colors.size)
    private val eye = CameraPose()
    private val view = Mat4()
    private val projection = Mat4()
    private val vp = Mat4()
    private val far = SnowMountainCamera.requiredFarPlane()
    private var lastState = Float.NaN
    private var lastWidth = 0f
    private var lastHeight = 0f
    private val anchors = arrayOf(SceneState.AOD, SceneState.LOCK, SceneState.HOME).map { state ->
        SceneCameraLerp.Pose().also { SnowMountainCamera.target(state, it) }
    }

    init {
        for (layer in 0 until LAYERS) buildLayer(layer)
    }

    private fun buildLayer(layer: Int) {
        val ridge = FloatArray(COLS)
        val step = SceneWorldLayout.RIDGE_FAR_RADIUS * 2 / (COLS - 1)
        val amp = if (layer == 0) SceneWorldLayout.RIDGE_FAR_AMP else SceneWorldLayout.RIDGE_NEAR_AMP
        val phase = if (layer == 0) 1.7f else 4.3f + (layer - 1) * 1.9f
        val baseZ = when (layer) {
            0 -> -SceneWorldLayout.RIDGE_FAR_RADIUS * .45f
            1 -> 0f
            else -> SceneWorldLayout.RIDGE_NEAR_RADIUS * .25f
        }
        for (i in ridge.indices) {
            val x = step * i - SceneWorldLayout.RIDGE_FAR_RADIUS
            val u = i.toFloat() / (COLS - 1)
            val terrain = SceneWorldLayout.ridgeHeight(u, phase, amp) - SceneWorldLayout.GROUND_Y
            val crest = when (layer) {
                0 -> 14f + terrain * .46f
                1 -> maxOf(9f + terrain * .36f, 32f - abs(x + 1f) * .86f,
                    26f - abs(x - 14f) * .95f, 24f - abs(x + 19f) * .73f)
                else -> 4.6f + terrain * .24f + (abs(x) * .26f).coerceAtMost(7f)
            }
            ridge[i] = SceneWorldLayout.GROUND_Y + crest + sin(x * 1.73f + phase) * .47f +
                sin(x * 2.91f + phase) * .28f + sin(x * .66f - phase) * 1.08f
        }
        for (j in 0 until ROWS) {
            val slope = j.toFloat() / (ROWS - 1)
            val drop = slope * slope
            for (i in ridge.indices) {
                val id = (layer * ROWS + j) * COLS + i
                val x = step * i - SceneWorldLayout.RIDGE_FAR_RADIUS
                val facet = sin(x * .77f + phase + slope * 1.8f) * .56f + sin(x * 2.25f - slope) * .44f
                val y = ridge[i] - drop * 64f + facet * slope * 3f
                xyz[id * 3] = x + slope * (sin(x * .28f) * 2.5f + facet)
                xyz[id * 3 + 1] = y
                xyz[id * 3 + 2] = baseZ + slope * 11f + facet * 1.4f
                val dx = ridge[(i + 1).coerceAtMost(COLS - 1)] - ridge[(i - 1).coerceAtLeast(0)]
                val sun = (.47f + dx * .26f / step + facet * .33f).coerceIn(0f, 1f)
                val snow = ((y + 7f + facet * 3f) * .18f).coerceIn(0f, 1f)
                val mist = if (layer == 0) .44f else if (layer == 1) .08f else 0f
                val shade = (1f - drop * 1.7f).coerceAtLeast(0f)
                val ice = snow * (.19f + sun * .81f)
                val rock = 1f - snow
                val r = 16f + rock * sun * 41f + ice * 224f + mist * 48f
                val g = 25f + rock * sun * 54f + ice * 201f + mist * 65f
                val b = 45f + rock * sun * 70f + snow * (72f + sun * 95f) + mist * 97f
                day[id] = mesh.rgb(r * shade, g * shade, b * shade)
                val dusk = shade * (.25f + snow * .48f)
                night[id] = mesh.rgb(r * dusk, g * dusk, b * dusk)
                if (i > 0 && j > 0) {
                    mesh.triangle(id - COLS - 1, id - COLS, id)
                    mesh.triangle(id - COLS - 1, id, id - 1)
                }
            }
        }
    }

    fun sample(width: Float, height: Float, state: Float): AodSuperMesh {
        if (state == lastState && width == lastWidth && height == lastHeight) return mesh
        val index = if (state < .5f) 0 else 1
        val t = (2f * state - index).coerceIn(0f, 1f)
        val a = anchors[index]
        val b = anchors[index + 1]
        eye.x = mix(a.px, b.px, t)
        eye.y = mix(a.py, b.py, t)
        eye.z = mix(a.pz, b.pz, t)
        SnowMountainCamera.anglesFromForward(mix(a.lx, b.lx, t) - eye.x,
            mix(a.ly, b.ly, t) - eye.y, mix(a.lz, b.lz, t) - eye.z, eye)
        CameraMatrices.buildView(eye, view)
        CameraMatrices.buildProjection(eye, width / height, far, projection)
        vp.multiply(projection, view)
        val m = vp.m
        val yaw = (SnowMountainCamera.MODEL_ROT[1] + SnowMountainCamera.MAX_YAW * mix(a.rot, b.rot, t)) * PI / 180
        val c = cos(yaw).toFloat()
        val s = sin(yaw).toFloat()
        val dim = mix(a.dark, b.dark, t)
        for (i in mesh.colors.indices) {
            val k = i * 3
            val x = c * xyz[k] + s * xyz[k + 2]
            val y = xyz[k + 1]
            val z = c * xyz[k + 2] - s * xyz[k]
            val distance = (m[3] * x + m[7] * y + m[11] * z + m[15]).coerceAtLeast(1f)
            val nx = (m[0] * x + m[4] * y + m[8] * z + m[12]) / distance
            val ny = (m[1] * x + m[5] * y + m[9] * z + m[13]) / distance
            mesh.xy[i * 2] = (nx + 1f) * width * .5f
            mesh.xy[i * 2 + 1] = (1f - ny) * height * .5f
            val d = day[i]
            val n = night[i]
            mesh.colors[i] = mesh.rgb(channel(d, n, 16, dim), channel(d, n, 8, dim), channel(d, n, 0, dim))
        }
        lastWidth = width
        lastHeight = height
        lastState = state
        return mesh
    }

    private fun channel(a: Int, b: Int, shift: Int, dim: Float) =
        mix(((a shr shift) and 255).toFloat(), ((b shr shift) and 255).toFloat(), dim)

    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    private companion object {
        const val LAYERS = 3
        const val COLS = SceneWorldLayout.RIDGE_SEGMENTS + 1
        const val ROWS = 7
    }
}
