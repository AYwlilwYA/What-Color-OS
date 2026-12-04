package com.coloros16.liquidglass.engine.effect

import kotlin.math.max

/**
 * 主体层数学：掩码羽化与「按掩码抠主体」，纯 JVM。
 *
 * 抠出的主体层叠在时钟之上（原版景深做法），边缘必须羽化，否则主体轮廓是硬边。
 */
object DepthSubjectMath {

    /** 默认羽化半径（目标分辨率像素）。 */
    const val DEFAULT_FEATHER_PX = 2

    /** 羽化趟数：三趟盒式近似高斯。 */
    private const val FEATHER_PASSES = 3

    /** 羽化掩码：只糊 alpha，半径 ≤0 原样返回。 */
    fun feather(mask: SubjectMask, radiusPx: Int): SubjectMask {
        if (radiusPx <= 0) return mask
        val radius = radiusPx.coerceAtMost(max(mask.width, mask.height))
        var current = mask.alpha.copyOf(mask.width * mask.height)
        repeat(FEATHER_PASSES) {
            current = boxPass(current, mask.width, mask.height, radius, horizontal = true)
            current = boxPass(current, mask.width, mask.height, radius, horizontal = false)
        }
        return SubjectMask(mask.width, mask.height, current)
    }

    /**
     * 按掩码抠主体：RGB 取底图、alpha 取掩码（整体乘 [strength]）。
     *
     * 掩码为 0 的像素输出全透明；底图自带 alpha 不参与（壁纸不透明）。
     */
    fun extract(
        source: IntArray,
        width: Int,
        height: Int,
        mask: SubjectMask,
        strength: Float = 1f,
    ): IntArray {
        val out = IntArray(width * height)
        if (width <= 0 || height <= 0) return out
        val m = mask.resampled(width, height)
        val s = strength.coerceIn(0f, 1f)
        val total = width * height
        for (i in 0 until total) {
            val a = (((m.alpha[i].toInt() and 0xFF) * s) + 0.5f).toInt().coerceIn(0, 255)
            out[i] = if (a == 0) 0 else (a shl 24) or (source[i] and 0x00FFFFFF)
        }
        return out
    }

    /** 单趟盒式模糊；边缘按最近像素钳制（主体贴边时不向内缩）。 */
    private fun boxPass(
        pixels: ByteArray,
        width: Int,
        height: Int,
        radius: Int,
        horizontal: Boolean,
    ): ByteArray {
        val out = ByteArray(width * height)
        val lineCount = if (horizontal) height else width
        val lineLen = if (horizontal) width else height
        val span = radius * 2 + 1
        for (line in 0 until lineCount) {
            var sum = 0
            for (k in -radius..radius) {
                sum += valueAt(pixels, width, height, line, k.coerceIn(0, lineLen - 1), horizontal)
            }
            for (i in 0 until lineLen) {
                val v = (sum + span / 2) / span
                out[indexOf(line, i, width, horizontal)] = v.coerceIn(0, 255).toByte()
                val remove = (i - radius).coerceIn(0, lineLen - 1)
                val add = (i + radius + 1).coerceIn(0, lineLen - 1)
                sum += valueAt(pixels, width, height, line, add, horizontal) -
                    valueAt(pixels, width, height, line, remove, horizontal)
            }
        }
        return out
    }

    private fun indexOf(line: Int, pos: Int, width: Int, horizontal: Boolean): Int =
        if (horizontal) line * width + pos else pos * width + line

    private fun valueAt(
        pixels: ByteArray,
        width: Int,
        height: Int,
        line: Int,
        pos: Int,
        horizontal: Boolean,
    ): Int {
        val x = if (horizontal) pos else line
        val y = if (horizontal) line else pos
        if (x < 0 || y < 0 || x >= width || y >= height) return 0
        return pixels[y * width + x].toInt() and 0xFF
    }
}
