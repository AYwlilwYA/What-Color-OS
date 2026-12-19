package com.coloros16.liquidglass.engine

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// 将时钟行外接框按绘制顺序变换到通知区坐标
object ClockNotificationBounds {
    fun halfHeight(
        fontPx: Float,
        timeWidth: Float,
        rowBottom: Float,
        stretchY: Float,
        rotationDeg: Float,
        tilt: ClockPerspective.Tilt,
    ): Float {
        val halfH = maxOf(fontPx * 0.75f, rowBottom) * stretchY
        val halfW = timeWidth * 0.5f
        if (tilt.identity && rotationDeg == 0f) return halfH
        val angle = Math.toRadians(rotationDeg.toDouble())
        val sine = sin(angle).toFloat()
        val cosine = cos(angle).toFloat()
        if (tilt.identity) return abs(cosine) * halfH + abs(sine) * halfW
        val matrix = ClockPerspective.matrix(timeWidth, fontPx * 2f, tilt)
        var maxY = 0f
        repeat(4) { corner ->
            val x = if (corner and 1 == 0) -halfW else halfW
            val y = if (corner and 2 == 0) -halfH else halfH
            val w = matrix[6] * x + matrix[7] * y + matrix[8]
            if (w <= 0f) return Float.NaN
            val px = matrix[0] * x + matrix[1] * y
            val py = matrix[3] * x + matrix[4] * y
            maxY = maxOf(maxY, (sine * px + cosine * py) / w)
        }
        return maxY
    }
}
