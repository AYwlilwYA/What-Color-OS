package com.coloros16.liquidglass.engine

/**
 * 全景息屏转场：两层整屏透明度按各边真值时长与曲线求值。
 *
 * 息屏态两层都为 1；离开息屏朝 0，回到息屏朝 1。锁屏↔桌面不属于息屏转场，无轨道。
 */
object FullAodMotion {

    const val AOD_TO_LOCK_MS = 250L

    /** 朝桌面的整组时长：透明度轨道 250ms、场景混合 350ms，取最长。 */
    const val AOD_TO_HOME_MS = 350L

    /** 朝桌面时整屏透明度的轨道本身只有 250ms，前段退完、余下保持全透明。 */
    private const val AOD_TO_HOME_TRACK_MS = 250L

    const val LOCK_TO_AOD_MS = 1300L
    const val HOME_TO_AOD_MS = 800L

    private val LEAVING_FIRST = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
    private val LEAVING_SECOND = CubicBezierEasing(0.78f, 0.01f, 0.89f, 0.57f)

    /** 回到息屏：整屏交叉淡的对称缓入缓出，中段仍在中间值。 */
    private val ENTERING = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

    /** 该边整组时长；锁屏↔桌面没有息屏层轨道，交回系统时长。 */
    fun durationMs(edge: TransitionEdge): Long = when (edge) {
        TransitionEdge.AOD_TO_LOCK -> AOD_TO_LOCK_MS
        TransitionEdge.AOD_TO_HOME -> AOD_TO_HOME_MS
        TransitionEdge.LOCK_TO_AOD -> LOCK_TO_AOD_MS
        TransitionEdge.HOME_TO_AOD -> HOME_TO_AOD_MS
        TransitionEdge.LOCK_TO_HOME, TransitionEdge.HOME_TO_LOCK -> SystemSceneMotion.durationOf(edge)
    }

    /**
     * 两层透明度；out[0] 为首层、out[1] 为次层，原始值不做上下限钳制。
     *
     * 回到息屏为平滑淡入：全程单调、末帧精确到 1，不会前段冲到顶后空等。
     * `direct` 给拖动取样用：按位置线性交接，不套播放曲线。
     */
    fun sample(edge: TransitionEdge, t: Float, out: FloatArray, direct: Boolean = false) {
        val p = t.coerceIn(0f, 1f)
        if (direct) {
            sampleDirect(edge, p, out)
            return
        }
        when (edge) {
            TransitionEdge.AOD_TO_LOCK -> leaving(p, out)

            TransitionEdge.AOD_TO_HOME ->
                leaving(p * AOD_TO_HOME_MS.toFloat() / AOD_TO_HOME_TRACK_MS, out)

            TransitionEdge.LOCK_TO_AOD -> {
                out[0] = ENTERING.map(p)
                out[1] = ENTERING.map(p)
            }

            TransitionEdge.HOME_TO_AOD -> {
                out[0] = ENTERING.map(p)
                out[1] = ENTERING.map(p)
            }

            TransitionEdge.LOCK_TO_HOME, TransitionEdge.HOME_TO_LOCK -> {
                out[0] = 0f
                out[1] = 0f
            }
        }
    }

    /** 离开息屏：两层按各自曲线从 1 退到 0，超出轨道的后段保持 0。 */
    private fun leaving(p: Float, out: FloatArray) {
        val q = p.coerceIn(0f, 1f)
        out[0] = 1f - LEAVING_FIRST.map(q)
        out[1] = 1f - LEAVING_SECOND.map(q)
    }

    /** 拖动取样：透明度跟手指位置线性走，两层同值。 */
    private fun sampleDirect(edge: TransitionEdge, p: Float, out: FloatArray) {
        val v = when (edge) {
            TransitionEdge.AOD_TO_LOCK -> 1f - p
            TransitionEdge.AOD_TO_HOME ->
                (1f - p * AOD_TO_HOME_MS.toFloat() / AOD_TO_HOME_TRACK_MS).coerceIn(0f, 1f)
            TransitionEdge.LOCK_TO_AOD, TransitionEdge.HOME_TO_AOD -> p
            TransitionEdge.LOCK_TO_HOME, TransitionEdge.HOME_TO_LOCK -> 0f
        }
        out[0] = v
        out[1] = v
    }
}
