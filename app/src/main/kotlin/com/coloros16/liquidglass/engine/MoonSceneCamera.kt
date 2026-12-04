package com.coloros16.liquidglass.engine

/**
 * 月球场景的相机与关键帧真值：三态 FOV、固定机位、息屏三相位与三张位姿表。
 *
 * 真值抄自厂商场景播放器明文，逐值抄录不作推算。
 * 相机机位三态不变（位置 (0,0,-22)、注视 (0,0,1)），三态差异由 FOV 与月球/卫星位姿承担。
 */
object MoonSceneCamera {

    /** 三态视场角（度）。 */
    const val FOV_AOD = 18f
    const val FOV_LOCK = 15f
    const val FOV_HOME = 10f
    const val FOV_FLY_AWAY = 14f
    const val FOV_ZOOM_INTERVAL = 0.5f

    /** 机位：相机在 -Z、注视 +Z；三态共用同一机位。 */
    const val CAMERA_Z = -22f
    const val CAMERA_Z_FLY = -27f
    const val LOOK_Z = 1f

    /** 状态量：息屏 0、锁屏 0.5、桌面 1。 */
    const val STATE_AOD = 0f
    const val STATE_LOCK = 0.5f
    const val STATE_HOME = 1f

    /** 暗态通道：息屏与桌面为 1，锁屏为 0。 */
    const val DARK_AOD = 1f
    const val DARK_LOCK = 0f
    const val DARK_HOME = 1f

    /** 月球息屏三相位纵向位置（z 恒 1.2），按渲染分辨率各一组。 */
    const val MOON_Z = 1.2f
    const val MOON_RADIUS = 1f
    const val AOD_REST_PHASE = 1
    val MOON_AOD_Y = floatArrayOf(0.9f, 0.1f, -0.7f)
    val MOON_AOD_Y_MID = floatArrayOf(1.0f, 0.2f, -0.6f)
    val MOON_AOD_Y_HIGH = floatArrayOf(1.1f, 0.3f, -0.5f)
    const val MOON_AOD_OFF_Y = 0.87f

    /** 月球与光照的起始欧拉角（度）。 */
    val START_MOON_EULER = floatArrayOf(11.412f, 92.551f, -11.53f)
    val START_LIGHT_EULER = floatArrayOf(189.6f, 129.874f, 180f)

    /** 卫星关键位姿（位置 xyz / 欧拉角 xyz，单位米与度）。 */
    val SATELLITE_LOCK_KEY_POS = floatArrayOf(1.016f, -1.087f, 0.234f)
    val SATELLITE_LOCK_KEY_EULER = floatArrayOf(-0.087f, -215.65f, 41.955f)
    val SATELLITE_LOCK_END_POS = floatArrayOf(0.8f, -0.74f, -1.01f)
    val SATELLITE_LOCK_END_EULER = floatArrayOf(-27.911f, -144.944f, 39.12f)
    val SATELLITE_HOME_KEY_POS = floatArrayOf(1.016f, -1.087f, 0.234f)
    val SATELLITE_AOD_POS = floatArrayOf(0.55f, 0.76f, 1.747f)
    val SATELLITE_AOD_EULER = floatArrayOf(4.921f, -228.37f, 42.465f)
    val SATELLITE_LOCK_ROT_EULER = floatArrayOf(-27.911f, -144.944f, 77.702f)
    const val SATELLITE_MAX_SCALE = 1f
    const val SATELLITE_MIN_SCALE = 0.1f
    const val SATELLITE_KEY_SCALE = 0.2f

    /** 图层掩码：月球 / 天空 / 卫星各一位，五块碎片各一位。 */
    const val LAYER_MOON = 1
    const val LAYER_SKY = 2
    const val LAYER_SATELLITE = 128
    val LAYER_PARTS = intArrayOf(4, 8, 16, 32, 64)
    const val LAYER_ALL_PARTS = 124

    /** 相机横向位移上限与息屏渲染倍率。 */
    const val MAX_X_SHIFT = 0.25f
    const val AOD_RES = 0.9f

    /** 桌面页偏移到镜头横向位移（NDC，正数右移）：页偏移 0/1 对应 ∓上限，居中为 0。 */
    fun projectionShiftX(offsetX: Float): Float {
        val o = offsetX.coerceIn(0f, 1f)
        return (0.5f - o) * 2f * MAX_X_SHIFT
    }

    /** 动画时长（毫秒）：进度、自转、落地点切换、卫星分段、飞离两段、镜头位移。 */
    const val PROGRESS_MS = 4000L
    const val AUTO_ROT_MS = 3000L
    const val LAND_SWITCH_MS = 500L
    const val SATELLITE_AOD_FIRST_MS = 400L
    const val SATELLITE_HOME_MS = 600L
    const val SATELLITE_ROT_MS = 3000L
    const val FLY_AWAY_MS = 500L
    const val FLY_COME_MS = 1000L
    const val SHIFT_MS = 4000L

    /** 息屏相位使用的渲染分辨率档位。 */
    enum class AodResolution { LOW, MID, HIGH }

    /** 一组位姿关键帧：光照欧拉、月球欧拉、附加通道。 */
    class Phrase(val lightRot: FloatArray, val moonRot: FloatArray, val data: FloatArray)

    /** 息屏相位表（15 组）：月球绕 y 从 -180° 扫到 +156.6°。 */
    val MOON_PHRASES: List<Phrase> = listOf(
        Phrase(floatArrayOf(0f, -180f, 0f), floatArrayOf(17.24f, 99.89f, -11.53f), floatArrayOf(-100f, 0f, 0f)),
        Phrase(floatArrayOf(-5.5f, -143f, 180f), floatArrayOf(17.24f, 99.89f, -11.53f), floatArrayOf(-90f, 0.5f, 0f)),
        Phrase(floatArrayOf(-9.6f, -126.5f, 0f), floatArrayOf(17.24f, 99.89f, -11.53f), floatArrayOf(-83.2f, 0.7f, 0f)),
        Phrase(floatArrayOf(-9.6f, -120.7f, 0f), floatArrayOf(16.61f, 97.3f, -11.53f), floatArrayOf(-66.6f, 0.7f, 0f)),
        Phrase(floatArrayOf(-9.6f, -88.8f, 0f), floatArrayOf(15.62f, 96.6f, -11.53f), floatArrayOf(-50f, 0.7f, 0f)),
        Phrase(floatArrayOf(-9.6f, -61.1f, 0f), floatArrayOf(13f, 94.3f, -11.53f), floatArrayOf(-33.2f, 0.85f, 0f)),
        Phrase(floatArrayOf(-9.6f, -47.3f, 0f), floatArrayOf(11f, 92.1f, -11.53f), floatArrayOf(-16.6f, 0.85f, 0f)),
        Phrase(floatArrayOf(0f, 0f, 0f), floatArrayOf(5.3f, 90.2f, -11.5f), floatArrayOf(0f, 1f, 0f)),
        Phrase(floatArrayOf(-18.8f, 38.05f, 0f), floatArrayOf(3.7f, 85f, -11.53f), floatArrayOf(16.6f, 0.85f, 0f)),
        Phrase(floatArrayOf(-24.8f, 49.5f, 0f), floatArrayOf(-20.6f, 79.8f, -11.53f), floatArrayOf(33.2f, 0.85f, 0f)),
        Phrase(floatArrayOf(-17.8f, 90.2f, 0f), floatArrayOf(-27f, 69.3f, -11.5f), floatArrayOf(50f, 0.7f, 0f)),
        Phrase(floatArrayOf(-19.6f, 114.2f, 0f), floatArrayOf(-6.4f, 98.2f, 14.9f), floatArrayOf(66.6f, 0.7f, 0f)),
        Phrase(floatArrayOf(-15.9f, 129.08f, 0f), floatArrayOf(-6f, 76.6f, 0.3f), floatArrayOf(83.2f, 0.7f, 0f)),
        Phrase(floatArrayOf(-4.4f, 139.02f, 0f), floatArrayOf(7.9f, 95.6f, -4.3f), floatArrayOf(90f, 0.7f, 0f)),
        Phrase(floatArrayOf(4.6f, 156.6f, 0f), floatArrayOf(17.2f, 99.89f, -11.53f), floatArrayOf(100f, 0.5f, 0f)),
    )

    /** 锁屏落地点表（15 组）：前三组共用同一光照与附加通道。 */
    val LOCK_PHRASES: List<Phrase> = listOf(
        Phrase(floatArrayOf(-115.2f, 98.1f, 119.5f), floatArrayOf(117.9f, 7.4f, -27.9f), floatArrayOf(-0.7f, 0.3f, -15.3f)),
        Phrase(floatArrayOf(-115.2f, 98.1f, 119.5f), floatArrayOf(-172.2f, 26f, 18.7f), floatArrayOf(-0.7f, 0.3f, -15.3f)),
        Phrase(floatArrayOf(-115.2f, 98.1f, 119.5f), floatArrayOf(-165.7f, -31.1f, 58.9f), floatArrayOf(-0.7f, 0.3f, -15.3f)),
        Phrase(floatArrayOf(-115.2f, 98.1f, 119.5f), floatArrayOf(-158.5f, 77f, 0.5f), floatArrayOf(-0.7f, 0.3f, -15.3f)),
        Phrase(floatArrayOf(-115.2f, 98.1f, 119.5f), floatArrayOf(-106.3f, 35.8f, -13.4f), floatArrayOf(-0.7f, 0.3f, -15.3f)),
        Phrase(floatArrayOf(37.9f, 97.8f, 0f), floatArrayOf(-25.6f, -5.5f, 123.7f), floatArrayOf(0.6f, -0.1f, -13.3f)),
        Phrase(floatArrayOf(37.9f, 97.8f, 0f), floatArrayOf(-53.2f, 186.4f, -43f), floatArrayOf(0.6f, -0.1f, -13.3f)),
        Phrase(floatArrayOf(37.9f, 97.8f, 0f), floatArrayOf(-97.1f, 5.3f, 126.4f), floatArrayOf(0.6f, -0.1f, -13.3f)),
        Phrase(floatArrayOf(37.9f, 97.8f, 0f), floatArrayOf(-49.8f, -30.2f, 121.8f), floatArrayOf(0.6f, -0.1f, -13.3f)),
        Phrase(floatArrayOf(37.9f, 97.8f, 0f), floatArrayOf(-81.3f, 7.9f, 135.7f), floatArrayOf(0.6f, -0.1f, -13.3f)),
        Phrase(floatArrayOf(146.9f, 85.5f, 180f), floatArrayOf(-167.9f, 60.7f, -23.09f), floatArrayOf(-0.7f, 0.3f, -15.3f)),
        Phrase(floatArrayOf(146.9f, 85.5f, 180f), floatArrayOf(-59.8f, -65.4f, 61.8f), floatArrayOf(-0.7f, 0.3f, -15.3f)),
        Phrase(floatArrayOf(146.9f, 85.5f, 180f), floatArrayOf(23.7f, 61.3f, 8.7f), floatArrayOf(-0.7f, 0.3f, -15.3f)),
        Phrase(floatArrayOf(146.9f, 85.5f, 180f), floatArrayOf(45.5f, -28.8f, -73f), floatArrayOf(-0.7f, 0.3f, -15.3f)),
        Phrase(floatArrayOf(146.9f, 85.5f, 180f), floatArrayOf(60.5f, 0.9f, -17.1f), floatArrayOf(-0.7f, 0.3f, -15.3f)),
    )

    /** 桌面落地点表（5 组）。 */
    val HOME_PHRASES: List<Phrase> = listOf(
        Phrase(floatArrayOf(187.9f, 124.4f, 180f), floatArrayOf(-19.3f, 76.43f, -15.4f), floatArrayOf(-0.11f, -0.05f, -15.92f)),
        Phrase(floatArrayOf(159.3f, 128.51f, 180f), floatArrayOf(130.9f, 118.2f, -24.1f), floatArrayOf(0f, 0f, -16.8f)),
        Phrase(floatArrayOf(35.2f, 45.64f, 0f), floatArrayOf(7.1f, -132.7f, -21.18f), floatArrayOf(0f, 0f, -15.07f)),
        Phrase(floatArrayOf(147.7f, 117.48f, 180f), floatArrayOf(-36.2f, 38.3f, -25.9f), floatArrayOf(-0.02f, -0.07f, -16.63f)),
        Phrase(floatArrayOf(-2.7f, 49.8f, 0f), floatArrayOf(-57.3f, 189.6f, -94.5f), floatArrayOf(0f, 0f, -16.4f)),
    )

    fun fovOf(state: SceneState): Float = when (state) {
        SceneState.AOD -> FOV_AOD
        SceneState.LOCK -> FOV_LOCK
        SceneState.HOME -> FOV_HOME
    }

    fun darkOf(state: SceneState): Float = when (state) {
        SceneState.AOD -> DARK_AOD
        SceneState.LOCK -> DARK_LOCK
        SceneState.HOME -> DARK_HOME
    }

    fun stateValueOf(state: SceneState): Float = when (state) {
        SceneState.AOD -> STATE_AOD
        SceneState.LOCK -> STATE_LOCK
        SceneState.HOME -> STATE_HOME
    }

    /** 状态量到视场角的分段线性映射：息屏→锁屏、锁屏→桌面两段，越界夹紧。 */
    fun fovAt(stateValue: Float): Float {
        val s = stateValue.coerceIn(STATE_AOD, STATE_HOME)
        return if (s <= STATE_LOCK) {
            FOV_AOD + (FOV_LOCK - FOV_AOD) * (s - STATE_AOD) / (STATE_LOCK - STATE_AOD)
        } else {
            FOV_LOCK + (FOV_HOME - FOV_LOCK) * (s - STATE_LOCK) / (STATE_HOME - STATE_LOCK)
        }
    }

    /** 三态机位相同：位置 (0,0,-22)、注视 (0,0,1)；旋转与高度通道不使用。 */
    fun target(state: SceneState, out: SceneCameraLerp.Pose) {
        out.px = 0f; out.py = 0f; out.pz = CAMERA_Z
        out.lx = 0f; out.ly = 0f; out.lz = LOOK_Z
        out.dark = darkOf(state)
        out.rot = 0f
        out.height = 0f
        out.state = stateValueOf(state)
        out.elapsed = 0f
    }

    /** 息屏月球位置：相位 0..2，按分辨率取纵向值，越界夹紧。 */
    fun moonAodPosition(phase: Int, resolution: AodResolution, out: FloatArray) {
        val idx = phase.coerceIn(0, 2)
        val table = when (resolution) {
            AodResolution.LOW -> MOON_AOD_Y
            AodResolution.MID -> MOON_AOD_Y_MID
            AodResolution.HIGH -> MOON_AOD_Y_HIGH
        }
        out[0] = 0f
        out[1] = table[idx]
        out[2] = MOON_Z
    }

    /** 息屏偏移位置：息屏关闭动画的终点。 */
    fun moonAodOffPosition(out: FloatArray) {
        out[0] = 0f
        out[1] = MOON_AOD_OFF_Y
        out[2] = MOON_Z
    }
}
