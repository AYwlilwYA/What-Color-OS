package com.coloros16.liquidglass.engine

/**
 * 跟随壁纸样式在息屏画哪颗天体：把 3D 场景种类映射成可画的贴图球。
 *
 * 贴图球体和附加图形分层绘制。
 * 曲线模式（场景 id 为空）沿用月球近似，避免改变既有观感。
 */
object AodBodyScene {

    /** 可画天体；null 表示该场景在息屏不画世界球体。 */
    fun bodyOf(kind: Scene3DKind): Scene3DKind? = when (kind) {
        Scene3DKind.MOON, Scene3DKind.EARTH, Scene3DKind.MARS, Scene3DKind.SATURN -> kind
        Scene3DKind.CURVE -> Scene3DKind.MOON
        Scene3DKind.SNOW_MOUNTAIN, Scene3DKind.GEOMETRY -> null
    }

    fun planetLight(out: FloatArray) {
        out[0] = -0.68f
        out[1] = 0.4f
        out[2] = -0.62f
    }

    fun frame(kind: Scene3DKind, center: FloatArray, fov: Float, aspect: Float, progress: Float, out: FloatArray) {
        center.copyInto(out, endIndex = 3)
        out[3] = progress.coerceIn(0f, 1f)
        if (!kind.framed) return
        val half = kotlin.math.tan(Math.toRadians(fov.toDouble() * 0.5)).toFloat()
        val x = half * aspect.coerceAtLeast(0.001f)
        val distance = kind.fitExtent * kind.radius / (kind.fitFrac * x).coerceAtLeast(0.0001f)
        val z = (center[2] - MoonSceneCamera.CAMERA_Z).coerceAtLeast(0.001f)
        out[0] = (center[0] / (z * x)).coerceIn(-0.5f, 0.5f) * distance * x
        out[1] = (center[1] / (z * half)).coerceIn(-0.5f, 0.5f) * distance * half
        out[2] = MoonSceneCamera.CAMERA_Z + distance
    }

    /** 球半径按场景种类的相对倍率放大；月球倍率 1，与既有息屏机位一致。 */
    fun radiusOf(kind: Scene3DKind): Float = if (kind == Scene3DKind.MOON) 1f else kind.radius

    /** 暗面环境光沿用场景真值，行星比月球更暗。 */
    fun ambientOf(kind: Scene3DKind, moonAmbient: Float): Float =
        if (kind == Scene3DKind.MOON) moonAmbient else kind.ambient
}
