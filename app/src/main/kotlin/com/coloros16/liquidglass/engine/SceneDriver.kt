package com.coloros16.liquidglass.engine

/**
 * 三态场景相机驱动的共用接口：壁纸服务按场景 id 选择具体实现。
 *
 * 驱动自身不起线程也不排定时器，帧由调用方帧回调驱动。
 */
interface SceneDriver {

    val current: SceneCameraLerp.Pose
    val target: SceneCameraLerp.Pose
    val state: SceneState

    /** 换目标态；[snap] 为真时直接落到目标并清零过渡计时。 */
    fun retarget(next: SceneState, snap: Boolean): Boolean

    /** 首次建立：直接摆到该态，不走过渡。 */
    fun reset(to: SceneState)

    /** 推进一帧；[deltaMs] 为距上一帧的毫秒差。 */
    fun advance(deltaMs: Long)

    fun needsFrame(): Boolean

    fun pose(): CameraPose

    fun farPlane(): Float

    fun dark(): Float

    fun rot(): Float
}
