package com.coloros16.liquidglass.engine.effect

/**
 * 主体掩码：单通道 alpha，255 = 主体、0 = 背景。
 *
 * 掩码由抠图产出（原版走本地 AI 单元），本类只承载数据与尺寸换算，纯 JVM。
 */
class SubjectMask(val width: Int, val height: Int, val alpha: ByteArray) {

    init {
        require(width > 0 && height > 0) { "mask size must be positive: ${width}x$height" }
        require(alpha.size >= width * height) { "alpha size ${alpha.size} < ${width}x$height" }
    }

    fun alphaAt(x: Int, y: Int): Int {
        if (x < 0 || y < 0 || x >= width || y >= height) return 0
        return alpha[y * width + x].toInt() and 0xFF
    }

    /** 取反：主体↔背景，用于「只在背景生效」。 */
    fun inverted(): SubjectMask {
        val out = ByteArray(width * height)
        for (i in 0 until width * height) {
            out[i] = (255 - (alpha[i].toInt() and 0xFF)).toByte()
        }
        return SubjectMask(width, height, out)
    }

    /** 主体占比：alpha ≥ [threshold] 的像素比例。 */
    fun coverage(threshold: Int = 128): Float {
        val total = width * height
        var hit = 0
        for (i in 0 until total) {
            if ((alpha[i].toInt() and 0xFF) >= threshold) hit++
        }
        return hit.toFloat() / total
    }

    /** 双线性缩放到目标尺寸（与原版 FILTER_BITMAP_FLAG 上采样同口径）；同尺寸原样返回。 */
    fun resampled(targetWidth: Int, targetHeight: Int): SubjectMask {
        if (targetWidth == width && targetHeight == height) return this
        if (targetWidth <= 0 || targetHeight <= 0) return SubjectMask(1, 1, ByteArray(1))
        val out = ByteArray(targetWidth * targetHeight)
        for (y in 0 until targetHeight) {
            val sy = (y + 0.5f) * height / targetHeight - 0.5f
            val y0 = sy.toInt().coerceIn(0, height - 1)
            val y1 = (y0 + 1).coerceAtMost(height - 1)
            val ty = (sy - y0).coerceIn(0f, 1f)
            for (x in 0 until targetWidth) {
                val sx = (x + 0.5f) * width / targetWidth - 0.5f
                val x0 = sx.toInt().coerceIn(0, width - 1)
                val x1 = (x0 + 1).coerceAtMost(width - 1)
                val tx = (sx - x0).coerceIn(0f, 1f)
                val v00 = alpha[y0 * width + x0].toInt() and 0xFF
                val v10 = alpha[y0 * width + x1].toInt() and 0xFF
                val v01 = alpha[y1 * width + x0].toInt() and 0xFF
                val v11 = alpha[y1 * width + x1].toInt() and 0xFF
                val top = v00 + (v10 - v00) * tx
                val bottom = v01 + (v11 - v01) * tx
                val v = top + (bottom - top) * ty
                out[y * targetWidth + x] = (v + 0.5f).toInt().coerceIn(0, 255).toByte()
            }
        }
        return SubjectMask(targetWidth, targetHeight, out)
    }
}
