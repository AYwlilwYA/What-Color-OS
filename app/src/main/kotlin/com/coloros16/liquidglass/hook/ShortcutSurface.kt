package com.coloros16.liquidglass.hook

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Color
import android.graphics.Paint

internal object ShortcutSurface {
    // 解锁通知面板的虚拟按钮按壁纸坐标采样，与真实按钮共用同一材质。
    class Lens {
        private val material by lazy { KeyguardGlassMaterial(false) }
        private val transform = floatArrayOf(1f,0f,0f,0f,1f,0f,0f,0f,1f)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var failed = false

        fun draw(canvas: Canvas, bitmap: Bitmap?, left: Int, top: Int, diameter: Int,
                 width: Int, height: Int, reveal: Float): Boolean {
            if (bitmap == null || bitmap.isRecycled || !canvas.isHardwareAccelerated || failed ||
                reveal <= 0f || diameter <= 0 || width <= 0 || height <= 0) return false
            return try {
                transform[2] = left.toFloat()
                transform[5] = top.toFloat()
                val radius = diameter * .5f
                material.update(bitmap, transform, diameter.toFloat(), diameter.toFloat(), width, height, 1f, radius)
                paint.shader = material.shader
                paint.alpha = (reveal.coerceIn(0f,1f) * 255).toInt()
                canvas.drawCircle(radius, radius, radius, paint)
                true
            } catch (failure: Throwable) {
                failed = true
                com.coloros16.liquidglass.log.Lg.w("LgIosShade", "shortcut fallback ${failure.javaClass.simpleName}")
                false
            }
        }
    }

    // 画快捷按钮底色和边缘，前景由调用方绘制。
    fun draw(
        canvas: Canvas, paint: Paint, cx: Float, cy: Float, radius: Float,
        active: Boolean, pressure: Float, alpha: Int = 255, glass: Boolean = false,
    ) {
        if (radius <= 0f || !radius.isFinite() || alpha <= 0) return
        val intensity = pressure.coerceIn(0f, 1f)
        val opacity = alpha.coerceIn(0, 255)
        if (glass && !active && intensity == 0f) return
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.WHITE
        if (glass || active) {
            val amount = if (active) .79f + .14f * intensity else .17f * intensity
            paint.alpha = (amount * opacity).toInt()
            canvas.drawCircle(cx, cy, radius, paint)
            return
        }
        paint.shader = LinearGradient(cx-radius, cy-radius, cx+radius, cy+radius,
            0x48ffffff, 0x24101822, Shader.TileMode.CLAMP)
        paint.alpha = opacity
        canvas.drawCircle(cx, cy, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = maxOf(1f, radius * .023f)
        paint.shader = LinearGradient(cx-radius, cy-radius, cx+radius, cy+radius,
            0xafffffff.toInt(), 0x24ffffff, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius - paint.strokeWidth * .5f, paint)
        paint.shader = null
    }
}
