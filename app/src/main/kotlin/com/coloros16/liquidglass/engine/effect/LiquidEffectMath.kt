package com.coloros16.liquidglass.engine.effect

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 液态特效的像素数学：焦散位移 + 低波位移 + 高光，按折射后的 UV 重采样壁纸。
 *
 * 与 shader 同序：先算低频波与 25 次黄金角焦散，再按边缘渐隐混合位移。
 * 纯 JVM（零 android.*），App 预览与 hook 共用。
 */
object LiquidEffectMath {

    const val LOW_WAVE_FREQ = 1f
    const val LOW_WAVE_AMP = 0.08f
    const val LOW_WAVE_SPEED = 2f
    const val WAVE_ITERATIONS = 25
    const val WARP_STRENGTH = -0.66f
    const val GOLDEN_ANGLE = 2.399963f
    const val CAUSTIC_SPACE_SCALE = 30f
    const val CAUSTIC_TIME_SCALE = 7f
    const val EDGE_FADE_WIDTH = 0.12f
    const val MASK_BLUR_RADIUS = 0.06f
    const val MASK_BLUR_KERNEL_RADIUS = 8

    /** 参数：焦散 0.05 / 高光 1.2 / 波强 0.1 与原版配置默认值一致。 */
    data class Params(
        val caustic: Float = 0.05f,
        val highlights: Float = 1.2f,
        val waves: Float = 0.1f,
        val lowWaveDirX: Float = 1f,
        val lowWaveDirY: Float = 0.3f,
        val highlightColor: Int = 0xFFFFFF,
        val taps: List<Tap> = emptyList(),
        val tapRadiusScale: Float = 1f,
    )

    /** 单点触摸折射：uv 归一化位置、半径（屏幕高度基准）、强度。 */
    data class Tap(val u: Float, val v: Float, val radius: Float, val strength: Float)

    /** 黄金角方向表（i/25 的 Fibonacci 球面点），一次算好复用。 */
    private val directions: FloatArray by lazy {
        val out = FloatArray(WAVE_ITERATIONS * 3)
        for (i in 0 until WAVE_ITERATIONS) {
            val v = 1f - (2f * i + 1f) / WAVE_ITERATIONS
            val r = sqrt(max(1f - v * v, 0f))
            val a = i * GOLDEN_ANGLE
            out[i * 3] = cos(a) * r
            out[i * 3 + 1] = sin(a) * r
            out[i * 3 + 2] = v
        }
        out
    }

    /** 一级输出：位移 x/y、高光强度、tap 权重（原版 p1 的 a 通道）。 */
    private val out = ThreadLocal.withInitial<FloatArray> { FloatArray(4) }

    /** 焦散梯度临时量，避免逐像素分配。 */
    private val gradTemp = ThreadLocal.withInitial<FloatArray> { FloatArray(2) }

    /** 外部位移场：触摸弹簧格子等按 uv 给出归一化屏幕位移。 */
    fun interface Field {
        fun displacementAt(u: Float, v: Float, out: FloatArray)
    }

    /**
     * 焦散采样：返回 (offsetX, offsetY, highlight)。
     *
     * u/v 为归一化坐标，ratio 为宽高比，time 秒，size 归一场尺寸。
     */
    fun caustic(u: Float, v: Float, ratio: Float, time: Float, size: Float, p: Params): FloatArray {
        val grad = gradTemp.get() ?: FloatArray(2)
        val total = gradientAt(u, v, ratio, time, size, p, grad)
        val nx = -grad[0] * 2f
        val ny = -grad[1] * 2f
        val nz = 1f
        val nlen = sqrt(nx * nx + ny * ny + nz * nz)
        val nxn = nx / nlen
        val nyn = ny / nlen
        val cubed = total * total * total
        // 原版 p1：焦散与高光再叠一份按 tap 半径加权的局部量，a 通道给出 tap 占比
        val tap = tapSum(u, v, ratio, p)
        val tapX = nxn * tap * 0.1f
        val tapY = nyn * tap * 0.1f
        val shakeHl = cubed * p.highlights
        val tapHl = cubed * tap
        val fx = nxn * p.caustic + tapX
        val fy = nyn * p.caustic + tapY
        val hl = shakeHl + tapHl
        val norm = abs(fx) + abs(fy) + 0.0001f
        val tapRatio = if (tap != 0f) (abs(tapX) + abs(tapY)) / norm else 0f
        val tapHRatio = if (tap != 0f) tapHl / (hl + 0.0001f) else 0f
        val result = out.get() ?: FloatArray(4)
        result[0] = fx
        result[1] = fy
        result[2] = hl
        result[3] = max(tapRatio, tapHRatio)
        return result
    }

    /**
     * 焦散场的梯度与幅度：原版 p1 `_fc`，返回总幅度、梯度写入 [gradOut]。
     *
     * 低频波先偏置采样位置，再 25 次黄金角迭代，逐步扭曲 spacePos/timePhase。
     */
    private fun gradientAt(
        u: Float,
        v: Float,
        ratio: Float,
        time: Float,
        size: Float,
        p: Params,
        gradOut: FloatArray,
    ): Float {
        val x = u * ratio
        var dirX = p.lowWaveDirX
        var dirY = p.lowWaveDirY
        val len = sqrt(dirX * dirX + dirY * dirY)
        if (len > 1e-6f) {
            dirX /= len
            dirY /= len
        } else {
            dirX = 1f
            dirY = 0f
        }
        val lowPhase = (x * dirX + v * dirY) * LOW_WAVE_FREQ - time * LOW_WAVE_SPEED
        val lowX = dirX * sin(lowPhase) * LOW_WAVE_AMP * p.waves
        val lowY = dirY * sin(lowPhase) * LOW_WAVE_AMP * p.waves
        var spaceX = x * CAUSTIC_SPACE_SCALE / size + lowX
        var spaceY = v * CAUSTIC_SPACE_SCALE / size + lowY
        var timePhase = time * CAUSTIC_TIME_SCALE
        var total = 0f
        var gradX = 0f
        var gradY = 0f
        val dirs = directions
        for (i in 0 until WAVE_ITERATIONS) {
            val dx = dirs[i * 3]
            val dy = dirs[i * 3 + 1]
            val dz = dirs[i * 3 + 2]
            val phase = dx * spaceX + dy * spaceY + dz * timePhase
            val amplitude = exp(sin(phase) - 1f)
            val dAmplitude = amplitude * cos(phase)
            val warp = dAmplitude * WARP_STRENGTH
            spaceX += dx * warp
            spaceY += dy * warp
            timePhase += dz * warp
            total += amplitude
            gradX += dx * dAmplitude
            gradY += dy * dAmplitude
        }
        val inv = 1f / WAVE_ITERATIONS
        gradOut[0] = gradX * inv
        gradOut[1] = gradY * inv
        return total * inv
    }

    /**
     * 焦散法线场：按 [width]×[height] 逐像素算单位法线 (nx,ny)，供逐帧 tap 位移用。
     *
     * 与原版 p1 `_ve = normalize(vec3(-_vc*2, 1))` 同式；静态底图渲染一次后缓存复用。
     */
    fun normalField(
        width: Int,
        height: Int,
        ratio: Float,
        time: Float,
        p: Params,
    ): FloatArray {
        val normals = FloatArray(width * height * 2)
        if (width <= 0 || height <= 0) return normals
        val grad = FloatArray(2)
        for (y in 0 until height) {
            val v = (y + 0.5f) / height
            for (x in 0 until width) {
                val u = (x + 0.5f) / width
                gradientAt(u, v, ratio, time, 1f, p, grad)
                val nx = -grad[0] * 2f
                val ny = -grad[1] * 2f
                val nlen = sqrt(nx * nx + ny * ny + 1f)
                val at = (y * width + x) * 2
                normals[at] = nx / nlen
                normals[at + 1] = ny / nlen
            }
        }
        return normals
    }

    /**
     * 触摸 tap 权重：半径内为 1、边缘按 smoothstep 落到 0，多点叠加。
     *
     * 原版 p1 `_fd`：x 方向先乘宽高比再比半径，半径同按宽高比放大。
     */
    private fun tapSum(u: Float, v: Float, ratio: Float, p: Params): Float =
        tapSum(u, v, ratio, p.taps, p.tapRadiusScale)

    private fun tapSum(
        u: Float,
        v: Float,
        ratio: Float,
        taps: List<Tap>,
        tapRadiusScale: Float,
    ): Float {
        if (taps.isEmpty()) return 0f
        var sum = 0f
        for (t in taps) {
            val dx = (u - t.u) * ratio
            val dy = v - t.v
            val d = sqrt(dx * dx + dy * dy)
            val r = t.radius * ratio * tapRadiusScale
            if (r <= 0f) continue
            // 反向 smoothstep：中心为 1，半径处落到 0
            val k = ((d - r) / (r * 0.5f - r)).coerceIn(0f, 1f)
            sum += k * k * (3f - 2f * k) * t.strength
        }
        return sum
    }

    /** 低频波位移：边缘渐隐之前先算好，便于与焦散分开校验。 */
    fun lowWave(u: Float, v: Float, ratio: Float, time: Float, p: Params): FloatArray {
        val low = FloatArray(2)
        lowWave(u, v, ratio, time, p, low)
        return low
    }

    /** 低频波位移写入 out，避免逐像素分配。 */
    fun lowWave(u: Float, v: Float, ratio: Float, time: Float, p: Params, out: FloatArray) {
        var dirX = p.lowWaveDirX
        var dirY = p.lowWaveDirY
        val len = sqrt(dirX * dirX + dirY * dirY)
        if (len > 1e-6f) {
            dirX /= len
            dirY /= len
        } else {
            dirX = 1f
            dirY = 0f
        }
        val phase = (u * ratio * dirX + v * dirY) * LOW_WAVE_FREQ - time * LOW_WAVE_SPEED
        val s = sin(phase) * LOW_WAVE_AMP * p.waves
        out[0] = dirX * s
        out[1] = dirY * s
    }

    /** 边缘渐隐：四边 12% 内线性落到 0，避免位移在接缝处撕开。 */
    fun edgeFade(u: Float, v: Float): Float {
        val ex = smoothstep(0f, EDGE_FADE_WIDTH, min(u, 1f - u))
        val ey = smoothstep(0f, EDGE_FADE_WIDTH, min(v, 1f - v))
        return ex * ey
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x < edge0) 0f else 1f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * 效果区掩码柔化：原版掩码先按半径 0.06（UV）做高斯模糊再进合成。
     *
     * 横纵各一遍 17 抽头、σ=半径抽头数/3，边缘夹取；权重按总和归一。
     */
    fun blurMask(
        mask: ByteArray,
        width: Int,
        height: Int,
        radius: Float = MASK_BLUR_RADIUS,
    ): ByteArray {
        if (width <= 0 || height <= 0 || radius <= 0f || mask.size < width * height) return mask.copyOf()
        val n = MASK_BLUR_KERNEL_RADIUS
        val sigma = n / 3f
        val twoSigmaSq = 2f * sigma * sigma
        val weights = FloatArray(2 * n + 1) { k ->
            val d = (k - n).toFloat()
            exp(-(d * d) / twoSigmaSq)
        }
        val stepX = radius / n * width
        val stepY = radius / n * height
        val horizontal = FloatArray(width * height)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var sum = 0f
                var wsum = 0f
                for (k in 0..2 * n) {
                    val sx = (x + (k - n) * stepX).toInt().coerceIn(0, width - 1)
                    val w = weights[k]
                    sum += (mask[row + sx].toInt() and 0xFF) * w
                    wsum += w
                }
                horizontal[row + x] = sum / wsum
            }
        }
        val out = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var sum = 0f
                var wsum = 0f
                for (k in 0..2 * n) {
                    val sy = (y + (k - n) * stepY).toInt().coerceIn(0, height - 1)
                    val w = weights[k]
                    sum += horizontal[sy * width + x] * w
                    wsum += w
                }
                out[y * width + x] = (sum / wsum + 0.5f).toInt().coerceIn(0, 255).toByte()
            }
        }
        return out
    }

    /**
     * 合成整幅：按折射 UV 双线性重采样，叠加高光色。
     *
     * maskR/maskG 为空表示无掩码：不保护主体、不输出深度前景，只做整屏液态位移。
     * maskG（效果区）先按原版半径高斯柔化；maskR（深度前景）保持原样。
     */
    fun composePixels(
        source: IntArray,
        width: Int,
        height: Int,
        params: Params,
        time: Float,
        maskR: ByteArray? = null,
        maskG: ByteArray? = null,
        surfaceType: Int = 0,
        alpha: Float = 1f,
        displacement: Field? = null,
        displacementGain: Float = 1f,
    ): IntArray {
        val outPixels = IntArray(width * height)
        if (width <= 0 || height <= 0) return outPixels
        val ratio = width.toFloat() / height.toFloat()
        val hr = (params.highlightColor shr 16) and 0xFF
        val hg = (params.highlightColor shr 8) and 0xFF
        val hb = params.highlightColor and 0xFF
        val aByte = (alpha.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        val fieldOut = if (displacement != null) FloatArray(2) else null
        val lowOut = FloatArray(2)
        val effectMask = if (maskG != null) blurMask(maskG, width, height) else null
        for (y in 0 until height) {
            val v = (y + 0.5f) / height
            for (x in 0 until width) {
                val u = (x + 0.5f) / width
                val c = caustic(u, v, ratio, time, 1f, params)
                lowWave(u, v, ratio, time, params, lowOut)
                val fade = edgeFade(u, v)
                val waveWeight = if (effectMask != null) (effectMask[y * width + x].toInt() and 0xFF) / 255f else 1f
                // 原版 p2：位移按 tap 占比拆两段——非 tap 段乘效果区掩码，tap 段不受掩码限制
                val tapRatio = c[3].coerceIn(0f, 1f)
                val blend = (1f - tapRatio) * waveWeight + tapRatio
                var su = u + c[0] * blend * fade + lowOut[0] * fade * waveWeight
                var sv = v + c[1] * blend * fade + lowOut[1] * fade * waveWeight
                if (displacement != null && fieldOut != null && displacementGain != 0f) {
                    displacement.displacementAt(u, v, fieldOut)
                    su -= fieldOut[0] * displacementGain
                    sv -= fieldOut[1] * displacementGain
                }
                su = su.coerceIn(0f, 1f)
                sv = sv.coerceIn(0f, 1f)
                val rgb = sample(source, width, height, su, sv)
                val hl = c[2] * blend
                var r = ((rgb shr 16) and 0xFF) / 255f + (hr / 255f) * hl
                var g = ((rgb shr 8) and 0xFF) / 255f + (hg / 255f) * hl
                var b = (rgb and 0xFF) / 255f + (hb / 255f) * hl
                r = r.coerceIn(0f, 1f)
                g = g.coerceIn(0f, 1f)
                b = b.coerceIn(0f, 1f)
                if (surfaceType == 3) {
                    // 原版 p2：depthFgMask 取折射后 UV 处的 mask.r，而非当前像素原坐标。
                    val depth = if (maskR != null) {
                        val mx = (su * width).toInt().coerceIn(0, width - 1)
                        val my = (sv * height).toInt().coerceIn(0, height - 1)
                        (maskR[my * width + mx].toInt() and 0xFF) / 255f
                    } else {
                        0f
                    }
                    outPixels[y * width + x] = pack(
                        (r * depth * 255f).toInt(),
                        (g * depth * 255f).toInt(),
                        (b * depth * 255f).toInt(),
                        (aByte * depth).toInt(),
                    )
                } else {
                    outPixels[y * width + x] = pack((r * 255f).toInt(), (g * 255f).toInt(), (b * 255f).toInt(), aByte)
                }
            }
        }
        return outPixels
    }

    /**
     * 只按位移场重采样，不再算焦散与波：触摸逐帧复用已渲染好的液态图。
     *
     * 位移量为归一化屏幕比例；采样取反，保证正位移让画面向 +x/+y 移动（与原版顶点位移同向）。
     */
    fun warpPixels(
        source: IntArray,
        width: Int,
        height: Int,
        displacement: Field,
        gain: Float = 1f,
    ): IntArray {
        val outPixels = IntArray(width * height)
        if (width <= 0 || height <= 0) return outPixels
        val field = FloatArray(2)
        for (y in 0 until height) {
            val v = (y + 0.5f) / height
            for (x in 0 until width) {
                val u = (x + 0.5f) / width
                displacement.displacementAt(u, v, field)
                val su = (u - field[0] * gain).coerceIn(0f, 1f)
                val sv = (v - field[1] * gain).coerceIn(0f, 1f)
                outPixels[y * width + x] = sample(source, width, height, su, sv)
            }
        }
        return outPixels
    }

    /**
     * 触摸涟漪位移场（径向兜底）：量级按原版 p1 的 tap×0.1。
     *
     * 原版方向取焦散法线，逐帧应优先用 [tapFieldWithNormals]；此法线场不可用时退回径向。
     */
    fun tapField(taps: List<Tap>, ratio: Float, tapRadiusScale: Float = 1f): Field =
        Field { u, v, out ->
            var x = 0f
            var y = 0f
            for (t in taps) {
                val dx = (u - t.u) * ratio
                val dy = v - t.v
                val d = sqrt(dx * dx + dy * dy)
                val r = t.radius * ratio * tapRadiusScale
                if (r <= 0f || d <= 1e-6f) continue
                val k = ((d - r) / (r * 0.5f - r)).coerceIn(0f, 1f)
                val w = k * k * (3f - 2f * k) * t.strength
                if (w == 0f) continue
                x += dx / d * w * TAP_PUSH
                y += dy / d * w * TAP_PUSH
            }
            out[0] = x
            out[1] = y
        }

    /**
     * 触摸涟漪位移场（原版语义）：方向取焦散法线，量按 tap 权重 × 0.1。
     *
     * 原版 p1 `_ve = normalize(vec3(-_vc*2, 1))`、位移 `_ve.xy * tap * 0.1` 作为采样偏移；
     * 本方法返回的是顶点位移（[warpPixels] 内做 `u - field`），故取负号与静态合成同向。
     */
    fun tapFieldWithNormals(
        normals: FloatArray,
        width: Int,
        height: Int,
        taps: List<Tap>,
        ratio: Float,
        tapRadiusScale: Float = 1f,
    ): Field = Field { u, v, out ->
        val tap = tapSum(u, v, ratio, taps, tapRadiusScale)
        if (tap == 0f) {
            out[0] = 0f
            out[1] = 0f
        } else {
            sampleNormal(normals, width, height, u, v, out)
            val k = -tap * TAP_PUSH * edgeFade(u, v)
            out[0] *= k
            out[1] *= k
        }
    }

    /** 法线场双线性采样（两个分量交错存）。 */
    private fun sampleNormal(normals: FloatArray, width: Int, height: Int, u: Float, v: Float, out: FloatArray) {
        val fx = (u * width - 0.5f).coerceIn(0f, (width - 1).toFloat())
        val fy = (v * height - 0.5f).coerceIn(0f, (height - 1).toFloat())
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, width - 1)
        val y1 = min(y0 + 1, height - 1)
        val tx = fx - x0
        val ty = fy - y0
        val i00 = (y0 * width + x0) * 2
        val i10 = (y0 * width + x1) * 2
        val i01 = (y1 * width + x0) * 2
        val i11 = (y1 * width + x1) * 2
        out[0] = (normals[i00] * (1f - tx) + normals[i10] * tx) * (1f - ty) +
            (normals[i01] * (1f - tx) + normals[i11] * tx) * ty
        out[1] = (normals[i00 + 1] * (1f - tx) + normals[i10 + 1] * tx) * (1f - ty) +
            (normals[i01 + 1] * (1f - tx) + normals[i11 + 1] * tx) * ty
    }

    /** 原版 tap 位移系数（p1 的 0.1 倍）。 */
    const val TAP_PUSH = 0.1f

    private fun pack(r: Int, g: Int, b: Int, a: Int): Int =
        (a.coerceIn(0, 255) shl 24) or
            (r.coerceIn(0, 255) shl 16) or
            (g.coerceIn(0, 255) shl 8) or
            b.coerceIn(0, 255)

    /** 双线性采样；坐标已钳在 [0,1]。 */
    private fun sample(source: IntArray, w: Int, h: Int, u: Float, v: Float): Int {
        val fx = (u * w - 0.5f).coerceIn(0f, (w - 1).toFloat())
        val fy = (v * h - 0.5f).coerceIn(0f, (h - 1).toFloat())
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val tx = fx - x0
        val ty = fy - y0
        val c00 = source[y0 * w + x0]
        val c10 = source[y0 * w + x1]
        val c01 = source[y1 * w + x0]
        val c11 = source[y1 * w + x1]
        fun mix(a: Int, b: Int, t: Float) = a + (b - a) * t
        fun mixF(a: Float, b: Float, t: Float) = a + (b - a) * t
        val r = mixF(mix((c00 shr 16) and 0xFF, (c10 shr 16) and 0xFF, tx), mix((c01 shr 16) and 0xFF, (c11 shr 16) and 0xFF, tx), ty)
        val g = mixF(mix((c00 shr 8) and 0xFF, (c10 shr 8) and 0xFF, tx), mix((c01 shr 8) and 0xFF, (c11 shr 8) and 0xFF, tx), ty)
        val bl = mixF(mix(c00 and 0xFF, c10 and 0xFF, tx), mix(c01 and 0xFF, c11 and 0xFF, tx), ty)
        return ((c00 ushr 24) and 0xFF shl 24) or
            ((r.toInt().coerceIn(0, 255)) shl 16) or
            ((g.toInt().coerceIn(0, 255)) shl 8) or
            bl.toInt().coerceIn(0, 255)
    }

    /**
     * 折射档对应的焦散强度：取原版 `refractionGear` 四档表。
     *
     * 越界档位钳到 1..4；档位只改焦散强度，波强与高光由效果档位决定。
     */
    fun causticStrengthFor(refractionGear: Int): Float = when (refractionGear.coerceIn(1, 4)) {
        1 -> 0.05f
        2 -> 0.133f
        3 -> 0.166f
        else -> 0.2f
    }

    /** 位移强度：0 表示原图，1 为原版量级；折射档给焦散强度。 */
    fun paramsFor(strength: Float, refractionGear: Int = DEFAULT_REFRACTION_GEAR): Params {
        val s = strength.coerceIn(0f, 1f)
        return Params(
            caustic = causticStrengthFor(refractionGear) * s,
            highlights = 1.2f * s,
            waves = 0.1f * s,
        )
    }

    /** 缺省折射档：原版未配置时 `refraction=1`。 */
    const val DEFAULT_REFRACTION_GEAR = 1

    /** 折射档上下界（原版滑杆 1..4）。 */
    const val MIN_REFRACTION_GEAR = 1
    const val MAX_REFRACTION_GEAR = 4
}
