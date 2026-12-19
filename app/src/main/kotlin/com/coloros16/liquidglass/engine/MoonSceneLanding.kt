package com.coloros16.liquidglass.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 月球场景的落地点求值：三态目标位姿、落地点下标、过渡曲线与位姿插值。
 *
 * 落地点表的数据列是月球位置，欧拉角列是月球朝向，光照列是光照欧拉角。
 * 纯 JVM，不依赖 Android。
 */
object MoonSceneLanding {

    /** 落地点切换时长（毫秒）。 */
    const val LAND_MS = 1500L

    /** 桌面落地点下标：未指定落点时的默认值。 */
    const val HOME_DEFAULT_INDEX = 0

    // 翻页只改变球体位姿，世界空间主光沿用首页方向。
    private val homeLight = FloatArray(3).also {
        lightDirection(MoonSceneCamera.HOME_PHRASES[HOME_DEFAULT_INDEX].lightRot, it)
    }

    /** 弹簧插值参数。 */
    private const val DAMPING = 0.9f
    private const val RESPONSE = 0.85f

    /** 一组月球位姿：位置 xyz、月球欧拉角 xyz（度）、朝光源方向 xyz。 */
    class Pose {
        val pos = FloatArray(3)
        val euler = FloatArray(3)
        val light = floatArrayOf(0f, 0f, -1f)

        fun copyFrom(o: Pose) {
            pos[0] = o.pos[0]; pos[1] = o.pos[1]; pos[2] = o.pos[2]
            euler[0] = o.euler[0]; euler[1] = o.euler[1]; euler[2] = o.euler[2]
            light[0] = o.light[0]; light[1] = o.light[1]; light[2] = o.light[2]
        }
    }

    /** 落地点数量：息屏无落地点，锁屏 15 个、桌面 5 个。 */
    fun count(state: SceneState): Int = when (state) {
        SceneState.AOD -> 0
        SceneState.LOCK -> MoonSceneCamera.LOCK_PHRASES.size
        SceneState.HOME -> MoonSceneCamera.HOME_PHRASES.size
    }

    /**
     * 落地点下标：锁屏在表内随机，上一态已是静态锁屏时沿用旧下标；
     * 桌面用外部事件指定的落点，未指定时取默认值，越界夹紧到表内。
     */
    fun indexFor(
        state: SceneState,
        previousWasStaticLock: Boolean,
        previousLockIndex: Int,
        random: Random,
        homeIndex: Int = HOME_DEFAULT_INDEX,
    ): Int = when (state) {
        SceneState.AOD -> -1
        SceneState.LOCK -> MoonScenePhrase.lockLandingIndex(previousWasStaticLock, previousLockIndex, random)
        SceneState.HOME -> homeIndex.coerceIn(0, MoonSceneCamera.HOME_PHRASES.size - 1)
    }

    /** 三态目标位姿；[aodLight] 为息屏使用的朝光源方向，落地点越界夹紧到表两端。 */
    fun target(state: SceneState, index: Int, aodLight: FloatArray, out: Pose) {
        when (state) {
            SceneState.AOD -> {
                out.pos[0] = 0f
                out.pos[1] = MoonSceneCamera.MOON_AOD_Y[MoonSceneCamera.AOD_REST_PHASE]
                out.pos[2] = MoonSceneCamera.MOON_Z
                copy3(MoonSceneCamera.START_MOON_EULER, out.euler)
                copy3(aodLight, out.light)
            }
            SceneState.LOCK -> applyPhrase(MoonSceneCamera.LOCK_PHRASES, index, out)
            SceneState.HOME -> applyPhrase(MoonSceneCamera.HOME_PHRASES, index, out, homeLight)
        }
    }

    private fun applyPhrase(table: List<MoonSceneCamera.Phrase>, index: Int, out: Pose, fixedLight: FloatArray? = null) {
        val phrase = table[index.coerceIn(0, table.size - 1)]
        copy3(phrase.data, out.pos)
        copy3(phrase.moonRot, out.euler)
        if (fixedLight != null) copy3(fixedLight, out.light) else lightDirection(phrase.lightRot, out.light)
    }

    /** 弹簧过渡曲线：0 起步、末端略过冲后回落，与时长归一化进度配合。 */
    fun springFraction(t: Float): Float {
        val p = t.coerceIn(0f, 1f)
        val w2 = (2.0 * PI / RESPONSE).let { it * it }
        val twoZetaW = DAMPING * 4.0 * PI / RESPONSE
        val wd = sqrt((4.0 * w2 - twoZetaW * twoZetaW).coerceAtLeast(0.0)) / 2.0
        if (wd <= 1e-9) return p
        val decay = -twoZetaW / 2.0
        val sinCoef = -(twoZetaW / 2.0) / wd
        return (exp(decay * p) * (-cos(wd * p) + sinCoef * sin(wd * p)) + 1.0).toFloat()
    }

    /** 欧拉角按最短弧逐轴线性插值，写入 [out]。 */
    fun lerpEuler(from: FloatArray, to: FloatArray, t: Float, out: FloatArray) {
        for (k in 0 until 3) {
            var d = (to[k] - from[k]) % 360f
            if (d > 180f) d -= 360f
            if (d < -180f) d += 360f
            out[k] = from[k] + d * t
        }
    }

    /** 方向向量插值并归一化；退化时取起点。 */
    fun lerpDirection(from: FloatArray, to: FloatArray, t: Float, out: FloatArray) {
        val x = from[0] + (to[0] - from[0]) * t
        val y = from[1] + (to[1] - from[1]) * t
        val z = from[2] + (to[2] - from[2]) * t
        val len = sqrt(x * x + y * y + z * z)
        if (len < 1e-6f) {
            copy3(from, out)
            return
        }
        out[0] = x / len
        out[1] = y / len
        out[2] = z / len
    }

    /** 整组位姿插值：位置线性、朝向最短弧、光照方向插值。 */
    fun lerpPose(from: Pose, to: Pose, t: Float, out: Pose) {
        for (k in 0 until 3) out.pos[k] = from.pos[k] + (to.pos[k] - from.pos[k]) * t
        lerpEuler(from.euler, to.euler, t, out.euler)
        lerpDirection(from.light, to.light, t, out.light)
    }

    /**
     * 欧拉角转旋转矩阵（YXZ 次序，行主序写入 [out] 的 9 个元素）。
     *
     * 角度单位为度。
     */
    fun rotationYXZ(eulerDeg: FloatArray, out: FloatArray) {
        val y = Math.toRadians(eulerDeg[1].toDouble())
        val x = Math.toRadians(eulerDeg[0].toDouble())
        val z = Math.toRadians(eulerDeg[2].toDouble())
        val cy = cos(y); val sy = sin(y)
        val cx = cos(x); val sx = sin(x)
        val cz = cos(z); val sz = sin(z)
        out[0] = (cy * cz + sy * sx * sz).toFloat()
        out[1] = (cz * sy * sx - cy * sz).toFloat()
        out[2] = (cx * sy).toFloat()
        out[3] = (cx * sz).toFloat()
        out[4] = (cz * cx).toFloat()
        out[5] = (-sx).toFloat()
        out[6] = (cy * sx * sz - cz * sy).toFloat()
        out[7] = (cy * cz * sx + sy * sz).toFloat()
        out[8] = (cy * cx).toFloat()
    }

    /**
     * 月球本体旋转矩阵：在 [rotationYXZ] 基础上做 x 轴镜像，
     * 与场景相机所处的坐标系手性一致。
     */
    fun moonRotation(eulerDeg: FloatArray, out: FloatArray) {
        rotationYXZ(eulerDeg, out)
        out[1] = -out[1]
        out[2] = -out[2]
        out[3] = -out[3]
        out[6] = -out[6]
    }

    /**
     * 光照欧拉角转朝光源方向（单位向量），写入 [out] 的 3 个元素。
     *
     * 光照列给出的是光线传播方向，着色器需要的是朝向光源的方向，两者取反。
     */
    fun lightDirection(eulerDeg: FloatArray, out: FloatArray) {
        val rot = FloatArray(9)
        rotationYXZ(eulerDeg, rot)
        val x = rot[2]
        val y = -rot[5]
        val z = -rot[8]
        val len = sqrt(x * x + y * y + z * z)
        if (len < 1e-6f) {
            out[0] = 0f
            out[1] = 0f
            out[2] = -1f
            return
        }
        out[0] = x / len
        out[1] = y / len
        out[2] = z / len
    }

    private fun copy3(src: FloatArray, dst: FloatArray) {
        dst[0] = src[0]
        dst[1] = src[1]
        dst[2] = src[2]
    }
}
