package com.coloros16.liquidglass.engine.effect

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 法线/高度贴图的采样与着色数学，纯 JVM，预览与单测共用。
 *
 * R/G 编码法线 XY，A 编码高度；输出 AARRGGBB。
 */
object EffectTextureMath {

    /** 把归一化坐标映射到贴图像素下标。 */
    fun sampleCoord(v: Float, span: Int, wrap: TextureWrap): Int {
        if (span <= 1) return 0
        return when (wrap) {
            TextureWrap.REPEAT -> {
                val m = v % span
                (if (m < 0f) m + span else m).toInt().coerceIn(0, span - 1)
            }
            TextureWrap.STRETCH -> (v / span * (span - 1)).toInt().coerceIn(0, span - 1)
            TextureWrap.CROP_OR_STRETCH -> v.toInt().coerceIn(0, span - 1)
        }
    }

    fun normalX(argb: Int): Float = ((argb shr 16 and 0xFF) - 128) / 127f

    fun normalY(argb: Int): Float = ((argb shr 8 and 0xFF) - 128) / 127f

    /** 高度取 A 通道，按原版 `texel * 2 - 1` 解包（A=127 为 0，A=255 为 1）。 */
    fun height(argb: Int): Float = (argb ushr 24 and 0xFF) / 127.5f - 1f

    fun normalZ(nx: Float, ny: Float): Float = sqrt(max(0f, 1f - nx * nx - ny * ny))

    /** "#AARRGGBB" / "#RRGGBB" → AARRGGBB。 */
    fun parseColor(text: String): Int {
        val hex = text.removePrefix("#")
        val v = hex.toLongOrNull(16) ?: return 0
        return if (hex.length <= 6) (0xFF000000.toInt() or v.toInt()) else v.toInt()
    }

    /** 单像素着色：折射亮度 + 方向光高光。 */
    fun shadePixel(
        texel: Int,
        spec: EffectTextureSpec,
        blurred: Boolean,
    ): Int {
        val nx = normalX(texel)
        val ny = normalY(texel)
        val h = height(texel)
        val nz = normalZ(nx, ny)
        val thickness = EffectTextureCatalog.thickness(spec, blurred)
        val refractivity = EffectTextureCatalog.refractivity(spec, blurred)
        val specular = EffectTextureCatalog.specular(spec, blurred)
        val rad = Math.toRadians(spec.lightAngleDeg.toDouble())
        val lx = cos(rad).toFloat()
        val ly = sin(rad).toFloat()
        val glass = parseColor(spec.glassColor)
        val light = parseColor(spec.lightColor)
        val bend = thickness * (refractivity - 1f) * 0.06f
        val shade = 1f + bend * (nx * 0.6f + ny * 0.4f)
        val facing = max(0f, nx * lx + ny * ly)
        val half = max(0f, facing * 0.5f + nz * 0.5f)
        val h2 = half * half
        val specTerm = if (specular <= 0f || spec.lightStrength <= 0f) 0f else specular * h2 * h2 * 0.02f
        val alpha = ((glass ushr 24 and 0xFF) * (0.55f + 0.45f * h)).toInt().coerceIn(0, 255)
        val lift = (specTerm * 255f).toInt().coerceIn(0, 255)
        val r = ((glass shr 16 and 0xFF) * shade + (light shr 16 and 0xFF) * specTerm).toInt().coerceIn(0, 255)
        val g = ((glass shr 8 and 0xFF) * shade + (light shr 8 and 0xFF) * specTerm).toInt().coerceIn(0, 255)
        val b = ((glass and 0xFF) * shade + (light and 0xFF) * specTerm).toInt().coerceIn(0, 255)
        return (max(alpha, lift) shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * 折射偏移强度（像素）：按短边折算，与分辨率无关。
     *
     * 系数 = 厚度 × (折射率 − 1) × 短边 × 0.02。
     */
    fun refractStrength(spec: EffectTextureSpec, blurred: Boolean, shortSidePx: Float): Float =
        EffectTextureCatalog.thickness(spec, blurred) *
            (EffectTextureCatalog.refractivity(spec, blurred) - 1f) * shortSidePx * 0.02f

    /** 原版竖屏布局宽（非平板档，`PatternGlassUtil.a` 传 360×800）。 */
    const val LAYOUT_WIDTH = 360f

    /**
     * 原版 `calcNormalScale` 的归一化铺贴次数（未乘 uGlassScale）。
     *
     * x 按环绕模式取布局宽/贴图宽×密度；y 由目标宽高比推，随横竖屏变化。
     */
    fun normalScale(
        spec: EffectTextureSpec,
        sourceWidth: Int,
        sourceHeight: Int,
        widthPx: Int,
        heightPx: Int,
    ): FloatArray {
        if (sourceWidth <= 0 || sourceHeight <= 0) return floatArrayOf(1f, 1f)
        val nx = when (spec.wrapX) {
            TextureWrap.REPEAT -> LAYOUT_WIDTH / sourceWidth * spec.layoutScale
            TextureWrap.CROP_OR_STRETCH -> min(LAYOUT_WIDTH / sourceWidth * spec.layoutScale, 1f)
            TextureWrap.STRETCH -> 1f
        }
        val aspect = if (widthPx > 0) heightPx.toFloat() / widthPx else 1f
        val rawY = aspect * nx * sourceWidth / sourceHeight
        val ny = when (spec.wrapY) {
            TextureWrap.REPEAT -> rawY
            TextureWrap.CROP_OR_STRETCH -> min(rawY, 1f)
            TextureWrap.STRETCH -> 1f
        }
        return floatArrayOf(nx, ny)
    }

    /**
     * 按原版 `PatternShader` 的 UV 铺贴采样：`vUv * uNormalScale * uGlassScale`
     * 加居中偏移 `(0.5 - 0.5 * uGlassScale) * uNormalScale`，法线贴图恒按 REPEAT 取。
     *
     * [pixels] 为源图 AARRGGBB 行优先数组；输出每格存双线性过滤后的 texel，未着色。
     * [patternZoom] 为绘制端缩放：整张位图被放大显示时，纹理按同倍数加密，
     * 保证屏幕空间的铺贴数与静态终态一致（壁纸内容由底图自身承担，不受影响）。
     */
    fun sampleGrid(
        pixels: IntArray,
        sourceWidth: Int,
        sourceHeight: Int,
        spec: EffectTextureSpec,
        widthPx: Int,
        heightPx: Int,
        patternZoom: Float = 1f,
    ): IntArray {
        val out = IntArray(max(0, widthPx) * max(0, heightPx))
        if (out.isEmpty() || sourceWidth <= 0 || sourceHeight <= 0) return out
        val region = region(spec, sourceWidth, sourceHeight)
        val rw = region[2]
        val rh = region[3]
        val scale = normalScale(spec, rw, rh, widthPx, heightPx)
        val gs = spec.glassScale * max(0.01f, patternZoom)
        var i = 0
        for (y in 0 until heightPx) {
            val v = (y + 0.5f) / heightPx
            val cy = scale[1] * (0.5f + gs * (v - 0.5f))
            val fy = cy * rh
            for (x in 0 until widthPx) {
                val u = (x + 0.5f) / widthPx
                val cx = scale[0] * (0.5f + gs * (u - 0.5f))
                out[i++] = sampleBilinear(pixels, sourceWidth, sourceHeight, region, cx * rw, fy)
            }
        }
        return out
    }

    /** 区域内双线性取 texel：四周按区域尺寸环绕，四通道独立插值（原版 `texture()` 线性过滤）。 */
    private fun sampleBilinear(
        pixels: IntArray,
        sourceWidth: Int,
        sourceHeight: Int,
        region: IntArray,
        fx: Float,
        fy: Float,
    ): Int {
        val rw = region[2]
        val rh = region[3]
        var x0 = fx.toInt()
        var y0 = fy.toInt()
        val tx = fx - x0
        val ty = fy - y0
        x0 = ((x0 % rw) + rw) % rw
        y0 = ((y0 % rh) + rh) % rh
        val x1 = (x0 + 1) % rw
        val y1 = (y0 + 1) % rh
        val left = region[0]
        val top = region[1]
        val p00 = texelAt(pixels, sourceWidth, sourceHeight, left + x0, top + y0)
        val p10 = texelAt(pixels, sourceWidth, sourceHeight, left + x1, top + y0)
        val p01 = texelAt(pixels, sourceWidth, sourceHeight, left + x0, top + y1)
        val p11 = texelAt(pixels, sourceWidth, sourceHeight, left + x1, top + y1)
        val w00 = (1f - tx) * (1f - ty)
        val w10 = tx * (1f - ty)
        val w01 = (1f - tx) * ty
        val w11 = tx * ty
        var result = 0
        for (shift in intArrayOf(0, 8, 16, 24)) {
            val c = ((p00 ushr shift and 0xFF) * w00 + (p10 ushr shift and 0xFF) * w10 +
                (p01 ushr shift and 0xFF) * w01 + (p11 ushr shift and 0xFF) * w11 + 0.5f)
                .toInt().coerceIn(0, 255)
            result = result or (c shl shift)
        }
        return result
    }

    private fun texelAt(pixels: IntArray, width: Int, height: Int, x: Int, y: Int): Int {
        val cx = x.coerceIn(0, width - 1)
        val cy = y.coerceIn(0, height - 1)
        val idx = cy * width + cx
        return if (idx in pixels.indices) pixels[idx] else 0
    }

    /** 采样 + 逐像素着色，输出可直接建位图的 AARRGGBB 数组。 */
    fun shadeGrid(
        pixels: IntArray,
        sourceWidth: Int,
        sourceHeight: Int,
        spec: EffectTextureSpec,
        widthPx: Int,
        heightPx: Int,
        blurred: Boolean,
        patternZoom: Float = 1f,
    ): IntArray {
        val grid = sampleGrid(pixels, sourceWidth, sourceHeight, spec, widthPx, heightPx, patternZoom)
        for (i in grid.indices) grid[i] = shadePixel(grid[i], spec, blurred)
        return grid
    }

    /**
     * 按法线偏移场重采样壁纸：法线 XY 当位移，强度按短边折算。
     *
     * [wallpaper] 为壁纸 AARRGGBB 行优先数组，[grid] 为已采样贴图（就地改写为折射结果）。
     * 目标尺寸或壁纸尺寸非正时原样返回，不抛。
     */
    fun refractGrid(
        wallpaper: IntArray,
        wallpaperWidth: Int,
        wallpaperHeight: Int,
        grid: IntArray,
        spec: EffectTextureSpec,
        widthPx: Int,
        heightPx: Int,
        blurred: Boolean,
    ): IntArray {
        if (widthPx <= 0 || heightPx <= 0) return grid
        if (wallpaperWidth <= 0 || wallpaperHeight <= 0) return grid
        if (grid.size < widthPx * heightPx) return grid
        val strength = refractStrength(spec, blurred, minOf(widthPx, heightPx).toFloat())
        var i = 0
        for (y in 0 until heightPx) {
            val v = y.toFloat() / heightPx
            val wy = (v * wallpaperHeight).toInt().coerceIn(0, wallpaperHeight - 1)
            for (x in 0 until widthPx) {
                val u = x.toFloat() / widthPx
                val px = grid[i]
                val ox = (u * wallpaperWidth + normalX(px) * strength)
                    .toInt().coerceIn(0, wallpaperWidth - 1)
                val oy = (wy + normalY(px) * strength)
                    .toInt().coerceIn(0, wallpaperHeight - 1)
                val idx = oy * wallpaperWidth + ox
                grid[i] = if (idx in wallpaper.indices) wallpaper[idx] else 0
                i++
            }
        }
        return grid
    }

    /**
     * 原版玻璃合成：法线贴图 RGB 当法线（B 为 z）、A 当高度，
     * 真折射采样壁纸后按「高光 + 折射色 × (1−玻璃alpha) + 玻璃色 × alpha」混合。
     *
     * [wallpaper] 壁纸 AARRGGBB；[grid] 已采样的法线 texel；结果就地写回 [grid]。
     * 折射全反射（k<0）时按原版置黑且视为透明，只留高光与玻璃色。
     */
    fun composeGrid(
        wallpaper: IntArray,
        wallpaperWidth: Int,
        wallpaperHeight: Int,
        grid: IntArray,
        spec: EffectTextureSpec,
        widthPx: Int,
        heightPx: Int,
        blurred: Boolean,
    ): IntArray {
        if (widthPx <= 0 || heightPx <= 0 || grid.size < widthPx * heightPx) return grid
        if (wallpaperWidth <= 0 || wallpaperHeight <= 0) return grid
        val thickness = EffectTextureCatalog.thickness(spec, blurred)
        val refractivity = EffectTextureCatalog.refractivity(spec, blurred)
        val specular = EffectTextureCatalog.specular(spec, blurred)
        val light = parseColor(spec.lightColor)
        val glass = parseColor(spec.glassColor)
        val glassA = (glass ushr 24 and 0xFF) / 255f
        val glassR = glass shr 16 and 0xFF
        val glassG = glass shr 8 and 0xFF
        val glassB = glass and 0xFF
        val rad = Math.toRadians(spec.lightAngleDeg.toDouble())
        val lx = sin(rad).toFloat()
        val lz = -cos(rad).toFloat()
        val bvx = -lx / sqrt(2f + 2f * -lz)
        val bvz = -(-1f + lz) / sqrt(2f + 2f * -lz)
        val lightStr = spec.lightStrength
        var i = 0
        for (y in 0 until heightPx) {
            val v = (y + 0.5f) / heightPx
            for (x in 0 until widthPx) {
                val u = (x + 0.5f) / widthPx
                val texel = grid[i]
                var nx = (texel shr 16 and 0xFF) / 127.5f - 1f
                var ny = (texel shr 8 and 0xFF) / 127.5f - 1f
                var nz = (texel and 0xFF) / 127.5f - 1f
                if (abs((texel shr 16 and 0xFF) - 127.5f) < 0.51f) nx = 0f
                if (abs((texel shr 8 and 0xFF) - 127.5f) < 0.51f) ny = 0f
                val nlen = sqrt(nx * nx + ny * ny + nz * nz)
                if (nlen > 1e-6f) {
                    nx /= nlen
                    ny /= nlen
                    nz /= nlen
                } else {
                    nx = 0f
                    ny = 0f
                    nz = 1f
                }

                val cosI = -nz
                val k = 1f - refractivity * refractivity * (1f - cosI * cosI)
                var refrA = 0f
                var refrR = 0
                var refrG = 0
                var refrB = 0
                if (k >= 0f) {
                    val eta = refractivity
                    val sq = sqrt(k)
                    var rx = eta * 0f - (eta * cosI + sq) * nx
                    var ry = eta * 0f - (eta * cosI + sq) * ny
                    var rz = eta * -1f - (eta * cosI + sq) * nz
                    val rlen = sqrt(rx * rx + ry * ry + rz * rz)
                    if (rlen > 1e-6f) {
                        rx /= rlen
                        ry /= rlen
                        rz /= rlen
                        val height = (texel ushr 24 and 0xFF) / 127.5f - 1f
                        val total = height + thickness
                        val du = -rx * total
                        val dv = -ry * total
                        val su = (u + du).coerceIn(0f, 1f)
                        val sv = (v + dv).coerceIn(0f, 1f)
                        val sx = (su * wallpaperWidth).toInt().coerceIn(0, wallpaperWidth - 1)
                        val sy = (sv * wallpaperHeight).toInt().coerceIn(0, wallpaperHeight - 1)
                        val wp = wallpaper[sy * wallpaperWidth + sx]
                        refrA = ((wp ushr 24) and 0xFF) / 255f
                        refrR = wp shr 16 and 0xFF
                        refrG = wp shr 8 and 0xFF
                        refrB = wp and 0xFF
                    }
                }

                val dotLN = lx * nx + lz * nz
                val rfx = lx - 2f * dotLN * nx
                val rfz = lz - 2f * dotLN * nz
                val sw = (bvx * rfx + bvz * rfz).coerceAtLeast(0f)
                val rate = if (specular <= 0f || sw <= 0f) 0f else Math.pow(sw.toDouble(), specular.toDouble()).toFloat()
                val hiScale = rate * lightStr
                val hiR = ((light shr 16 and 0xFF) * hiScale).toInt().coerceIn(0, 255)
                val hiG = ((light shr 8 and 0xFF) * hiScale).toInt().coerceIn(0, 255)
                val hiB = ((light and 0xFF) * hiScale).toInt().coerceIn(0, 255)

                val alpha = refrA + glassA - refrA * glassA
                val r: Int
                val g: Int
                val b: Int
                if (alpha <= 0f) {
                    r = hiR
                    g = hiG
                    b = hiB
                } else {
                    val rr = (refrR * refrA * (1f - glassA) + glassR * glassA) / alpha
                    val rg = (refrG * refrA * (1f - glassA) + glassG * glassA) / alpha
                    val rb = (refrB * refrA * (1f - glassA) + glassB * glassA) / alpha
                    r = (hiR + rr).toInt().coerceIn(0, 255)
                    g = (hiG + rg).toInt().coerceIn(0, 255)
                    b = (hiB + rb).toInt().coerceIn(0, 255)
                }
                grid[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                i++
            }
        }
        return grid
    }

    /** 浮雕明暗：法线对光向的投影当亮度，高度当不透明度，输出灰度 AARRGGBB（就地改写）。 */
    fun reliefGrid(
        pixels: IntArray,
        sourceWidth: Int,
        sourceHeight: Int,
        spec: EffectTextureSpec,
        widthPx: Int,
        heightPx: Int,
        oversample: Int = RELIEF_OVERSAMPLE,
    ): IntArray {
        val factor = if (oversample < 1) 1 else oversample
        val grid = sampleGrid(pixels, sourceWidth, sourceHeight, spec, widthPx * factor, heightPx * factor)
        if (grid.isEmpty()) return grid
        val rad = Math.toRadians(spec.lightAngleDeg.toDouble())
        val lx = cos(rad).toFloat()
        val ly = sin(rad).toFloat()
        val gain = 2.2f + spec.thickness * 0.8f
        for (i in grid.indices) {
            val px = grid[i]
            val facing = normalX(px) * lx + normalY(px) * ly
            val lum = (128f + facing * gain * 127f).toInt().coerceIn(0, 255)
            val alpha = (150f + height(px) * 90f).toInt().coerceIn(0, 255)
            grid[i] = (alpha shl 24) or (lum shl 16) or (lum shl 8) or lum
        }
        return grid
    }

    /** 浮雕层的超采样倍率。 */
    const val RELIEF_OVERSAMPLE = 4

    /** 采样区域的左上与宽高。 */
    fun region(spec: EffectTextureSpec, sourceWidth: Int, sourceHeight: Int): IntArray {
        val left = if (spec.hasRegion) spec.region[0] else 0
        val top = if (spec.hasRegion) spec.region[1] else 0
        val right = if (spec.hasRegion) spec.region[2] else sourceWidth
        val bottom = if (spec.hasRegion) spec.region[3] else sourceHeight
        return intArrayOf(left, top, max(1, right - left), max(1, bottom - top))
    }

    /** 移轴景深：相对高度处的模糊权重，0=清晰、1=最模糊。 */
    fun tiltShiftWeight(yFraction: Float, layoutHeightPx: Float): Float {
        if (layoutHeightPx <= 0f) return 0f
        val band = TiltShiftSpec.bandHeightPx(layoutHeightPx)
        val center = TiltShiftSpec.bandCenterPx(layoutHeightPx)
        val feather = max(1f, TiltShiftSpec.featherPx(layoutHeightPx))
        val dist = abs(yFraction * layoutHeightPx - center)
        val half = band / 2f
        if (dist <= half) return 0f
        return ((dist - half) / feather).coerceIn(0f, 1f)
    }

    /** 移轴清晰带上下边界（相对高度）。 */
    fun tiltShiftBand(layoutHeightPx: Float): FloatArray {
        if (layoutHeightPx <= 0f) return floatArrayOf(0f, 0f)
        val band = TiltShiftSpec.bandHeightPx(layoutHeightPx)
        val center = TiltShiftSpec.bandCenterPx(layoutHeightPx)
        return floatArrayOf(
            max(0f, (center - band / 2f) / layoutHeightPx),
            minOf(1f, (center + band / 2f) / layoutHeightPx),
        )
    }
}
