package com.coloros16.liquidglass.engine

import kotlin.math.sqrt

/**
 * 字形距离场：由二值覆盖掩码生成带符号欧氏距离与法线。
 *
 * 纯 JVM，预览与 hook 共用；像素编码约定 R=距离、G/B=法线、A=255。
 */
object ClockSdfMath {

    /** 距离饱和半径（编码时把 ±pad 之外压平）。 */
    const val NORM_DENOMINATOR = 22.627417f

    /**
     * 带符号距离（px）：内部为负、外部为正，边界约 0。
     *
     * [inside] 按行优先，长度至少 `width*height`。
     */
    fun signedDistance(inside: BooleanArray, width: Int, height: Int): FloatArray {
        require(width > 0 && height > 0) { "size must be positive" }
        require(inside.size >= width * height) { "mask too small" }
        val n = width * height
        val out = FloatArray(n)
        val toOutside = FloatArray(n)
        val toInside = FloatArray(n)
        for (i in 0 until n) {
            if (inside[i]) {
                toOutside[i] = 0f
                toInside[i] = Float.POSITIVE_INFINITY
            } else {
                toOutside[i] = Float.POSITIVE_INFINITY
                toInside[i] = 0f
            }
        }
        val distOutside = squaredEdt(toOutside, width, height)
        val distInside = squaredEdt(toInside, width, height)
        for (i in 0 until n) {
            out[i] = if (inside[i]) -sqrt(distInside[i]) else sqrt(distOutside[i])
        }
        return out
    }

    /** 法线（交错 nx,ny）：距离场梯度取反前先归一，零梯度退 (0,-1)。 */
    fun normals(sdf: FloatArray, width: Int, height: Int): FloatArray {
        val out = FloatArray(width * height * 2)
        for (y in 0 until height) {
            val up = (y - 1).coerceAtLeast(0)
            val down = (y + 1).coerceAtMost(height - 1)
            for (x in 0 until width) {
                val left = (x - 1).coerceAtLeast(0)
                val right = (x + 1).coerceAtMost(width - 1)
                val dx = sdf[y * width + right] - sdf[y * width + left]
                val dy = sdf[down * width + x] - sdf[up * width + x]
                val len = sqrt(dx * dx + dy * dy)
                val i = (y * width + x) * 2
                if (len > 1e-6f) {
                    out[i] = dx / len
                    out[i + 1] = dy / len
                } else {
                    out[i] = 0f
                    out[i + 1] = -1f
                }
            }
        }
        return out
    }

    /**
     * 编码为 ARGB：R=距离码（0.5±0.5，±[pad] 饱和）、G/B=法线码、A=255。
     */
    fun encodeArgb(sdf: FloatArray, width: Int, height: Int, pad: Float): IntArray {
        require(pad > 0f) { "pad must be positive" }
        val normals = normals(sdf, width, height)
        val out = IntArray(width * height)
        for (i in out.indices) {
            val d = (sdf[i] / pad).coerceIn(-1f, 1f)
            val r = ((0.5f + 0.5f * d) * 255f).toInt().coerceIn(0, 255)
            val g = ((0.5f + 0.5f * normals[i * 2]) * 255f).toInt().coerceIn(0, 255)
            val b = ((0.5f + 0.5f * normals[i * 2 + 1]) * 255f).toInt().coerceIn(0, 255)
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return out
    }

    /** 二维平方距离变换（Felzenszwalb 两遍一维）。 */
    private fun squaredEdt(f: FloatArray, width: Int, height: Int): FloatArray {
        val n = width * height
        val tmp = FloatArray(n)
        val line = FloatArray(maxOf(width, height))
        val result = FloatArray(maxOf(width, height))
        val v = IntArray(maxOf(width, height))
        val z = FloatArray(maxOf(width, height) + 1)
        for (x in 0 until width) {
            for (y in 0 until height) line[y] = f[y * width + x]
            edt1d(line, result, v, z, height)
            for (y in 0 until height) tmp[y * width + x] = result[y]
        }
        val out = FloatArray(n)
        for (y in 0 until height) {
            for (x in 0 until width) line[x] = tmp[y * width + x]
            edt1d(line, result, v, z, width)
            for (x in 0 until width) out[y * width + x] = result[x]
        }
        return out
    }

    private fun edt1d(f: FloatArray, out: FloatArray, v: IntArray, z: FloatArray, n: Int) {
        // 无种子行用大常数代替无穷，避免包络斜率出现 NaN；有种子时大常数必然被压掉。
        for (i in 0 until n) {
            if (!f[i].isFinite()) f[i] = NO_SEED
        }
        var k = 0
        v[0] = 0
        z[0] = Float.NEGATIVE_INFINITY
        z[1] = Float.POSITIVE_INFINITY
        for (q in 1 until n) {
            var s = ((f[q] + q.toFloat() * q) - (f[v[k]] + v[k].toFloat() * v[k])) /
                (2f * q - 2f * v[k])
            while (s <= z[k]) {
                k--
                s = ((f[q] + q.toFloat() * q) - (f[v[k]] + v[k].toFloat() * v[k])) /
                    (2f * q - 2f * v[k])
            }
            k++
            v[k] = q
            z[k] = s
            z[k + 1] = Float.POSITIVE_INFINITY
        }
        k = 0
        for (q in 0 until n) {
            while (z[k + 1] < q) k++
            val dq = q - v[k]
            out[q] = dq.toFloat() * dq + f[v[k]]
        }
    }

    private const val NO_SEED = 1e18f
}
