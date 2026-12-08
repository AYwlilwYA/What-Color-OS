package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/**
 * 闪卡 D5 图案：内置几款自绘图形。
 *
 * 官方 17 张图案受素材禁令不入包，这里只用代码画基础形状（白形透明底），
 * 作为 D5 粒子纹理供用户选择。
 */
object SpecialPatternFactory {

    const val NONE = ""
    const val DOT = "self_dot"
    const val STAR = "self_star"
    const val HEART = "self_heart"
    const val RING = "self_ring"

    val all: List<String> = listOf(NONE, DOT, STAR, HEART, RING)

    private const val SIZE = 256

    /** 按 token 生成图案位图；未知 token 返回 null（调用方按内置软圆处理）。 */
    fun create(token: String): Bitmap? {
        if (token == NONE) return null
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val c = SIZE / 2f
        when (token) {
            DOT -> canvas.drawCircle(c, c, SIZE * 0.42f, paint)
            RING -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = SIZE * 0.14f
                canvas.drawCircle(c, c, SIZE * 0.36f, paint)
            }
            STAR -> canvas.drawPath(starPath(c, c, SIZE * 0.44f, SIZE * 0.18f), paint)
            HEART -> canvas.drawPath(heartPath(c, SIZE * 0.44f), paint)
            else -> {
                bitmap.recycle()
                return null
            }
        }
        return bitmap
    }

    private fun starPath(cx: Float, cy: Float, outer: Float, inner: Float): Path {
        val path = Path()
        val points = 10
        for (i in 0 until points) {
            val r = if (i % 2 == 0) outer else inner
            val angle = (-90.0 + i * 36.0) * Math.PI / 180.0
            val x = cx + (r * cos(angle)).toFloat()
            val y = cy + (r * sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }

    private fun heartPath(cx: Float, half: Float): Path {
        val path = Path()
        val top = cx - half
        path.moveTo(cx, cx + half * 0.85f)
        path.cubicTo(
            cx - half * 1.35f, cx - half * 0.15f,
            cx - half * 0.55f, top - half * 0.15f,
            cx, top + half * 0.28f,
        )
        path.cubicTo(
            cx + half * 0.55f, top - half * 0.15f,
            cx + half * 1.35f, cx - half * 0.15f,
            cx, cx + half * 0.85f,
        )
        path.close()
        return path
    }
}
