package com.coloros16.liquidglass.engine

/**
 * 息屏时钟进场的独立时长：ROM 里它与蒙版动画各自计时，且比灭屏边更长。
 *
 * 边结束不代表时钟走完；本件把「边进度」换算成「时钟自己的进度」，
 * 并给出边结束后还需补多少毫秒。纯 JVM，预览与 hook 共用。
 */
object AodClockEntry {

    // 两端字体不同时在转场中段交叉淡化。
    fun faceBlend(edge: TransitionEdge?, t: Float): Float {
        if (edge == null || edge.from == SceneState.HOME || edge.to == SceneState.HOME || !t.isFinite()) return 0f
        val p = ((t - .3f) / .4f).coerceIn(0f, 1f)
        val weight = p * p * (3f - 2f * p)
        return minOf(weight, 1f - weight)
    }

    /** 该边是否有时钟进场（终点为息屏的两条边）。 */
    fun entering(edge: TransitionEdge): Boolean = edge.to == SceneState.AOD

    /**
     * 时钟自己的进度：边长不足时钟时长时按比例放慢，边更长时随时钟先走完。
     *
     * [edgeT] 为边进度 0..1，[edgeMs] 为该边总时长。
     */
    fun progress(edgeT: Float, edgeMs: Long): Float {
        if (edgeMs <= 0L) return 1f
        val span = SystemSceneMotion.AOD_CLOCK_IN_MS / edgeMs.toFloat()
        return (edgeT.coerceIn(0f, 1f) / span).coerceIn(0f, 1f)
    }

    /**
     * 时钟进度按墙钟走过的毫秒算：系统泵的边长随 ROM / 样式变，标称时长不可靠。
     *
     * ROM 里时钟进场动画独立计时（`AodClockLayout` 固定 1000ms），与蒙版/转场各走各的；
     * 只要拿到边起点，就能不受整条边快慢影响地走完这 1000ms。
     */
    fun progressOfElapsed(elapsedMs: Long): Float =
        (elapsedMs.coerceAtLeast(0L).toFloat() / SystemSceneMotion.AOD_CLOCK_IN_MS).coerceIn(0f, 1f)

    /** 缩放：起始值到 1，按 [SystemSceneMotion.AOD_CLOCK] 曲线。 */
    fun scaleAt(progress: Float): Float {
        val e = SystemSceneMotion.AOD_CLOCK.map(progress.coerceIn(0f, 1f)).coerceIn(0f, 1f)
        return SystemSceneMotion.AOD_CLOCK_IN_SCALE +
            (1f - SystemSceneMotion.AOD_CLOCK_IN_SCALE) * e
    }

    /**
     * 边结束后时钟还差多少毫秒；边更长或已走完时为 0。
     *
     * [elapsedAtEdgeMs] 是边结束时时钟已走的毫秒（自播按样式时长，系统泵按实测墙钟），
     * 不是标称边长 —— 系统泵实测比标称长或短时，只有实测值能让时钟总时长仍为 1000ms。
     */
    fun tailMs(elapsedAtEdgeMs: Long): Long {
        val need = SystemSceneMotion.AOD_CLOCK_IN_MS.toLong() - elapsedAtEdgeMs
        return if (need > 0L) need else 0L
    }

    /**
     * 补尾期的时钟进度：[elapsedMs] 为边结束后经过的毫秒。
     *
     * 起点接边末进度，保证不跳变。
     */
    fun tailProgress(elapsedMs: Long, elapsedAtEdgeMs: Long): Float {
        val tail = tailMs(elapsedAtEdgeMs)
        if (tail <= 0L) return 1f
        val atEdgeEnd = progress(1f, elapsedAtEdgeMs)
        val span = SystemSceneMotion.AOD_CLOCK_IN_MS
        val extra = elapsedMs.coerceAtLeast(0L).toFloat() / span
        return (atEdgeEnd + extra).coerceIn(0f, 1f)
    }

    /** 补尾是否已结束。 */
    fun tailDone(elapsedMs: Long, elapsedAtEdgeMs: Long): Boolean =
        elapsedMs >= tailMs(elapsedAtEdgeMs)

    /**
     * 进场系数按息屏权重混合：起点端仍是锁屏/桌面时钟，不该被息屏入场缩小。
     *
     * [aodWeight] 为当前姿态里息屏端的占比（0=纯锁屏/桌面，1=纯息屏）。
     * 权重走 [SystemSceneMotion.AOD_CLOCK] 同一条曲线，与入场系数同相，
     * 避免起步段线性权重压过缓入的姿态曲线导致字号先回缩。
     */
    fun blend(entryScale: Float, aodWeight: Float): Float {
        val w = SystemSceneMotion.AOD_CLOCK.map(aodWeight.coerceIn(0f, 1f)).coerceIn(0f, 1f)
        return 1f + (entryScale - 1f) * w
    }

    /** 姿态里息屏端的占比：两端是否息屏决定端值，按边进度线性插值。 */
    fun weightOf(edge: TransitionEdge?, t: Float, staticState: SceneState): Float {
        if (edge == null) return if (staticState == SceneState.AOD) 1f else 0f
        val from = if (edge.from == SceneState.AOD) 1f else 0f
        val to = if (edge.to == SceneState.AOD) 1f else 0f
        return from + (to - from) * t.coerceIn(0f, 1f)
    }

    /**
     * 进场系数的施加规则：只有承载息屏时钟的那一面乘，别的面恒原样。
     *
     * 预览全场景只画一颗钟，故按息屏权重连续混合；
     * 真机息屏与锁屏是两棵子树各一颗钟，锁屏那颗没有息屏进场动画，乘上去会凭空缩小。
     */
    fun entryFor(hostIsAod: Boolean, entryScale: Float, aodWeight: Float): Float =
        if (hostIsAod) blend(entryScale, aodWeight) else 1f
}