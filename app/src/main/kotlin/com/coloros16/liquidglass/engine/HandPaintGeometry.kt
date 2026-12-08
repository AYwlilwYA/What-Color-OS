package com.coloros16.liquidglass.engine

import kotlin.math.sqrt

/**
 * 手绘笔画的画布坐标换算与累积推进：纯 JVM，预览与 hook 共用。
 *
 * 厂商数据是固定见方的画布坐标（中心点 = 边长一半），
 * 本件负责换算到目标矩形、按有效点数推进、以及对称副本的角度与镜像。
 */
object HandPaintGeometry {

    /** 厂商画布基准边长（中心点 510 ⇒ 1020；款 6 中心 680 ⇒ 1360）。 */
    const val BASE_CENTER_RATIO = 0.5f

    /** 一条丝线在全局时间轴上的帧窗口：起帧与帧数。 */
    data class SilkWindow(val startFrame: Int, val frames: Int)

    /**
     * 多丝线的播放窗口：厂商 `TotalFrameCount` = 各丝线 `TotalFrames` 之和，
     * 即几条丝线按顺序接力揭示，不是同时开画。
     *
     * 帧数缺失（老数据）时按点数比例分配，保证窗口首尾相接不漏点。
     */
    fun silkWindows(silks: List<HandPaintSilk>): List<SilkWindow> {
        if (silks.isEmpty()) return emptyList()
        val useFrames = silks.all { it.totalFrames > 0 }
        val weights = silks.map { if (useFrames) it.totalFrames else it.points.size }
        val total = weights.sum()
        // 权重不可用（全空）时按等分兜底，保证时间轴仍能推进
        val shares = if (total >= silks.size && total > 0) {
            weights
        } else {
            List(silks.size) { 1 }
        }
        val sum = shares.sum()
        var start = 0
        val out = ArrayList<SilkWindow>(silks.size)
        for (i in shares.indices) {
            val frames = if (i == shares.lastIndex) (sum - start).coerceAtLeast(1) else shares[i]
            out.add(SilkWindow(start, frames))
            start += frames
        }
        return out
    }

    /**
     * 全局进度 → 某条丝线的局部进度：窗口外恒 0/1，窗口内线性。
     */
    fun silkProgress(globalProgress: Float, window: SilkWindow, totalFrames: Int): Float {
        if (window.frames <= 0 || totalFrames <= 0) return 1f
        val frame = globalProgress.coerceIn(0f, 1f) * totalFrames
        val local = (frame - window.startFrame) / window.frames
        return local.coerceIn(0f, 1f)
    }

    /** 多条丝线的总帧数（缺失时用点数近似）。 */
    fun totalFrames(silks: List<HandPaintSilk>): Int {
        val sum = silks.sumOf { if (it.totalFrames > 0) it.totalFrames else 0 }
        if (sum > 0 && silks.all { it.totalFrames > 0 }) return sum
        return silks.sumOf { it.points.size }
    }

    /**
     * 每千点耗时（毫秒）：完整重放时长的唯一系数。
     *
     * 厂商按 60fps 播完整个动画帧序列，轨迹点就在这些帧里逐段揭示 ⇒
     * 全量揭示时长 = 总帧数 / 60；九款实测 127~157ms/千点，取 142 使单系数偏差最小。
     * 停笔点已在解析期折叠，故本系数只含画的时间、不含停笔时间。
     */
    const val REPLAY_MS_PER_KILO_POINT = 142L

    /**
     * 重放时长上下限（毫秒）：点数极少时给下限避免一闪而过。
     *
     * 下限低于九款最小实测（1022ms），不改变任何预设的厂商揭示时长。
     */
    const val REPLAY_MIN_MS = 800L
    const val REPLAY_MAX_MS = 20000L

    /** 厂商揭示帧率：息屏实际播放按 60fps 走完全部帧（真机 171 帧 ≈ 2.85s 实测）。 */
    const val REPLAY_FPS = 60

    /** 由中心点推画布边长（厂商中心恒为边长一半）。 */
    fun canvasSide(centerX: Float, centerY: Float): Float =
        maxOf(centerX, centerY) / BASE_CENTER_RATIO

    /**
     * 画布坐标 → 目标矩形内的像素坐标（等比 contain，居中）。
     *
     * 返回 `[scale, offsetX, offsetY]`；画布边长非正时退化为 1 倍无偏移。
     */
    fun fit(canvasSide: Float, targetW: Float, targetH: Float): FloatArray {
        if (canvasSide <= 0f || targetW <= 0f || targetH <= 0f) {
            return floatArrayOf(1f, 0f, 0f)
        }
        val scale = minOf(targetW, targetH) / canvasSide
        return floatArrayOf(
            scale,
            (targetW - canvasSide * scale) * 0.5f,
            (targetH - canvasSide * scale) * 0.5f,
        )
    }

    /**
     * 贴图矩形：按官方 dp 边长折算的见方小图，水平居中、中心落在指定屏高比例处。
     *
     * 返回 `[left, top, side]`；边长不超过目标短边（小图不铺满整屏）。
     */
    fun presentRect(
        canvasPx: Float,
        centerYFraction: Float,
        targetW: Float,
        targetH: Float,
        centerXFraction: Float = 0.5f,
    ): FloatArray {
        if (targetW <= 0f || targetH <= 0f) return floatArrayOf(0f, 0f, 0f)
        val side = canvasPx.coerceIn(0f, minOf(targetW, targetH))
        val left = targetW * centerXFraction - side * 0.5f
        val top = targetH * centerYFraction - side * 0.5f
        return floatArrayOf(left, top, side)
    }

    /** 单点换算：画布坐标 → 像素。 */
    fun mapX(x: Float, fit: FloatArray): Float = x * fit[0] + fit[1]

    fun mapY(y: Float, fit: FloatArray): Float = y * fit[0] + fit[2]

    /**
     * 完整重放时长：按有效点数线性折算，钳到上下限。
     *
     * 停笔已在解析期折叠，故点数即有效笔画量，时长不含停顿。
     */
    fun replayDurationMs(effectivePoints: Int): Long = replayDurationMs(effectivePoints, 0)

    /**
     * 完整重放时长（按帧优先）：有厂商总帧数就按 60fps 折算，与厂商揭示同速。
     *
     * 帧数缺失的老数据退回点数折算；两端同样钳到上下限。
     */
    fun replayDurationMs(effectivePoints: Int, totalFrames: Int): Long {
        if (totalFrames > 0) {
            return (totalFrames.toLong() * 1000L / REPLAY_FPS).coerceIn(REPLAY_MIN_MS, REPLAY_MAX_MS)
        }
        if (effectivePoints <= 0) return REPLAY_MIN_MS
        val ms = effectivePoints.toLong() * REPLAY_MS_PER_KILO_POINT / 1000L
        return ms.coerceIn(REPLAY_MIN_MS, REPLAY_MAX_MS)
    }

    /**
     * 镜像副本的变换：绕画布中心水平翻转。
     *
     * 返回 `[scaleX, pivotX]`；不镜像时 scaleX=1。
     */
    fun mirrorOf(mirror: Boolean, centerPx: Float): FloatArray =
        if (mirror) floatArrayOf(-1f, centerPx) else floatArrayOf(1f, centerPx)

    /**
     * 螺旋层的半径缩放：第 i 层（0 基）= `1 - sqrt(i / spirals)`。
     *
     * 取自厂商 `Pattern::setSpiralCopies`：逐层把 `i/n` 开方后从 1 里减掉，
     * 第 0 层恒为 1（原始轨迹），其后各层向中心收拢；层与层之间没有角偏移。
     */
    fun spiralScale(spiralIndex: Int, spirals: Int): Float {
        val n = if (spirals > 0) spirals else 1
        if (spiralIndex <= 0) return 1f
        if (spiralIndex >= n) return 1f - sqrt(1f)
        return 1f - sqrt(spiralIndex.toFloat() / n)
    }

    /** 低透明度笔触的 alpha 字节：厂商 A ∈ [0, 0.0993]，多次叠加成色。 */
    fun strokeAlphaByte(a: Float): Int = (a.coerceIn(0f, 1f) * 255f).toInt()

    /**
     * 累积绘制增量：本帧要补画的点区间 `[from, to)`。
     *
     * [drawnBefore] 为已画到的点数，[progress] 为当前完整重放进度。
     * 进度回退（反向转场）时返回空区间，由调用方决定是否重画整幅。
     */
    fun incrementRange(drawnBefore: Int, progress: Float, total: Int): IntArray {
        val target = HandPaintMotion.drawnCount(progress, total)
        if (target <= drawnBefore) return intArrayOf(drawnBefore, drawnBefore)
        return intArrayOf(drawnBefore, target)
    }

    /** 该进度是否需要清空重画（反向播放或换样式）。 */
    fun needsReset(drawnBefore: Int, progress: Float, total: Int): Boolean =
        HandPaintMotion.drawnCount(progress, total) < drawnBefore

    /**
     * 单帧最多描多少点：按对称副本折算，使每帧实际描的线段数不超过预算。
     *
     * 一幅上万点的轨迹一次补完会把绘制线程占住数百毫秒（解锁转场整帧卡死），
     * 折算后每帧只描一段，剩下的由续帧接着补。
     */
    fun pointsPerFrame(
        spirals: Int,
        rotates: Int,
        mirror: Boolean,
        segmentsPerFrame: Int = SEGMENTS_PER_FRAME,
    ): Int {
        val copies = (if (spirals > 0) spirals else 1) *
            (if (rotates > 0) rotates else 1) * (if (mirror) 2 else 1)
        return (segmentsPerFrame / copies).coerceAtLeast(1)
    }

    /** 单帧描线段预算：按实测每段耗时定的上限，约十来毫秒。 */
    const val SEGMENTS_PER_FRAME = 3000
}