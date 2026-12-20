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
        val f = fraction(toState, elapsed)
        MoonSceneLanding.lerpPose(out.from, out.to, f, out.pose)
        val fromValue = MoonSceneCamera.stateValueOf(fromState)
        val toValue = MoonSceneCamera.stateValueOf(toState)
        out.fovDeg = MoonSceneCamera.fovAt(fromValue + (toValue - fromValue) * f)
        return true
    }

    // 预览六条边，补齐收尾帧并将相机纵向位移折算到固定机位下的球心。
    fun preview(
        state: SceneState, edge: TransitionEdge?, t: Float, lock: Int, home: Int, light: FloatArray, out: Sample,
    ) {
        val p = if (t.isFinite()) t.coerceIn(0f, 1f) else 0f
        if (edge == null || p == 0f || p == 1f) {
            val at = if (edge == null) state else if (p == 0f) edge.from else edge.to
            MoonSceneLanding.target(at, indexOf(at, lock, home), light, out.pose)
            out.fovDeg = MoonSceneCamera.fovOf(at)
            return
        }
        MoonSceneLanding.target(edge.from, indexOf(edge.from, lock, home), light, out.from)
        MoonSceneLanding.target(edge.to, indexOf(edge.to, lock, home), light, out.to)
        val elapsed = p * if (edge.from == SceneState.AOD || edge.to == SceneState.AOD) {
            SystemSceneMotion.durationOf(edge)
        } else MoonSceneLanding.LAND_MS
        val spring = fraction(edge.to, elapsed)
        val u = (2f * p - 1f).coerceIn(0f, 1f)
        val f = if (edge.to == SceneState.AOD) spring else spring + (1f - spring) * u * u * (3f - 2f * u)
        MoonSceneLanding.lerpPose(out.from, out.to, f, out.pose)
        if (edge == TransitionEdge.LOCK_TO_HOME) {
            val z = fly(elapsed, MoonSceneCamera.CAMERA_Z, MoonSceneCamera.CAMERA_Z_FLY, MoonSceneCamera.CAMERA_Z)
            out.pose.pos[2] += MoonSceneCamera.CAMERA_Z - z
            out.fovDeg = fly(elapsed, MoonSceneCamera.FOV_LOCK, MoonSceneCamera.FOV_FLY_AWAY, MoonSceneCamera.FOV_HOME)
        } else {
            val start = MoonSceneCamera.stateValueOf(edge.from)
            out.fovDeg = MoonSceneCamera.fovAt(start + (MoonSceneCamera.stateValueOf(edge.to) - start) * f)
        }
    }

    internal fun fly(elapsed: Float, start: Float, peak: Float, end: Float): Float {
        val away = elapsed <= MoonSceneCamera.FLY_AWAY_MS
        val p = if (away) elapsed / MoonSceneCamera.FLY_AWAY_MS
            else (elapsed - MoonSceneCamera.FLY_AWAY_MS) / MoonSceneCamera.FLY_COME_MS
        val rest = 1f - p.coerceIn(0f, 1f)
        return if (away) peak + (start - peak) * rest * rest else end + (peak - end) * rest * rest
    }

    // 入息屏时让壁纸和蒙层在系统边末精确落到同一静止位姿。
    internal fun fraction(to: SceneState, elapsedMs: Float): Float {
        val spring = MoonSceneLanding.springFraction(elapsedMs / MoonSceneLanding.LAND_MS)
        if (to != SceneState.AOD) return spring
        val tail = (elapsedMs / SystemSceneMotion.LOCK_TO_AOD_MS * 2f - 1f).coerceIn(0f, 1f)
        return spring + (1f - spring) * tail * tail * (3f - 2f * tail)
    }

    // 每个绘制目标独立保留上一帧，在反转或接力的起点衔接相机和淡出量。
    class Track {
        val frame = Sample()
        private val prior = MoonSceneLanding.Pose()
        private var priorFov = 0f
        private var priorAlpha = 0f
        private var startT = 0f
        private var previous: TransitionEdge? = null
        private var lastT = 0f
        private var carrying = false
        var alpha = 0f
            private set

        fun reset() {
            previous = null
            carrying = false
            alpha = 0f
        }

        // 独立窗接力时只复制上一次实际绘制的结果。
        fun takeFrom(source: Track): Boolean {
            if (source === this || source.previous == null || source.lastT >= 1f || source.alpha <= 0.002f) return false
            previous = source.previous
            lastT = source.lastT
            frame.pose.copyFrom(source.frame.pose)
            frame.fovDeg = source.frame.fovDeg
            alpha = source.alpha
            carrying = false
            return true
        }

        fun update(
            edge: TransitionEdge, progress: Float, coverage: Float, lock: Int, home: Int, light: FloatArray,
        ): Boolean {
            val t = progress.coerceIn(0f, 1f)
            if (edge != previous) {
                carrying = previous != null && lastT < 1f && alpha > 0.002f && t < 1f
                if (carrying) {
                    prior.copyFrom(frame.pose)
                    priorFov = frame.fovDeg
                    priorAlpha = alpha
                    startT = t
                }
                previous = edge
            }
            lastT = t
            val sampled = sample(edge, t, lock, home, light, frame)
            alpha = if (sampled) coverage.coerceIn(0f, 1f) else 0f
            if (!carrying) return sampled
            val u = ((t - startT) / minOf(0.28f, 1f - startT)).coerceIn(0f, 1f)
            if (u <= 0f) {
                frame.pose.copyFrom(prior)
                frame.fovDeg = priorFov
                alpha = priorAlpha
                return true
            }
            if (u >= 1f) {
                carrying = false
                return sampled
            }
            val mix = u * u * (3f - 2f * u)
            if (sampled) {
                MoonSceneLanding.lerpPose(prior, frame.pose, mix, frame.pose)
                frame.fovDeg = priorFov + (frame.fovDeg - priorFov) * mix
            } else {
                // 解锁接力期间沿当前镜头向实际落点继续运动。
                MoonSceneLanding.target(edge.to, indexOf(edge.to, lock, home), light, frame.to)
                val elapsed = (t - startT).coerceAtLeast(0f) * SystemSceneMotion.durationOf(edge)
                val blend = fraction(edge.to, elapsed)
                MoonSceneLanding.lerpPose(prior, frame.to, blend, frame.pose)
                frame.fovDeg = priorFov + (MoonSceneCamera.fovOf(edge.to) - priorFov) * blend
            }
            alpha = priorAlpha + (alpha - priorAlpha) * mix
            return true
        }
    }

    private fun indexOf(state: SceneState, lockIndex: Int, homeIndex: Int): Int = when (state) {
        SceneState.AOD -> -1
        SceneState.LOCK -> lockIndex.coerceIn(0, MoonSceneCamera.LOCK_PHRASES.size - 1)
        SceneState.HOME -> homeIndex.coerceIn(0, MoonSceneCamera.HOME_PHRASES.size - 1)
    }
}
