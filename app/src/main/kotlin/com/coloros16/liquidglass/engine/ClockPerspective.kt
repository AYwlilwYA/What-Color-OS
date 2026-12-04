package com.coloros16.liquidglass.engine

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 时钟 3D 透视：俯仰 / 偏航 / 视距 → 3×3 投影矩阵。
 *
 * 输出顺序与 `android.graphics.Matrix.setValues` 一致（行主序）：
 * `x' = m0*x + m1*y + m2`、`y' = m3*x + m4*y + m5`、`w' = m6*x + m7*y + m8`。
 * 纯 JVM，预览与 hook 共用。
 */
object ClockPerspective {

    /** 最大俯仰 / 偏航角，避免接近 90° 时矩阵退化。 */
    const val MAX_ANGLE_DEG = 75f

    /** 默认视距（相对时钟字号的倍数），越大越平。 */
    const val DEFAULT_DISTANCE = 2.2f
    const val MIN_DISTANCE = 1.2f
    const val MAX_DISTANCE = 8f

    /** 时钟平面倾角；全默认即正对屏幕。 */
    data class Tilt(
        val rotateXDeg: Float = 0f,
        val rotateYDeg: Float = 0f,
        val distance: Float = DEFAULT_DISTANCE,
    ) {
        val identity: Boolean
            get() = rotateXDeg == 0f && rotateYDeg == 0f

        fun sanitized(): Tilt = Tilt(
            rotateXDeg = rotateXDeg.coerceIn(-MAX_ANGLE_DEG, MAX_ANGLE_DEG),
            rotateYDeg = rotateYDeg.coerceIn(-MAX_ANGLE_DEG, MAX_ANGLE_DEG),
            distance = distance.coerceIn(MIN_DISTANCE, MAX_DISTANCE),
        )
    }

    val FLAT = Tilt()

    /**
     * 构造以时钟中心为原点的投影矩阵。
     *
     * [widthPx] / [heightPx] 是内容外接框，只用于保证视距足够、四角分母不为零。
     * 正俯仰 = 上边后仰（屏幕 y 向下，底部朝观察者放大）；正偏航 = 右侧后仰。
     */
    fun matrix(widthPx: Float, heightPx: Float, tilt: Tilt, out: FloatArray = FloatArray(9)): FloatArray {
        val t = tilt.sanitized()
        if (t.identity) {
            out[0] = 1f; out[1] = 0f; out[2] = 0f
            out[3] = 0f; out[4] = 1f; out[5] = 0f
            out[6] = 0f; out[7] = 0f; out[8] = 1f
            return out
        }
        val halfW = abs(widthPx) * 0.5f
        val halfH = abs(heightPx) * 0.5f
        val reach = hypot(halfW, halfH)
        val dist = maxOf(t.distance * maxOf(abs(heightPx), 1f), reach * 1.5f + 1f)
        val cosY = cos(Math.toRadians(t.rotateYDeg.toDouble())).toFloat()
        val sinY = sin(Math.toRadians(t.rotateYDeg.toDouble())).toFloat()
        val cosX = cos(Math.toRadians(t.rotateXDeg.toDouble())).toFloat()
        val sinX = sin(Math.toRadians(t.rotateXDeg.toDouble())).toFloat()
        out[0] = cosY
        out[1] = 0f
        out[2] = 0f
        out[3] = sinY * sinX
        out[4] = cosX
        out[5] = 0f
        out[6] = sinY * cosX / dist
        out[7] = -sinX / dist
        out[8] = 1f
        return out
    }

    /** 投影单点（输入为相对时钟中心的像素坐标），供命中框与测试使用。 */
    fun project(x: Float, y: Float, widthPx: Float, heightPx: Float, tilt: Tilt): FloatArray {
        val m = matrix(widthPx, heightPx, tilt)
        val px = m[0] * x + m[1] * y + m[2]
        val py = m[3] * x + m[4] * y + m[5]
        val pw = m[6] * x + m[7] * y + m[8]
        val w = if (abs(pw) < 1e-6f) 1e-6f else pw
        return floatArrayOf(px / w, py / w)
    }

    /**
     * 倾斜后的外接框：输出左、上、右、下。
     *
     * 输入框以中心对称；倾斜时把四角投影后取极值，命中框才能跟着透视变形走。
     */
    fun bounds(
        cx: Float,
        cy: Float,
        halfW: Float,
        halfH: Float,
        widthPx: Float,
        heightPx: Float,
        tilt: Tilt,
        out: FloatArray = FloatArray(4),
    ): FloatArray {
        val t = tilt.sanitized()
        if (t.identity) {
            out[0] = cx - halfW
            out[1] = cy - halfH
            out[2] = cx + halfW
            out[3] = cy + halfH
            return out
        }
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (sx in intArrayOf(-1, 1)) {
            for (sy in intArrayOf(-1, 1)) {
                val p = project(sx * halfW, sy * halfH, widthPx, heightPx, t)
                val x = cx + p[0]
                val y = cy + p[1]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        out[0] = minX
        out[1] = minY
        out[2] = maxX
        out[3] = maxY
        return out
    }
}
