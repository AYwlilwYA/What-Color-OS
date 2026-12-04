package com.coloros16.liquidglass.engine

/**
 * 息屏月球交接求值：把系统边进度映射成壁纸同一颗月球的位姿与视场角。
 *
 * 壁纸侧用 1500ms 弹簧从源态落到目标态；本件按边时长换算出同一时刻的弹簧进度，
 * 供 AOD 蒙层在淡出前与壁纸逐帧对齐。纯 JVM，不依赖 Android。
 */
object MoonSceneHandoff {

    /** 复用求值结果，避免逐帧分配。 */
    class Sample {
        internal val from = MoonSceneLanding.Pose()
        internal val to = MoonSceneLanding.Pose()
        val pose = MoonSceneLanding.Pose()
        var fovDeg = MoonSceneCamera.FOV_AOD
    }

    /**
     * 按边进度 [t] 求月球位姿；返回 false 表示该边不参与月球交接。
     *
     * [lockIndex]/[homeIndex] 为壁纸侧当前落地点，由壁纸服务发布、hook 读取。
     */
    fun sample(
        edge: TransitionEdge,
        t: Float,
        lockIndex: Int,
        homeIndex: Int,
        aodLight: FloatArray,
        out: Sample,
    ): Boolean {
        val fromState: SceneState
        val toState: SceneState
        when (edge) {
            TransitionEdge.AOD_TO_LOCK -> { fromState = SceneState.AOD; toState = SceneState.LOCK }
            TransitionEdge.LOCK_TO_AOD -> { fromState = SceneState.LOCK; toState = SceneState.AOD }
            TransitionEdge.AOD_TO_HOME -> { fromState = SceneState.AOD; toState = SceneState.HOME }
            TransitionEdge.HOME_TO_AOD -> { fromState = SceneState.HOME; toState = SceneState.AOD }
            else -> return false
        }
        MoonSceneLanding.target(fromState, indexOf(fromState, lockIndex, homeIndex), aodLight, out.from)
        MoonSceneLanding.target(toState, indexOf(toState, lockIndex, homeIndex), aodLight, out.to)
        val elapsed = t.coerceIn(0f, 1f) * SystemSceneMotion.durationOf(edge).toFloat()
        val f = MoonSceneLanding.springFraction(elapsed / MoonSceneLanding.LAND_MS)
        MoonSceneLanding.lerpPose(out.from, out.to, f, out.pose)
        val fromValue = MoonSceneCamera.stateValueOf(fromState)
        val toValue = MoonSceneCamera.stateValueOf(toState)
        out.fovDeg = MoonSceneCamera.fovAt(fromValue + (toValue - fromValue) * f)
        return true
    }

    private fun indexOf(state: SceneState, lockIndex: Int, homeIndex: Int): Int = when (state) {
        SceneState.AOD -> -1
        SceneState.LOCK -> lockIndex.coerceIn(0, MoonSceneCamera.LOCK_PHRASES.size - 1)
        SceneState.HOME -> homeIndex.coerceIn(0, MoonSceneCamera.HOME_PHRASES.size - 1)
    }
}
