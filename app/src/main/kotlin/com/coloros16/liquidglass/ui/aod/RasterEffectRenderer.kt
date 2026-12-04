package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import com.coloros16.liquidglass.engine.effect.RasterEffectMath

/**
 * 光栅特效渲染：A/B 双图按进度滑入混合，带内竖条纹折射 + 色散 + 阴影，预览与 hook 共用。
 *
 * 底图由调用方持有；返回位图由调用方管理。
 */
object RasterEffectRenderer {

    fun render(
        source: Bitmap,
        width: Int,
        height: Int,
        strength: Float,
        progress: Float = 0.5f,
        alpha: Float = 1f,
        sourceB: Bitmap? = null,
        progressA: Float = progress,
        direction: Float = 0f,
        deriveSecond: Boolean = true,
        lowQuality: Boolean = false,
    ): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val base = if (source.width == width && source.height == height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, width, height, true)
        }
        val w = base.width
        val h = base.height
        if (w <= 0 || h <= 0) {
            if (base !== source) base.recycle()
            return null
        }
        val pixels = IntArray(w * h)
        base.getPixels(pixels, 0, w, 0, 0, w, h)
        var second = if (sourceB === source) null else sourceB
        val scaledSecond = second != null && second !== base &&
            (second.width != w || second.height != h)
        if (scaledSecond) second = Bitmap.createScaledBitmap(second!!, w, h, true)
        val pixelsB = when {
            second === null && deriveSecond -> RasterEffectMath.toneVariant(pixels, w, h)
            second == null || second === base -> null
            else -> IntArray(w * h).also { second.getPixels(it, 0, w, 0, 0, w, h) }
        }
        val out = RasterEffectMath.composePixels(
            pixels, w, h, RasterEffectMath.paramsFor(strength),
            progress, alpha, pixelsB, progressA, direction, lowQuality,
        )
        if (scaledSecond) second?.recycle()
        if (base !== source) base.recycle()
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
