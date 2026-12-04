package com.coloros16.liquidglass.engine.effect

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 液态效果的弹簧格子：触摸压下去会「Q弹」回弹，位移场供渲染做折射。
 *
 * 结构对应液态效果的格子物理：网格按屏幕长短边取 20 段，
 * 四边固定、节点受弹簧力 + 阻尼 + 触摸高斯冲量，固定 1/120 s 子步长。
 * 纯 JVM，不含 Android 依赖。
 */
class SpringLattice(width: Int, height: Int) : LiquidEffectMath.Field {

    val cols: Int
    val rows: Int
    val nodeCount: Int

    private val dispX: FloatArray
    private val dispY: FloatArray
    private val velX: FloatArray
    private val velY: FloatArray
    private val forceX: FloatArray
    private val forceY: FloatArray

    /** 频率 Hz。 */
    var frequencyHz = 3.9f
    /** 相邻节点弹簧刚度。 */
    var stiffness = 10.6f
    /** 阻尼。 */
    var damping = 2.1f
    /** 质量。 */
    var mass = 0.8f
    /** 单节点最大位移（归一化屏幕坐标）。 */
    var maxDisplacement = 0.075f
    /** 外力上限。 */
    var maxImpulse = 8.1f
    /** 速度衰减时间常数（秒）。 */
    var decaySeconds = 0.95f

    private var weights: FloatArray? = null
    private var accumulator = 0f

    init {
        if (width >= height) {
            rows = 20
            cols = (width * 20f / height).roundToInt().coerceAtLeast(1)
        } else {
            cols = 20
            rows = (height * 20f / width).roundToInt().coerceAtLeast(1)
        }
        nodeCount = (rows + 1) * (cols + 1)
        dispX = FloatArray(nodeCount)
        dispY = FloatArray(nodeCount)
        velX = FloatArray(nodeCount)
        velY = FloatArray(nodeCount)
        forceX = FloatArray(nodeCount)
        forceY = FloatArray(nodeCount)
    }

    fun reset() {
        dispX.fill(0f)
        dispY.fill(0f)
        velX.fill(0f)
        velY.fill(0f)
        forceX.fill(0f)
        forceY.fill(0f)
        accumulator = 0f
    }

    /** 蒙版权重：长度必须等于节点数，否则忽略。 */
    fun setWeights(values: FloatArray?) {
        if (values != null && values.size == nodeCount) weights = values
    }

    fun index(x: Int, y: Int): Int = (cols + 1) * y + x

    fun isBorder(x: Int, y: Int): Boolean = x == 0 || x == cols || y == 0 || y == rows

    /** 触摸冲量：以 (nx, ny) ∈ [-1,1] 为中心的高斯衰减，只压非边界节点。 */
    fun touch(nx: Float, ny: Float, impulseX: Float, impulseY: Float) {
        for (y in 0..rows) {
            val py = 1f - (y.toFloat() / rows) * 2f
            for (x in 0..cols) {
                if (isBorder(x, y)) continue
                val px = (x.toFloat() / cols) * 2f - 1f
                val dx = px - nx
                val dy = py - ny
                val scale = exp(-(dx * dx + dy * dy) * GAUSSIAN_K * 4f) * GAUSSIAN_GAIN
                val i = index(x, y)
                velX[i] += impulseX * scale
                velY[i] += impulseY * scale
            }
        }
    }

    /** 拖动：沿手指位移方向给局部速度，位移场跟手偏转。 */
    fun drag(nx: Float, ny: Float, dx: Float, dy: Float, gain: Float = 1f) {
        if (abs(dx) + abs(dy) <= 1e-5f) return
        for (y in 0..rows) {
            val py = 1f - (y.toFloat() / rows) * 2f
            for (x in 0..cols) {
                if (isBorder(x, y)) continue
                val px = (x.toFloat() / cols) * 2f - 1f
                val ddx = px - nx
                val ddy = py - ny
                val scale = exp(-(ddx * ddx + ddy * ddy) * GAUSSIAN_K * 4f) * GAUSSIAN_GAIN
                val i = index(x, y)
                velX[i] = (velX[i] + dx * scale * DRAG_GAIN * gain).coerceIn(-maxImpulse, maxImpulse)
                velY[i] = (velY[i] + dy * scale * DRAG_GAIN * gain).coerceIn(-maxImpulse, maxImpulse)
            }
        }
    }

    /** 双指捏合：amount > 0 向外推（放大），< 0 向内收，中心附近高斯衰减。 */
    fun pinch(nx: Float, ny: Float, amount: Float, gain: Float = 1f) {
        if (abs(amount) <= 1e-5f) return
        for (y in 0..rows) {
            val py = 1f - (y.toFloat() / rows) * 2f
            for (x in 0..cols) {
                if (isBorder(x, y)) continue
                val px = (x.toFloat() / cols) * 2f - 1f
                val ddx = px - nx
                val ddy = py - ny
                val len = sqrt(ddx * ddx + ddy * ddy) + 1e-4f
                val scale = exp(-(ddx * ddx + ddy * ddy) * GAUSSIAN_K * 4f) * GAUSSIAN_GAIN
                val i = index(x, y)
                velX[i] = (velX[i] + ddx / len * amount * scale * PINCH_GAIN * gain)
                    .coerceIn(-maxImpulse, maxImpulse)
                velY[i] = (velY[i] + ddy / len * amount * scale * PINCH_GAIN * gain)
                    .coerceIn(-maxImpulse, maxImpulse)
            }
        }
    }

    /** 整体加速度场：边缘权重平滑，用于入场/切态时的回弹。 */
    fun accelerate(vx: Float, vy: Float) {
        for (y in 0..rows) {
            for (x in 0..cols) {
                if (isBorder(x, y)) continue
                val i = index(x, y)
                val w = weights?.get(i) ?: edgeFalloff(x, y)
                if (abs(vx) > 1e-4f) velX[i] = (vx * w + velX[i]).coerceIn(-maxImpulse, maxImpulse)
                if (abs(vy) > 1e-4f) velY[i] = (vy * w + velY[i]).coerceIn(-maxImpulse, maxImpulse)
            }
        }
    }

    private fun edgeFalloff(x: Int, y: Int): Float {
        val fx = smoothstep((minOf(x, cols - x) / (cols / 2f)).coerceIn(0f, 1f))
        val fy = smoothstep((minOf(y, rows - y) / (rows / 2f)).coerceIn(0f, 1f))
        return fx * fy
    }

    private fun smoothstep(t: Float): Float = ((((6f * t) - 15f) * t) + 10f) * t * t * t

    /** 相邻节点弹簧力：位移差 × 刚度。 */
    private fun spring(from: Int, to: Int, alongX: Boolean): Float {
        val target = if (alongX) dispX[to] else dispY[to]
        val base = if (alongX) dispX[from] else dispY[from]
        return stiffness * (target - base)
    }

    /** 推进 dt 秒，内部按 1/120 s 固定子步。 */
    fun step(dt: Float) {
        if (dt <= 0f) return
        accumulator += dt
        var guard = 0
        while (accumulator >= SUB_STEP && guard < MAX_SUBSTEPS) {
            substep()
            accumulator -= SUB_STEP
            guard++
        }
        if (guard >= MAX_SUBSTEPS) accumulator = 0f
    }

    private fun substep() {
        val invMass = 1f / mass
        val omega = frequencyHz * 2f * PI.toFloat()
        val negOmega2Mass = -(omega * omega * mass)
        for (y in 0..rows) {
            for (x in 0..cols) {
                val i = index(x, y)
                if (isBorder(x, y)) {
                    forceX[i] = 0f
                    forceY[i] = 0f
                    continue
                }
                var fx = dispX[i] * negOmega2Mass - velX[i] * damping
                var fy = dispY[i] * negOmega2Mass - velY[i] * damping
                fx += spring(i, index(x - 1, y), true)
                fx += spring(i, index(x + 1, y), true)
                fy += spring(i, index(x, y - 1), false)
                fy += spring(i, index(x, y + 1), false)
                fx += (spring(i, index(x + 1, y + 1), true) * 0.5f +
                    spring(i, index(x - 1, y + 1), true) * 0.5f +
                    spring(i, index(x + 1, y - 1), true) * 0.5f +
                    spring(i, index(x - 1, y - 1), true) * 0.5f)
                fy += (spring(i, index(x + 1, y + 1), false) * 0.5f +
                    spring(i, index(x - 1, y + 1), false) * 0.5f +
                    spring(i, index(x - 1, y - 1), false) * 0.5f +
                    spring(i, index(x + 1, y - 1), false) * 0.5f)
                forceX[i] = fx * invMass
                forceY[i] = fy * invMass
            }
        }
        val decay = if (decaySeconds > 0f) {
            0.1.pow((SUB_STEP / decaySeconds).toDouble()).toFloat()
        } else {
            0f
        }
        for (i in 0 until nodeCount) {
            velX[i] = (forceX[i] * SUB_STEP + velX[i]) * decay
            velY[i] = (forceY[i] * SUB_STEP + velY[i]) * decay
            dispX[i] = (velX[i] * SUB_STEP + dispX[i]).coerceIn(-maxDisplacement, maxDisplacement)
            dispY[i] = (velY[i] * SUB_STEP + dispY[i]).coerceIn(-maxDisplacement, maxDisplacement)
        }
        for (y in 0..rows) {
            for (x in 0..cols) {
                if (!isBorder(x, y)) continue
                val i = index(x, y)
                dispX[i] = 0f
                dispY[i] = 0f
                velX[i] = 0f
                velY[i] = 0f
                forceX[i] = 0f
                forceY[i] = 0f
            }
        }
    }

    /** 任意 uv 处的位移，双线性插值到网格。 */
    override fun displacementAt(u: Float, v: Float, out: FloatArray) {
        bilinear(dispX, dispY, cols, rows, u, v, out)
    }

    /** 拷贝当前位移场成不可变快照：渲染线程读快照，主线程继续推进网格。 */
    fun snapshot(): LiquidEffectMath.Field {
        val sx = dispX.copyOf()
        val sy = dispY.copyOf()
        val c = cols
        val r = rows
        return LiquidEffectMath.Field { u, v, out -> bilinear(sx, sy, c, r, u, v, out) }
    }

    private fun bilinear(
        x: FloatArray,
        y: FloatArray,
        cols: Int,
        rows: Int,
        u: Float,
        v: Float,
        out: FloatArray,
    ) {
        val gx = (u.coerceIn(0f, 1f) * cols).coerceIn(0f, cols.toFloat())
        val gy = (v.coerceIn(0f, 1f) * rows).coerceIn(0f, rows.toFloat())
        val x0 = gx.toInt().coerceAtMost(cols - 1)
        val y0 = gy.toInt().coerceAtMost(rows - 1)
        val tx = gx - x0
        val ty = gy - y0
        val row = cols + 1
        val i00 = row * y0 + x0
        val i10 = i00 + 1
        val i01 = i00 + row
        val i11 = i01 + 1
        out[0] = lerp(lerp(x[i00], x[i10], tx), lerp(x[i01], x[i11], tx), ty)
        out[1] = lerp(lerp(y[i00], y[i10], tx), lerp(y[i01], y[i11], tx), ty)
    }

    /** 当前最大位移绝对值，用于判断是否还在动（决定是否继续帧回调）。 */
    fun maxAbsDisplacement(): Float {
        var m = 0f
        for (i in 0 until nodeCount) {
            val ax = abs(dispX[i])
            val ay = abs(dispY[i])
            if (ax > m) m = ax
            if (ay > m) m = ay
        }
        return m
    }

    fun displacementXAt(index: Int): Float = dispX[index]

    fun displacementYAt(index: Int): Float = dispY[index]

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    companion object {
        const val SUB_STEP = 1f / 120f
        /** 单次 step 最多推进 66ms，长帧后丢弃余量，防主线程雪崩。 */
        const val MAX_SUBSTEPS = 8
        const val GAUSSIAN_K = 6.2499604f
        const val GAUSSIAN_GAIN = 9f
        /** 拖动位移换算到节点速度的倍率。 */
        const val DRAG_GAIN = 26f
        /** 捏合开合量换算到径向速度的倍率。 */
        const val PINCH_GAIN = 8f
        const val TOUCH_IMPULSE_X = 0.018f
        const val TOUCH_IMPULSE_Y = -0.08f

        fun gridFor(width: Int, height: Int): Int {
            val lattice = SpringLattice(width, height)
            return lattice.nodeCount
        }

        /** 网格边长（列/行）与渲染取位移时一致的平滑衰减供调试。 */
        fun smoothstepFalloff(t: Float): Float {
            val c = t.coerceIn(0f, 1f)
            return ((((6f * c) - 15f) * c) + 10f) * c * c * c
        }

        fun hypot(x: Float, y: Float): Float = sqrt(x * x + y * y)
    }
}
