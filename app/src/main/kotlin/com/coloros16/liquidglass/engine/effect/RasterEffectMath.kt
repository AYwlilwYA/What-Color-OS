package com.coloros16.liquidglass.engine.effect

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 光栅特效的像素数学：竖条纹高度场 → 法线折射 + 三通道色散 + 阴影带。
 *
 * 高度场按原版栅格贴图的 15 texel 周期剖面采样（1080 设计宽下 15px 周期），纯 JVM，预览与 hook 共用。
 */
object RasterEffectMath {

    /**
     * 一屏内的脊周期数：原版 `u_RasterTextureSize.x = 1080/(15*1.0)`，
     * 贴图坐标取 `v_texCoord.x * 72` ⇒ 不论渲染分辨率多少，一屏恒 72 个周期。
     */
    const val RIDGE_PERIOD_COUNT = 72f

    /** 原版设计宽：法线中央差分是设计坐标的 1px（`offset = 1/u_TextureSize`）。 */
    const val DESIGN_WIDTH_PX = 1080f

    /**
     * 单周期高度剖面：原版 `d1_15x15.png` 的一行灰度（12 行逐行一致）。
     *
     * 原版是 15 texel 的灰度贴图，`u_RasterTextureSize.x = 72` ⇒ 一周期正好 15 个设计像素，
     * 1 texel = 1 设计像素；shader 的 `textureR` 用 REPEAT + 线性采样，
     * 在像素中心处恰落在 texel 中心 ⇒ 高度就是这 15 个值的阶梯，法线是其 ±1 texel 中心差分。
     * 用余弦拟合会抹平这个阶梯（阴影与位移剖面都不同），故直接按实测剖面取值。
     */
    private val RIDGE_PROFILE = intArrayOf(31, 56, 88, 123, 152, 170, 170, 153, 125, 91, 58, 32, 16, 11, 16)

    /** 高度场最大值（归一后 0.6706），仅用于文档与测试口径。 */
    const val RIDGE_MAX = 171f / 255f

    /** 原版 `raster/bean/Draw1Configure` 缺省值：主题包未写这些字段时就是它们生效。 */
    const val VENDOR_BUMP_SCALE = 3.0f
    const val VENDOR_REFRACTION_SCALE = 0.04f
    const val VENDOR_DISPERSION_FACTOR = 0.03f
    const val VENDOR_SHADOW_STRENGTH = 0.03f
    const val VENDOR_TRANS_WIDTH = 0.8f
    const val VENDOR_ALPHA_TRANS_WIDTH = 0.4f
    const val VENDOR_MASK_TRANS_WIDTH = 0.8f

    const val DISPERSION_WEIGHT_R0 = 0.9f
    const val DISPERSION_WEIGHT_R1 = 0.08f
    const val DISPERSION_WEIGHT_R2 = 0.02f
    const val DISPERSION_STEP = 0.2f
    const val DISPERSION_CURVATURE = 0.16f
    const val DISPERSION_GAIN = 208.333f

    /** 参数：位移与色散随强度缩放，几何系数与原版 shader 同量纲。 */
    data class Params(
        val bumpScale: Float = VENDOR_BUMP_SCALE,
        val refractionScale: Float = VENDOR_REFRACTION_SCALE,
        val dispersionFactor: Float = VENDOR_DISPERSION_FACTOR,
        val shadowStrength: Float = VENDOR_SHADOW_STRENGTH,
        val transWidth: Float = VENDOR_TRANS_WIDTH,
        val alphaTransWidth: Float = VENDOR_ALPHA_TRANS_WIDTH,
        val maskTransWidth: Float = VENDOR_MASK_TRANS_WIDTH,
        val direction: Float = 0f,
    )

    /**
     * 高度场：按原版剖面做 REPEAT + 线性采样，等价于 shader 的 `texture2D(tex, u*72)`。
     *
     * 贴图坐标 `s = u*72*15 - 0.5` 是 texel 空间的采样位置（-0.5 把 texel 中心对齐到整数），
     * 取 floor 与下一 texel 线性插值；整数位置即原版像素中心处的精确灰度。
     */
    fun height(u: Float): Float {
        val t = u * RIDGE_PERIOD_COUNT
        val f = t - floor(t)
        val s = f * RIDGE_PROFILE.size - 0.5f
        val i = floor(s).toInt()
        val frac = s - i
        val a = RIDGE_PROFILE[Math.floorMod(i, RIDGE_PROFILE.size)]
        val b = RIDGE_PROFILE[Math.floorMod(i + 1, RIDGE_PROFILE.size)]
        return (a + (b - a) * frac) / 255f
    }

    /** 水平法线：中央差分（设计坐标 1px），纵向恒为零（条纹不随 v 变）。 */
    fun normalX(u: Float, bump: Float): Float {
        val du = 1f / DESIGN_WIDTH_PX
        val dx = (height(u + du) - height(u - du)) * 0.5f
        val nx = dx * bump
        val len = sqrt(nx * nx + 1f)
        return nx / len
    }

    /** 遮罩带：以 progress 为中心的平滑窗口，中心 1、带外 0。 */
    fun band(u: Float, progress: Float, transWidth: Float, edge: Float): Float {
        val center = progress * (1f + transWidth * 2f) - transWidth
        val t = 1f - (abs(u - center) / edge.coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * 合成整幅：A/B 双图按进度沿 x 滑入混合，光栅带随进度推进，带内做折射、色散与阴影。
     *
     * [progressM] 为光栅带中心，[progressA] 为 A/B 混合边界，[direction] 非零翻转 x；
     * [alpha] 是图层不透明度，原版把 `u_Alpha` 乘进 `pMask` ⇒ 它同时缩放折射/色散/阴影；
     * [sourceB] 为空时两张图相同（只剩光栅带效果）。
     */
    fun composePixels(
        source: IntArray,
        width: Int,
        heightPx: Int,
        params: Params,
        progressM: Float,
        alpha: Float = 1f,
        sourceB: IntArray? = null,
        progressA: Float = progressM,
        direction: Float = 0f,
        lowQuality: Boolean = false,
    ): IntArray {
        val out = IntArray(width * heightPx)
        if (width <= 0 || heightPx <= 0) return out
        val bImg = sourceB ?: source
        val sameImage = bImg === source
        val layerAlpha = alpha.coerceIn(0f, 1f)
        val aByte = (layerAlpha * 255f).toInt().coerceIn(0, 255)
        val pm = progressM.coerceIn(0f, 1f)
        val pa = progressA.coerceIn(0f, 1f) * (1f + params.transWidth * 2f) - params.transWidth
        val flip = direction >= 0.5f
        val colU2 = FloatArray(width)
        val colDu = FloatArray(width)
        val colShadow = IntArray(width)
        val colMix = FloatArray(width)
        val colFlat = BooleanArray(width)
        val px = 1f / width.coerceAtLeast(1)
        for (x in 0 until width) {
            val u = (x + 0.5f) * px
            val mask = band(u, pm, params.transWidth, params.maskTransWidth) * layerAlpha
            val shift = normalX(u, params.bumpScale) * params.refractionScale * mask
            val du = shift * params.dispersionFactor * DISPERSION_CURVATURE * mask * DISPERSION_GAIN
            colU2[x] = (u + shift).coerceIn(0f, 1f)
            colDu[x] = du
            colShadow[x] = (height(u) * mask * params.shadowStrength * 255f).roundToInt()
            val xc = if (flip) 1f - u else u
            colMix[x] = smoothstep(pa - params.alphaTransWidth, pa + params.alphaTransWidth, xc)
            colFlat[x] = abs(shift) < px * 0.5f && abs(du) < px * 0.5f
        }
        val ca = FloatArray(3)
        val cb = FloatArray(3)
        for (y in 0 until heightPx) {
            val v = (y + 0.5f) / heightPx
            val row = y * width
            for (x in 0 until width) {
                val u2 = colU2[x]
                val mixFactor = colMix[x]
                val shadow = colShadow[x]
                if (colFlat[x] || lowQuality) {
                    val c0 = sample(source, width, heightPx, u2, v)
                    val c1 = if (sameImage) c0 else sample(bImg, width, heightPx, u2, v)
                    val r = ((c1 shr 16) and 0xFF) + ((((c0 shr 16) and 0xFF) - ((c1 shr 16) and 0xFF)) * mixFactor)
                    val g = ((c1 shr 8) and 0xFF) + ((((c0 shr 8) and 0xFF) - ((c1 shr 8) and 0xFF)) * mixFactor)
                    val b = (c1 and 0xFF) + (((c0 and 0xFF) - (c1 and 0xFF)) * mixFactor)
                    out[row + x] = pack(
                        (r - shadow).roundToInt(),
                        (g - shadow).roundToInt(),
                        (b - shadow).roundToInt(),
                        aByte,
                    )
                } else {
                    disperse(source, width, heightPx, u2, v, colDu[x], ca)
                    disperse(bImg, width, heightPx, u2, v, colDu[x], cb)
                    out[row + x] = pack(
                        (cb[0] + (ca[0] - cb[0]) * mixFactor - shadow).roundToInt(),
                        (cb[1] + (ca[1] - cb[1]) * mixFactor - shadow).roundToInt(),
                        (cb[2] + (ca[2] - cb[2]) * mixFactor - shadow).roundToInt(),
                        aByte,
                    )
                }
            }
        }
        return out
    }

    /** 三次偏移采样的三通道色散，结果写入 [out]。 */
    private fun disperse(
        a: IntArray,
        w: Int,
        h: Int,
        u: Float,
        v: Float,
        du: Float,
        out: FloatArray,
    ) {
        val c0 = sample(a, w, h, u, v)
        val c1 = sample(a, w, h, u + du * DISPERSION_STEP, v)
        val c2 = sample(a, w, h, u + du * DISPERSION_STEP * 2f, v)
        out[0] = ((c0 shr 16) and 0xFF) * DISPERSION_WEIGHT_R0 +
            ((c1 shr 16) and 0xFF) * DISPERSION_WEIGHT_R1 +
            ((c2 shr 16) and 0xFF) * DISPERSION_WEIGHT_R2
        out[1] = ((c0 shr 8) and 0xFF) * 0.1f +
            ((c1 shr 8) and 0xFF) * 0.8f +
            ((c2 shr 8) and 0xFF) * 0.1f
        out[2] = (c0 and 0xFF) * DISPERSION_WEIGHT_R2 +
            (c1 and 0xFF) * DISPERSION_WEIGHT_R1 +
            (c2 and 0xFF) * DISPERSION_WEIGHT_R0
    }

    private fun sample(a: IntArray, w: Int, h: Int, u: Float, v: Float): Int {
        val fx = (u * w - 0.5f).coerceIn(0f, (w - 1).toFloat())
        val fy = (v * h - 0.5f).coerceIn(0f, (h - 1).toFloat())
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val tx = fx - x0
        val ty = fy - y0
        val c00 = a[y0 * w + x0]
        val c10 = a[y0 * w + x1]
        val c01 = a[y1 * w + x0]
        val c11 = a[y1 * w + x1]
        fun ch(c: Int, s: Int) = (c shr s) and 0xFF
        fun lerp(p: Int, q: Int, t: Float) = p + (q - p) * t
        fun lerpF(p: Float, q: Float, t: Float) = p + (q - p) * t
        val r = lerpF(lerp(ch(c00, 16), ch(c10, 16), tx), lerp(ch(c01, 16), ch(c11, 16), tx), ty)
        val g = lerpF(lerp(ch(c00, 8), ch(c10, 8), tx), lerp(ch(c01, 8), ch(c11, 8), tx), ty)
        val bl = lerpF(lerp(ch(c00, 0), ch(c10, 0), tx), lerp(ch(c01, 0), ch(c11, 0), tx), ty)
        return (r.toInt().coerceIn(0, 255) shl 16) or
            (g.toInt().coerceIn(0, 255) shl 8) or
            bl.toInt().coerceIn(0, 255)
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (abs(edge1 - edge0) < 1e-6f) return if (x < edge0) 0f else 1f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun pack(r: Int, g: Int, b: Int, a: Int): Int =
        (a.coerceIn(0, 255) shl 24) or
            (r.coerceIn(0, 255) shl 16) or
            (g.coerceIn(0, 255) shl 8) or
            b.coerceIn(0, 255)

    /**
     * 派生第二图：轻微提亮偏暖，模拟同景不同时段。
     *
     * 原版 A/B 是主题包内两张实拍图；素材不可复用时用色调变体代替，差异保持轻微。
     */
    fun toneVariant(source: IntArray, width: Int, heightPx: Int): IntArray {
        if (width <= 0 || heightPx <= 0) return IntArray(0)
        val out = IntArray(source.size)
        for (i in source.indices) {
            val c = source[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val rr = (r * 1.06f + 8f).toInt().coerceIn(0, 255)
            val gg = (g * 1.05f + 3f).toInt().coerceIn(0, 255)
            val bb = (b * 1.02f - 4f).toInt().coerceIn(0, 255)
            out[i] = (c and 0xFF000000.toInt()) or (rr shl 16) or (gg shl 8) or bb
        }
        return out
    }

    /**
     * 强度：0 为原图，1 为原版 `Draw1Configure` 缺省量级。
     *
     * 只有「效果量」三项随强度缩放；过渡带宽度是几何，不随强度变。
     */
    fun paramsFor(strength: Float): Params {
        val s = strength.coerceIn(0f, 1f)
        return Params(
            refractionScale = VENDOR_REFRACTION_SCALE * s,
            dispersionFactor = VENDOR_DISPERSION_FACTOR * s,
            shadowStrength = VENDOR_SHADOW_STRENGTH * s,
        )
    }
}
