package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import com.coloros16.liquidglass.engine.effect.LiquidEffectMath
import com.coloros16.liquidglass.engine.effect.SubjectMask

/**
 * 液态特效渲染：焦散位移 + 高光叠到壁纸上，预览与 hook 共用。
 *
 * 底图由调用方持有；返回位图由调用方管理。掩码可选，缺失时整屏生效。
 */
object LiquidEffectRenderer {

    fun render(
        source: Bitmap,
        width: Int,
        height: Int,
        strength: Float,
        timeSeconds: Float = 0f,
        mask: SubjectMask? = null,
        surfaceType: Int = 0,
        alpha: Float = 1f,
        displacement: LiquidEffectMath.Field? = null,
        displacementGain: Float = 1f,
        refractionGear: Int = LiquidEffectMath.DEFAULT_REFRACTION_GEAR,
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
        val params = LiquidEffectMath.paramsFor(strength, refractionGear)
        val out = LiquidEffectMath.composePixels(
            pixels, w, h, params, timeSeconds,
            maskR = mask?.alpha, maskG = mask?.alpha,
            surfaceType = surfaceType, alpha = alpha,
            displacement = displacement, displacementGain = displacementGain,
        )
        if (base !== source) base.recycle()
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * 触摸逐帧只做位移重采样：先渲染一张静态液态图，之后每帧只扭曲它。
     *
     * 液态焦散逐像素 25 次迭代，逐帧整幅重算是几十倍开销；此处只双线性取样。
     */
    fun warp(
        source: Bitmap,
        displacement: LiquidEffectMath.Field,
        gain: Float = 1f,
    ): Bitmap? {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0 || source.isRecycled) return null
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = LiquidEffectMath.warpPixels(pixels, w, h, displacement, gain)
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * 焦散法线场：与 [render] 同一强度/时长算一次，供逐帧 tap 位移按法线方向扭曲。
     *
     * 尺寸应与实际参与逐帧扭曲的位图一致（hook 侧 1/4 底图、预览侧效果层）。
     */
    fun normalField(
        width: Int,
        height: Int,
        strength: Float,
        timeSeconds: Float = 0f,
    ): FloatArray {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        return LiquidEffectMath.normalField(w, h, w.toFloat() / h, timeSeconds, LiquidEffectMath.paramsFor(strength))
    }
}
