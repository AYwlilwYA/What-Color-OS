package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import com.coloros16.liquidglass.engine.effect.FlashCardEffectMath

/**
 * 闪卡特效渲染：光斑除法提亮 + 边缘渐隐，预览与 hook 共用。
 *
 * 底图由调用方持有；返回位图由调用方管理。
 */
object FlashCardEffectRenderer {

    fun render(
        source: Bitmap,
        width: Int,
        height: Int,
        strength: Float,
        time: Float = 0f,
        sensorX: Float = 0f,
        sensorY: Float = 0f,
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
        val out = FlashCardEffectMath.composePixels(
            pixels, w, h, FlashCardEffectMath.paramsFor(strength), time, sensorX, sensorY,
        )
        if (base !== source) base.recycle()
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /** 第三样式：光束场除法提亮，soX/soY 决定光束中心。 */
    fun renderD3(
        source: Bitmap,
        width: Int,
        height: Int,
        strength: Float,
        soX: Float = 0f,
        soY: Float = 0f,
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
        val out = FlashCardEffectMath.composeD3Pixels(
            pixels, w, h, FlashCardEffectMath.paramsFor(strength),
            FlashCardEffectMath.D3Params(soX = soX, soY = soY),
        )
        if (base !== source) base.recycle()
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /** 第四样式：3D simplex 粒子场除法提亮。 */
    fun renderD4(
        source: Bitmap,
        width: Int,
        height: Int,
        strength: Float,
        evolution: Float = 0f,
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
        val out = FlashCardEffectMath.composeD4Pixels(
            pixels, w, h, strength, evolution = evolution,
        )
        if (base !== source) base.recycle()
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /** 第五样式：双重除法提亮，sensorX/sensorY 决定粒子闪烁相位。 */
    fun renderD5(
        source: Bitmap,
        width: Int,
        height: Int,
        strength: Float,
        time: Float = 0f,
        sensorX: Float = 0f,
        sensorY: Float = 0f,
        pattern: IntArray? = null,
        patternWidth: Int = 0,
        patternHeight: Int = 0,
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
        val out = FlashCardEffectMath.composeD5Pixels(
            pixels, w, h, FlashCardEffectMath.paramsFor(strength), time,
            FlashCardEffectMath.D5Params(
                sensorX = sensorX, sensorY = sensorY,
                pattern = pattern, patternWidth = patternWidth, patternHeight = patternHeight,
            ),
        )
        if (base !== source) base.recycle()
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /** 第二样式：径向外辉曲线 + 除法提亮，sensorX/sensorY 决定虹彩中心与相位。 */
    fun renderD2(
        source: Bitmap,
        width: Int,
        height: Int,
        strength: Float,
        time: Float = 0f,
        sensorX: Float = 0f,
        sensorY: Float = 0f,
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
        val out = FlashCardEffectMath.composeD2Pixels(
            pixels, w, h, FlashCardEffectMath.paramsFor(strength), time,
            0.5f + 0.5f * sensorX.coerceIn(-1f, 1f),
            0.5f + 0.5f * sensorY.coerceIn(-1f, 1f),
        )
        if (base !== source) base.recycle()
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
