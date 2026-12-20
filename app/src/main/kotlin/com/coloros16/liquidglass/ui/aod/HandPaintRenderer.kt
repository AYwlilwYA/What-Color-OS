package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.coloros16.liquidglass.engine.HandPaintGeometry
import com.coloros16.liquidglass.engine.HandPaintMotion
import com.coloros16.liquidglass.engine.HandPaintPoint
import com.coloros16.liquidglass.engine.HandPaintSilk

/**
 * 手绘累积渲染：把完整轨迹按进度补画到离屏画布，画过的保留。
 *
 * 厂商原件只播固定容量的点窗口、播完贴完成图；本件按有效点全量累积，
 * 停笔已在解析期折叠故进度不含停顿。对称副本用画布变换复制，不重复存点。
 * 预览与 hook 各持一个实例，共用同一份求值与换算。
 */
class HandPaintRenderer(private val side: Int) : AutoCloseable {

    private val buffer: Bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    private val bufferCanvas = Canvas(buffer)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val blit = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val dst = RectF()

    private var drawnStyle = -1
    private var drawnCount = 0
    private var active: HandPaintSilk? = null

    /** 多丝线各自的已画点数；单丝线时只用第 0 项。 */
    private var drawnCounts: IntArray = IntArray(0)

    private var totalPoints = 0

    private var pending = 0

    /** 已画到的有效点数（多丝线为合计）。 */
    fun drawn(): Int = drawnCount

    /** 本次推进后还差多少点才到目标进度（被单帧预算截断时 > 0）。 */
    fun pending(): Int = pending

    /** 累积画布本体。 */
    fun buffer(): Bitmap = buffer

    /**
     * 推进到给定进度：只补画新增点，进度回退或换款则清空重画。
     *
     * 单帧描的线段按 [HandPaintGeometry.pointsPerFrame] 折算上限，一次大步前进会分多帧补完；
     * 返回本次补画的点数，无新增返回 0，上层据此跳过重绘。
     */
    fun advance(style: Int, silk: HandPaintSilk, progress: Float): Int =
        advance(style, listOf(silk), progress)

    /**
     * 推进到给定进度（多条丝线）：厂商把各丝线按 `TotalFrames` 顺序接力揭示，
     * 每条只在自己的帧窗口内推进，画过的全部保留在累积画布上。
     *
     * 换款或任一条进度回退则整幅清空重画；返回本帧补画的总点数。
     */
    fun advance(style: Int, silks: List<HandPaintSilk>, progress: Float): Int {
        val usable = silks.filter { it.points.isNotEmpty() }
        if (usable.isEmpty()) {
            pending = 0
            return 0
        }
        val windows = HandPaintGeometry.silkWindows(usable)
        val frames = HandPaintGeometry.totalFrames(usable)
        val targets = IntArray(usable.size) { i ->
            val local = HandPaintGeometry.silkProgress(progress, windows[i], frames)
            HandPaintMotion.drawnCount(local, usable[i].points.size)
        }
        val regressed = usable.indices.any { targets[it] < drawnCountAt(it) }
        if (drawnStyle != style || drawnCounts.size != usable.size || active !== usable.first() || regressed) {
            buffer.eraseColor(Color.TRANSPARENT)
            drawnCounts = IntArray(usable.size)
            drawnCount = 0
            totalPoints = usable.sumOf { it.points.size }
            drawnStyle = style
            active = usable.firstOrNull()
        }
        var added = 0
        var rest = 0
        var remaining = HandPaintGeometry.SEGMENTS_PER_FRAME
        for (i in usable.indices) {
            val silk = usable[i]
            val from = drawnCounts[i]
            val to = targets[i]
            if (to <= from) continue
            if (rest > 0) {
                rest += to - from
                continue
            }
            val budget = HandPaintGeometry.pointsPerFrame(silk.spirals, silk.rotates, silk.mirror)
            val work = (HandPaintMotion.copiesOf(silk) * (1 + silk.trails.size))
                .coerceIn(1, HandPaintGeometry.SEGMENTS_PER_FRAME)
            val end = minOf(to, from + budget).coerceAtMost(from + remaining / work)
            rest += to - end
            if (end == from) continue
            remaining -= (end - from) * work
            drawRange(silk, from, end)
            drawnCounts[i] = end
            added += end - from
        }
        drawnCount = drawnCounts.sum()
        pending = rest
        return added
    }

    /** 第 i 条丝线已画到的点数（越界返回 0）。 */
    private fun drawnCountAt(index: Int): Int =
        if (index in drawnCounts.indices) drawnCounts[index] else 0

    /** 多条丝线的总点数（多丝线收集完成后即可知）。 */
    fun totalPoints(): Int = totalPoints

    // 编辑画板只追加当前笔的新采样，避免重新描整幅图。
    internal fun appendStroke(silk: HandPaintSilk, from: Int): Int {
        if (from < silk.points.size) drawRange(silk, from, silk.points.size)
        return silk.points.size
    }

    internal fun clearEditor() {
        buffer.eraseColor(Color.TRANSPARENT)
        active = null
        pending = 0
    }

    /** 把累积画布贴到给定矩形（两侧共用 `HandPaintGeometry.presentRect` 定矩形）。 */
    fun present(canvas: Canvas, left: Float, top: Float, drawSide: Float, alpha: Float) {
        if (drawSide <= 0f) return
        dst.set(left, top, left + drawSide, top + drawSide)
        blit.shader = null
        blit.alpha = HandPaintGeometry.strokeAlphaByte(alpha)
        canvas.drawBitmap(buffer, null, dst, blit)
        blit.alpha = 255
    }

    /**
     * 补画一段：起点取前一点保证线段连续，逐份对称复制。
     *
     * 螺旋层按 `1 - sqrt(i/n)` 缩半径，层间不转角；镜像层绕中心水平翻转。
     */
    private fun drawRange(silk: HandPaintSilk, from: Int, to: Int) {
        val canvasSide = HandPaintGeometry.canvasSide(silk.centerX, silk.centerY)
        val fit = HandPaintGeometry.fit(canvasSide, side.toFloat(), side.toFloat())
        // 笔宽按画布单位等比缩到目标边长：官方 BrushLineWidth=1 在 1008 画布上，
        // 画到 540 边长只剩 0.54px，靠抗锯齿出细线；下限取 1px 会把笔画画粗近一倍。
        stroke.strokeWidth = (silk.brushLineWidth * fit[0]).coerceAtLeast(MIN_STROKE_PX)
        val cx = HandPaintGeometry.mapX(silk.centerX, fit)
        val cy = HandPaintGeometry.mapY(silk.centerY, fit)
        val rotates = if (silk.rotates > 0) silk.rotates else 1
        val spirals = if (silk.spirals > 0) silk.spirals else 1
        val mirrors = if (silk.mirror) 2 else 1
        val start = if (from > 0) from - 1 else from

        for (s in 0 until spirals) {
            val scale = HandPaintGeometry.spiralScale(s, spirals)
            for (r in 0 until rotates) {
                val angle = HandPaintMotion.copyAngleDeg(silk, r)
                for (m in 0 until mirrors) {
                    val save = bufferCanvas.save()
                    bufferCanvas.translate(cx, cy)
                    bufferCanvas.rotate(angle)
                    bufferCanvas.scale(scale, scale)
                    if (m == 1) bufferCanvas.scale(-1f, 1f)
                    bufferCanvas.translate(-cx, -cy)
                    for (k in silk.trails.lastIndex downTo 0) strokeSegment(silk.trails[k], fit, start, to)
                    strokeSegment(silk.points, fit, start, to)
                    bufferCanvas.restoreToCount(save)
                }
            }
        }
    }

    /** 同色相邻点合成一条路径一次描边，换色即提交。 */
    private fun strokeSegment(points: List<HandPaintPoint>, fit: FloatArray, from: Int, to: Int) {
        var open = false
        var lastColor = 0
        for (i in from until to) {
            val p = points[i]
            val color = Color.argb(
                HandPaintGeometry.strokeAlphaByte(p.a),
                (p.r.coerceIn(0f, 1f) * 255f).toInt(),
                (p.g.coerceIn(0f, 1f) * 255f).toInt(),
                (p.b.coerceIn(0f, 1f) * 255f).toInt(),
            )
            val x = HandPaintGeometry.mapX(p.x, fit)
            val y = HandPaintGeometry.mapY(p.y, fit)
            if (!open) {
                path.reset()
                path.moveTo(x, y)
                lastColor = color
                open = true
            } else if (color != lastColor) {
                path.lineTo(x, y)
                stroke.color = lastColor
                bufferCanvas.drawPath(path, stroke)
                path.reset()
                path.moveTo(x, y)
                lastColor = color
            } else {
                path.lineTo(x, y)
            }
        }
        if (open) {
            stroke.color = lastColor
            bufferCanvas.drawPath(path, stroke)
            path.reset()
        }
    }

    override fun close() {
        runCatching { buffer.recycle() }
        drawnStyle = -1
        drawnCount = 0
        drawnCounts = IntArray(0)
        totalPoints = 0
        active = null
    }

    companion object {
        /** 离屏画布边长上限：过大在系统进程里吃内存，与照片类同量级。 */
        const val MAX_SIDE = 720

        /** 笔画宽度下限（px）：只防 0 宽不描边，允许亚像素细线走抗锯齿。 */
        const val MIN_STROKE_PX = 0.1f

        /** 按目标短边定画布边长，钳到上限。 */
        fun sideFor(targetW: Int, targetH: Int): Int =
            minOf(targetW, targetH).coerceIn(1, MAX_SIDE)
    }
}
