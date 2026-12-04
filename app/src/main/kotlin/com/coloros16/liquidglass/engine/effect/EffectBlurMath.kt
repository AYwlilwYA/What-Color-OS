package com.coloros16.liquidglass.engine.effect

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * 原版玻璃背景模糊的权重与卷积，纯 JVM。
 *
 * 参数来自系统 patternglass `config.json`：`step` 为采样步长（像素）、`radius` 为采样数；
 * σ = radius/3（`BLUR_RADIUS_FACTOR=1/3`），权重 `w·exp(-i²/2σ²)`，横竖各一遍后按总和归一。
 */
object EffectBlurMath {

    /** 原版 `BLUR_RADIUS_FACTOR`。 */
    const val RADIUS_FACTOR = 1f / 3f

    /** 目标分辨率下的 σ（像素）：σ = radius × step × 1/3 × 缩放。 */
    fun sigmaPx(step: Int, radius: Int, scale: Float): Float {
        if (step <= 0 || radius <= 0 || scale <= 0f) return 0f
        return radius * step * RADIUS_FACTOR * scale
    }

    /**
     * 单趟高斯权重（每侧）：`[0]=w0`，`[i]=w0·exp(-i²/2σ²)`（i≥1），尾部截到 ±3σ。
     *
     * 归一条件是 `w0 + 2·Σw[i] = 1`（左右两侧各取一次），与原版 `uBlurWeightFactor` 同口径。
     */
    fun weights(sigma: Float): FloatArray {
        if (!(sigma > 0f)) return floatArrayOf(1f)
        val taps = ceil(3f * sigma).toInt().coerceAtLeast(1)
        val w0 = 1f / (sigma * sqrt(2f * Math.PI.toFloat()))
        val w = FloatArray(taps + 1)
        var sum = w0
        w[0] = w0
        for (i in 1..taps) {
            val wi = w0 * exp(-(i * i) / (2f * sigma * sigma))
            w[i] = wi
            sum += 2f * wi
        }
        if (sum <= 0f) return floatArrayOf(1f)
        for (i in w.indices) w[i] /= sum
        return w
    }

    /**
     * 横竖两趟高斯卷积，边缘按最近像素钳制。
     *
     * [pixels] 为 AARRGGBB 行优先数组；返回新数组，不改动入参。
     */
    fun blurGrid(pixels: IntArray, width: Int, height: Int, sigma: Float): IntArray {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return pixels.copyOf()
        val w = weights(sigma)
        if (w.size <= 1) return pixels.copyOf()
        val temp = IntArray(width * height)
        val taps = w.size - 1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var a = 0f
                var r = 0f
                var g = 0f
                var b = 0f
                for (i in 0..taps) {
                    val wi = w[i]
                    if (i == 0) {
                        val c = pixels[row + x]
                        a += (c ushr 24 and 0xFF) * wi
                        r += (c ushr 16 and 0xFF) * wi
                        g += (c ushr 8 and 0xFF) * wi
                        b += (c and 0xFF) * wi
                    } else {
                        val xa = (x - i).coerceAtLeast(0)
                        val xb = (x + i).coerceAtMost(width - 1)
                        val ca = pixels[row + xa]
                        val cb = pixels[row + xb]
                        a += ((ca ushr 24 and 0xFF) + (cb ushr 24 and 0xFF)) * wi
                        r += ((ca ushr 16 and 0xFF) + (cb ushr 16 and 0xFF)) * wi
                        g += ((ca ushr 8 and 0xFF) + (cb ushr 8 and 0xFF)) * wi
                        b += ((ca and 0xFF) + (cb and 0xFF)) * wi
                    }
                }
                temp[row + x] = (clamp(a) shl 24) or (clamp(r) shl 16) or (clamp(g) shl 8) or clamp(b)
            }
        }
        val out = IntArray(width * height)
        for (x in 0 until width) {
            for (y in 0 until height) {
                var a = 0f
                var r = 0f
                var g = 0f
                var b = 0f
                for (i in 0..taps) {
                    val wi = w[i]
                    if (i == 0) {
                        val c = temp[y * width + x]
                        a += (c ushr 24 and 0xFF) * wi
                        r += (c ushr 16 and 0xFF) * wi
                        g += (c ushr 8 and 0xFF) * wi
                        b += (c and 0xFF) * wi
                    } else {
                        val ya = (y - i).coerceAtLeast(0)
                        val yb = (y + i).coerceAtMost(height - 1)
                        val ca = temp[ya * width + x]
                        val cb = temp[yb * width + x]
                        a += ((ca ushr 24 and 0xFF) + (cb ushr 24 and 0xFF)) * wi
                        r += ((ca ushr 16 and 0xFF) + (cb ushr 16 and 0xFF)) * wi
                        g += ((ca ushr 8 and 0xFF) + (cb ushr 8 and 0xFF)) * wi
                        b += ((ca and 0xFF) + (cb and 0xFF)) * wi
                    }
                }
                out[y * width + x] = (clamp(a) shl 24) or (clamp(r) shl 16) or (clamp(g) shl 8) or clamp(b)
            }
        }
        return out
    }

    private fun clamp(v: Float): Int = (v + 0.5f).toInt().coerceIn(0, 255)
}
