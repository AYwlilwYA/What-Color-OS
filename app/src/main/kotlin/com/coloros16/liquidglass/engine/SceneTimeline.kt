package com.coloros16.liquidglass.engine

/** 三态在场景时间轴上的位置：息屏 0 / 锁屏 0.5 / 桌面 1。 */
object SceneTimeline {

    const val AOD = 0f
    const val LOCK = 0.5f
    const val HOME = 1f

    /** 整轨取样：越过 0.5 即切到下一段，拖动可一路从息屏擦到桌面。 */
    fun edgeAt(p: Float): TransitionEdge =
        if (p.coerceIn(0f, 1f) < LOCK) TransitionEdge.AOD_TO_LOCK else TransitionEdge.LOCK_TO_HOME

    /** 整轨进度 → 段内进度；与 [edgeAt] 同界，0.5 处落在第二段起点。 */
    fun localT(p: Float): Float {
        val q = p.coerceIn(0f, 1f)
        return if (q < LOCK) q / LOCK else (q - LOCK) / (1f - LOCK)
    }

    /**
     * 拖动取样：按手指移动方向选有向边。
     *
     * 位置落在息屏..锁屏段时，朝息屏方向取锁屏→息屏，朝锁屏方向取息屏→锁屏；
     * 锁屏..桌面段同理。方向未知时按向右推进处理。
     */
    fun scrubEdgeAt(p: Float, towardAod: Boolean): TransitionEdge {
        val q = p.coerceIn(0f, 1f)
        return when {
            towardAod && q <= LOCK -> TransitionEdge.LOCK_TO_AOD
            towardAod -> TransitionEdge.HOME_TO_LOCK
            q < LOCK -> TransitionEdge.AOD_TO_LOCK
            else -> TransitionEdge.LOCK_TO_HOME
        }
    }

    /** 拖动取样 → 段内进度；与 [scrubEdgeAt] 配套，反向拖动时取补进度。 */
    fun scrubLocalT(p: Float, towardAod: Boolean): Float {
        val q = p.coerceIn(0f, 1f)
        return when {
            towardAod && q <= LOCK -> 1f - q / LOCK
            towardAod -> 1f - (q - LOCK) / (1f - LOCK)
            q < LOCK -> q / LOCK
            else -> (q - LOCK) / (1f - LOCK)
        }
    }

    fun anchor(state: SceneState): Float = when (state) {
        SceneState.AOD -> AOD
        SceneState.LOCK -> LOCK
        SceneState.HOME -> HOME
    }

    /** 边 + 进度 → 场景时间；静态态直接取锚点。 */
    fun uOf(
        edge: TransitionEdge?,
        t: Float,
        state: SceneState,
        easing: Easing = Easing.STANDARD,
    ): Float {
        if (edge == null) return anchor(state)
        val e = easing.map(t.coerceIn(0f, 1f))
        return when (edge) {
            TransitionEdge.AOD_TO_LOCK -> 0.5f * e
            TransitionEdge.LOCK_TO_HOME -> 0.5f + 0.5f * e
            TransitionEdge.AOD_TO_HOME -> e
            TransitionEdge.LOCK_TO_AOD -> 0.5f * (1f - e)
            TransitionEdge.HOME_TO_LOCK -> 0.5f + 0.5f * (1f - e)
            TransitionEdge.HOME_TO_AOD -> 1f - e
        }
    }
}
