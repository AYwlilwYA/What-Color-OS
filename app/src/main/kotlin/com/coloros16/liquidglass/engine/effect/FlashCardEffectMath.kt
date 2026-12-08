package com.coloros16.liquidglass.engine.effect

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 闪卡特效的像素数学：按动态曝光调制的光斑纹理做除法提亮，再按边缘渐隐回混。
 *
 * d1 为程序化斜向彩虹光带（原版用自带彩虹贴图，贴图不随包分发，色标据原版截取）；
 * d2 效应纹理按原版 `d2_fbo.glsl` 直译（彩虹带 + 硬光混合，全程序化）；
 * d5 按原版 `o3/h` 的 121 个图案实例复刻为程序化软圆粒子（官方图案贴图不入包）。
 */
object FlashCardEffectMath {

    const val GAIN = 2.8f
    const val CONTRAST = 0.7f
    const val EXPOSURE_SQRT_BASE = 0.856f
    const val EXPOSURE_SQRT_SCALE = 0.10f
    const val EXPOSURE_LINEAR_BASE = 0.87f
    const val EXPOSURE_LINEAR_SCALE = 0.405f
    const val EDGE_FADE = 0.12f
    const val DENOM_EPS = 0.001f

    data class Params(
        val intensity: Float = 1f,
        val edgeFade: Float = EDGE_FADE,
        val dynamicExposure: Boolean = true,
    )

    /** 原版 d2 效应纹理的彩虹带角度（`d2_fbo.glsl` 的 `-20°`）。 */
    private const val D2_ANGLE_SIN = -0.34202015f
    private const val D2_ANGLE_COS = 0.93969262f

    /** 静止时的纵向相位：`0.3 + 0.5 * uRainbowMoveFactor`。 */
    private const val D2_MOVE_PHASE_Y = 0.9155f

    /** 彩虹带纵向相位随姿态中心移动的系数（`uRainbowMoveFactor`）。 */
    private const val D2_MOVE_FACTOR = 1.231f

    /** 彩虹带周期系数：`0.30 * 3.6 * uRainbowScaleFactor`。 */
    private const val D2_PERIOD_SCALE = 1.9494f

    /** 径向遮罩半径系数（`uRadiusFactor`）。 */
    private const val D2_RADIUS_FACTOR = 1.445f

    /** 遮罩亮度/对比/饱和（`uChildBCS` 实测 (0.5, 1, 1)）。 */
    private const val D2_BCS_GAIN = 0.5f
    private const val D2_BCS_CONTRAST = 1.02f
    private const val D2_BCS_SATURATION = 1.32f

    /** 原版 7 段彩虹调色板（`d2_fbo.glsl` 的 `cRB4`）。 */
    private val D2_PALETTE = floatArrayOf(
        0.686f, 0.439f, 0.741f,
        0.886f, 0.478f, 0.380f,
        0.835f, 0.769f, 0.216f,
        0.490f, 0.780f, 0.259f,
        0.302f, 0.682f, 0.655f,
        0.545f, 0.490f, 0.894f,
        0.686f, 0.439f, 0.741f,
    )

    /** 径向遮罩的分段阈值与色标。 */
    private const val D2_MASK_S1 = 0.015f
    private const val D2_MASK_S2 = 0.8f
    private const val D2_MASK_S3 = 0.9f
    private const val D2_MASK_RGB0 = 0.9f
    private const val D2_MASK_RGB1 = 0.2196f
    private const val D2_MASK_RGB2 = 0.2216f
    private const val D2_MASK_ALPHA0 = 1f
    private const val D2_MASK_ALPHA1 = 0.96f
    private const val D2_MASK_ALPHA2 = 1f

    /** 原版参数：彩虹亮度 1.04、带 alpha 0.81、合成整体压暗 0.793、对比 2.24。 */
    private const val D2_RAINBOW_GAIN = 1.04f
    private const val D2_RAINBOW_ALPHA = 0.81f
    private const val D2_OUT_GAIN = 0.793f
    private const val D2_CONTRAST = 2.24f

    /**
     * d2 效应纹理：`d2_fbo.glsl` 的 CPU 直译。
     *
     * 彩虹带与径向遮罩先做硬光混合，再按遮罩 alpha 合成、整体压暗、拉对比。
     * 中心取姿态归一值（0.5 为静止），同时决定彩虹带纵向相位与径向遮罩圆心。
     */
    internal fun d2EffectColor(
        u: Float,
        v: Float,
        width: Int,
        height: Int,
        centerX: Float = 0.5f,
        centerY: Float = 0.5f,
        out: FloatArray,
    ) {
        val w = width.coerceAtLeast(1).toFloat()
        val h = height.coerceAtLeast(1).toFloat()
        val vk = w * abs(D2_ANGLE_SIN) + h * abs(D2_ANGLE_COS)
        val phaseY = D2_MOVE_PHASE_Y + (0.5f - centerY) * D2_MOVE_FACTOR
        val pos = u * w * D2_ANGLE_SIN + (v - phaseY) * h * D2_ANGLE_COS
        val period = D2_PERIOD_SCALE * vk
        var t = pos % period
        if (t < 0f) t += period
        t = (t / period).coerceIn(0f, 0.999999f)
        val scaled = t * 6f
        val idx = floor(scaled).toInt().coerceIn(0, 5)
        val frac = scaled - idx
        val rainbow = FloatArray(3)
        for (i in 0 until 3) {
            val c0 = D2_PALETTE[idx * 3 + i]
            val c1 = D2_PALETTE[(idx + 1) * 3 + i]
            rainbow[i] = (c0 + (c1 - c0) * frac) * D2_RAINBOW_GAIN
        }

        val dx = (u - centerX) * w
        val dy = (v - centerY) * h
        val dist = sqrt(dx * dx + dy * dy)
        val radius = max(w, h) * D2_RADIUS_FACTOR
        val rv = (dist / radius).coerceIn(0f, 1f)
        val mask = FloatArray(3)
        var maskAlpha: Float
        when {
            rv <= D2_MASK_S1 -> {
                mask.fill(D2_MASK_RGB0)
                maskAlpha = D2_MASK_ALPHA0
            }
            rv <= D2_MASK_S2 -> {
                val k = (rv - D2_MASK_S1) / (D2_MASK_S2 - D2_MASK_S1)
                mask.fill(mixF(D2_MASK_RGB0, D2_MASK_RGB1, k))
                maskAlpha = mixF(D2_MASK_ALPHA0, D2_MASK_ALPHA1, k)
            }
            rv <= D2_MASK_S3 -> {
                val k = (rv - D2_MASK_S2) / (D2_MASK_S3 - D2_MASK_S2)
                mask.fill(mixF(D2_MASK_RGB1, D2_MASK_RGB2, k))
                maskAlpha = mixF(D2_MASK_ALPHA1, D2_MASK_ALPHA2, k)
            }
            else -> {
                mask.fill(D2_MASK_RGB2)
                maskAlpha = D2_MASK_ALPHA2
            }
        }
        for (i in 0 until 3) {
            val scaledMask = mask[i] * D2_BCS_GAIN
            mask[i] = ((scaledMask - 0.5f) * D2_BCS_CONTRAST + 0.5f).coerceIn(0f, 1f)
        }
        val luma = 0.2126f * mask[0] + 0.7152f * mask[1] + 0.0722f * mask[2]
        for (i in 0 until 3) {
            mask[i] = (luma + (mask[i] - luma) * D2_BCS_SATURATION).coerceIn(0f, 1f)
        }

        val compositeAlpha = maskAlpha + D2_RAINBOW_ALPHA * (1f - maskAlpha)
        for (i in 0 until 3) {
            val x = rainbow[i]
            val y = mask[i]
            val hardLight = if (y <= 0.5f) 2f * x * y else 1f - 2f * (1f - x) * (1f - y)
            val blended = maskAlpha * (1f - D2_RAINBOW_ALPHA) * y +
                maskAlpha * D2_RAINBOW_ALPHA * hardLight +
                (1f - maskAlpha) * D2_RAINBOW_ALPHA * x
            val value = (blended / compositeAlpha) * D2_OUT_GAIN
            out[i] = ((value - 0.5f) * D2_CONTRAST + 0.5f).coerceIn(0f, 1f)
        }
    }

    /** d1 原版效应贴图的彩虹色标（紫 → 蓝 → 青 → 绿 → 黄 → 橙 → 红，13 段取色）。 */
    private val D1_PALETTE = floatArrayOf(
        185f, 84f, 255f,
        132f, 104f, 255f,
        78f, 124f, 255f,
        74f, 171f, 245f,
        74f, 220f, 234f,
        87f, 255f, 209f,
        128f, 255f, 150f,
        168f, 255f, 92f,
        201f, 240f, 74f,
        229f, 219f, 74f,
        255f, 195f, 74f,
        255f, 147f, 74f,
        255f, 100f, 74f,
    )

    /** 亮带为斜向三角波：一个周期内先下行、再暗平、再上行，与原版栅格截断波形一致。 */
    private const val D1_RAMP_DOWN = 0.37f
    private const val D1_RAMP_FLAT = 0.67f
    private const val D1_PEAK = 0.62f

    /** 原版 `o3/a` 姿态→iMouse：iMouse.x=(1−0.3·soX)/2、iMouse.y=(1+0.1·soY)/2（字节码 0x1ab/0x1ae/0x1b0）。 */
    private const val D1_MOUSE_GAIN_X = 0.30f
    private const val D1_MOUSE_GAIN_Y = 0.10f

    /** 原版 `uParentRasterXY`（手机非平板），child = parent × 1.45。 */
    private const val D1_PARENT_RASTER_X = 3.096f
    private const val D1_PARENT_RASTER_Y = 6.358f
    private const val D1_CHILD_RASTER_RATIO = 1.450f

    /** 斜向三角波取一个周期的强度，x∈[0,1)。 */
    private fun d1Band(x: Float): Float = when {
        x < D1_RAMP_DOWN -> 1f - x / D1_RAMP_DOWN
        x < D1_RAMP_FLAT -> 0f
        else -> (x - D1_RAMP_FLAT) / (1f - D1_RAMP_FLAT)
    }

    private fun d1Ramp(s: Float, out: FloatArray) {
        val t = s.coerceIn(0f, 1f) * (D1_PALETTE.size / 3 - 1)
        val i0 = t.toInt().coerceIn(0, D1_PALETTE.size / 3 - 2)
        val k = t - i0
        val a = i0 * 3
        val b = a + 3
        out[0] = (D1_PALETTE[a] + (D1_PALETTE[b] - D1_PALETTE[a]) * k) / 255f
        out[1] = (D1_PALETTE[a + 1] + (D1_PALETTE[b + 1] - D1_PALETTE[a + 1]) * k) / 255f
        out[2] = (D1_PALETTE[a + 2] + (D1_PALETTE[b + 2] - D1_PALETTE[a + 2]) * k) / 255f
    }

    /**
     * 原版效应贴图：两条斜向亮带（相位沿 u+v 走两周期，三角波），颜色沿竖直方向取彩虹色标；
     * 静止档不随时间变化。
     *
     * 倾斜时（原版 `if (iMouse.z>0)`）parent 采样 `(vb+vc)`、child 采样 `(vb−vc)`，
     * 两层相位反向平移 ⇒ 亮带随姿态整体平移。单带近似取两层偏移均值作为相位平移。
     * 幅度以原版栅格相位单位给出，端到端观感待真机同角度标定。
     */
    fun effectColor(
        u: Float,
        v: Float,
        time: Float,
        out: FloatArray,
        sensorX: Float = 0f,
        sensorY: Float = 0f,
    ) {
        val band = d1Band(wrap01(u + v + d1SensorPhase(sensorX, sensorY)))
        d1Ramp(v.coerceIn(0f, 1f), out)
        val amp = D1_PEAK * band
        out[0] *= amp
        out[1] *= amp
        out[2] *= amp
    }

    /** 姿态→单带相位平移：`(vc−0.5)` 经 parent/child 两层 `(vb±vc)·rasterXY` 取均值。 */
    private fun d1SensorPhase(soX: Float, soY: Float): Float {
        val dcx = -0.5f * D1_MOUSE_GAIN_X * soX
        val dcy = -0.5f * D1_MOUSE_GAIN_Y * soY
        val parent = dcx * D1_PARENT_RASTER_X + dcy * D1_PARENT_RASTER_Y
        val child = -(dcx * D1_PARENT_RASTER_X * D1_CHILD_RASTER_RATIO +
            dcy * D1_PARENT_RASTER_Y * D1_CHILD_RASTER_RATIO)
        return 0.5f * (parent + child)
    }

    private fun wrap01(x: Float): Float {
        val m = x % 1f
        return if (m < 0f) m + 1f else m
    }

    fun composePixels(
        source: IntArray,
        width: Int,
        heightPx: Int,
        params: Params,
        time: Float = 0f,
        sensorX: Float = 0f,
        sensorY: Float = 0f,
    ): IntArray {
        val out = IntArray(width * heightPx)
        if (width <= 0 || heightPx <= 0) return out
        val strength = params.intensity.coerceIn(0f, 1f)
        val featherW = params.edgeFade.coerceIn(0f, 0.5f)
        val eff = FloatArray(3)
        for (y in 0 until heightPx) {
            val v = (y + 0.5f) / heightPx
            for (x in 0 until width) {
                val u = (x + 0.5f) / width
                val edge = min(min(u, 1f - u), min(v, 1f - v))
                val feather = if (featherW <= 0f) 1f else (edge / featherW).coerceIn(0f, 1f)
                val mixEdge = strength * feather
                val c = source[y * width + x]
                val br = ((c shr 16) and 0xFF) / 255f
                val bg = ((c shr 8) and 0xFF) / 255f
                val bb = (c and 0xFF) / 255f
                effectColor(u, v, time, eff, sensorX, sensorY)
                val vj = (br + bg + bb) / 3f
                val exposure = if (params.dynamicExposure) {
                    EXPOSURE_SQRT_BASE - EXPOSURE_SQRT_SCALE * sqrt(vj)
                } else {
                    EXPOSURE_LINEAR_BASE - EXPOSURE_LINEAR_SCALE * vj
                }
                var er = eff[0] * exposure
                var eg = eff[1] * exposure
                var eb = eff[2] * exposure
                er = ((er - 0.5f) * GAIN + 0.5f).coerceIn(0f, 1f)
                eg = ((eg - 0.5f) * GAIN + 0.5f).coerceIn(0f, 1f)
                eb = ((eb - 0.5f) * GAIN + 0.5f).coerceIn(0f, 1f)
                val lum = 0.2126f * er + 0.7152f * eg + 0.0722f * eb
                er = (lum + (er - lum) * CONTRAST).coerceIn(0f, 1f)
                eg = (lum + (eg - lum) * CONTRAST).coerceIn(0f, 1f)
                eb = (lum + (eb - lum) * CONTRAST).coerceIn(0f, 1f)
                val baseR = (br / (1f - er + DENOM_EPS)).coerceIn(0f, 1f)
                val baseG = (bg / (1f - eg + DENOM_EPS)).coerceIn(0f, 1f)
                val baseB = (bb / (1f - eb + DENOM_EPS)).coerceIn(0f, 1f)
                val rr = br + (baseR - br) * mixEdge
                val gg = bg + (baseG - bg) * mixEdge
                val b2 = bb + (baseB - bb) * mixEdge
                out[y * width + x] = pack(
                    (rr * 255f).roundToInt().coerceIn(0, 255),
                    (gg * 255f).roundToInt().coerceIn(0, 255),
                    (b2 * 255f).roundToInt().coerceIn(0, 255),
                )
            }
        }
        return out
    }

    private fun pack(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    /** 第三样式原版参数（`O3/C0414c.java` 硬编码下发）。 */
    const val D3_DENSITY = 18f
    const val D3_THICKNESS_MIN = 0.7f
    const val D3_THICKNESS_MAX = 0.87f
    const val D3_CHROMATIC = 0.02f
    const val D3_BRIGHTNESS = 2.42f
    const val D3_CONTRAST = 1f
    const val D3_SATURATION = 0.5f

    /** `d3_beam_blur.glsl` 的 9 个抽样：偏移（texel）与权重。 */
    private val D3_BLUR_TAPS = arrayOf(
        floatArrayOf(0f, 0f, 4f),
        floatArrayOf(1.5f, 0f, 2f), floatArrayOf(-1.5f, 0f, 2f),
        floatArrayOf(0f, 1.5f, 2f), floatArrayOf(0f, -1.5f, 2f),
        floatArrayOf(1.5f, 1.5f, 1f), floatArrayOf(-1.5f, 1.5f, 1f),
        floatArrayOf(1.5f, -1.5f, 1f), floatArrayOf(-1.5f, -1.5f, 1f),
    )

    data class D3Params(
        val density: Float = D3_DENSITY,
        val thicknessMin: Float = D3_THICKNESS_MIN,
        val thicknessMax: Float = D3_THICKNESS_MAX,
        val chromatic: Float = D3_CHROMATIC,
        val brightness: Float = D3_BRIGHTNESS,
        val contrast: Float = D3_CONTRAST,
        val saturation: Float = D3_SATURATION,
        val soX: Float = 0f,
        val soY: Float = 0f,
    )

    /** 第三样式：低分辨率生成光束场，模糊后按除法提亮合成。 */
    fun composeD3Pixels(
        source: IntArray,
        width: Int,
        heightPx: Int,
        params: Params,
        beamParams: D3Params = D3Params(),
    ): IntArray {
        val out = IntArray(width * heightPx)
        if (width <= 0 || heightPx <= 0) return out
        // 原版光束 FBO 为设计尺寸的一半（1080x2400 → 540x1200）。
        val bw = max(48, width / 2)
        val bh = max(48, heightPx / 2)
        val beam = generateBeam(bw, bh, width.toFloat() / heightPx, beamParams)
        val blurred = blurBeam(beam, bw, bh)
        val intensity = params.intensity.coerceIn(0f, 1f)
        for (y in 0 until heightPx) {
            val v = (y + 0.5f) / heightPx
            for (x in 0 until width) {
                val u = (x + 0.5f) / width
                val c = source[y * width + x]
                val br = ((c shr 16) and 0xFF) / 255f
                val bg = ((c shr 8) and 0xFF) / 255f
                val bb = (c and 0xFF) / 255f
                val e = sampleBeam(blurred, bw, bh, u, v)
                val lr = (br / (1f - e[0] + DENOM_EPS)).coerceIn(0f, 1f)
                val lg = (bg / (1f - e[1] + DENOM_EPS)).coerceIn(0f, 1f)
                val lb = (bb / (1f - e[2] + DENOM_EPS)).coerceIn(0f, 1f)
                out[y * width + x] = pack(
                    (mix(br, lr, intensity) * 255f).roundToInt().coerceIn(0, 255),
                    (mix(bg, lg, intensity) * 255f).roundToInt().coerceIn(0, 255),
                    (mix(bb, lb, intensity) * 255f).roundToInt().coerceIn(0, 255),
                )
            }
        }
        return out
    }

    /** 粒子 alpha 余弦频率（`o3/h` 写死 0x4096cbe4）。 */
    private const val D5_FREQ = 4.712389f

    /** 图案贴图半边像素（`o3/h` 的四边形由 256×256 图案生成）。 */
    private const val D5_TEX_HALF = 128f

    /** 覆盖度定点比例，配合 ShortArray 存储。 */
    private const val D5_COVERAGE_SCALE = 32767f

    /** 第五样式原版参数（`o3/h` 构造函数写死：121 个图案实例）。 */
    data class D5Params(
        val count: Int = 121,
        val randomFactor: Float = 0.1f,
        val scaleBase: Float = 0.366f,
        val flashAmp: Float = 0.599f,
        val baseAlphaMax: Float = 0.01f,
        val freq: Float = D5_FREQ,
        val offsetSpan: Float = 13.78f,
        val designWidth: Float = 1080f,
        val seed: Int = 0x5D5B0A5,
        val sensorX: Float = 0f,
        val sensorY: Float = 0f,
        /** 自定义图案（ARGB）；为空时用内置程序化软圆。 */
        val pattern: IntArray? = null,
        val patternWidth: Int = 0,
        val patternHeight: Int = 0,
    )

    /**
     * 第五样式：121 个图案实例（原版 `o3/h` 的粒子绘制）铺满画面，
     * 效应纹理连除两次提亮。图案用程序化软圆替代官方贴图。
     */
    fun composeD5Pixels(
        source: IntArray,
        width: Int,
        heightPx: Int,
        params: Params,
        time: Float = 0f,
        p: D5Params = D5Params(),
    ): IntArray {
        val out = IntArray(width * heightPx)
        if (width <= 0 || heightPx <= 0) return out
        val intensity = params.intensity.coerceIn(0f, 1f)
        val coverage = d5Coverage(width, heightPx, p)
        for (i in 0 until width * heightPx) {
            val c = source[i]
            val br = ((c shr 16) and 0xFF) / 255f
            val bg = ((c shr 8) and 0xFF) / 255f
            val bb = (c and 0xFF) / 255f
            val e = coverage[i] / D5_COVERAGE_SCALE
            val lr = (br / (1f - e + DENOM_EPS)).coerceIn(0f, 1f)
            val lg = (bg / (1f - e + DENOM_EPS)).coerceIn(0f, 1f)
            val lb = (bb / (1f - e + DENOM_EPS)).coerceIn(0f, 1f)
            val lr2 = (lr / (1f - e + DENOM_EPS)).coerceIn(0f, 1f)
            val lg2 = (lg / (1f - e + DENOM_EPS)).coerceIn(0f, 1f)
            val lb2 = (lb / (1f - e + DENOM_EPS)).coerceIn(0f, 1f)
            out[i] = pack(
                (mix(br, lr2, intensity) * 255f).roundToInt().coerceIn(0, 255),
                (mix(bg, lg2, intensity) * 255f).roundToInt().coerceIn(0, 255),
                (mix(bb, lb2, intensity) * 255f).roundToInt().coerceIn(0, 255),
            )
        }
        return out
    }

    /** 粒子覆盖度：逐粒子在各自外接框内做 alpha-over 累积。 */
    private fun d5Coverage(width: Int, heightPx: Int, p: D5Params): ShortArray {
        val cov = ShortArray(width * heightPx)
        if (p.count <= 0) return cov
        val scale = width / p.designWidth
        var state = p.seed.toLong() and 0xFFFFFFFFL
        fun next(): Float {
            state = (state * 1664525L + 1013904223L) and 0xFFFFFFFFL
            return (state shr 8).toFloat() / 16777216f
        }
        repeat(p.count) {
            val px = (next() * 2f - 1f) * width * 0.5f
            val py = (next() * 2f - 1f) * heightPx * 0.5f
            val instScale = (p.scaleBase + next() * p.randomFactor) * scale
            val alphaBase = next() * p.baseAlphaMax
            val alphaAmp = next() * p.flashAmp
            val offset = next() * p.offsetSpan
            val cx = cos(p.sensorX * p.freq + offset) * 0.5f + 0.5f
            val cy = cos(p.sensorY * p.freq + offset * 2.3f) * 0.5f + 0.5f
            val alpha = (alphaBase + cx * cy * alphaAmp).coerceIn(0f, 1f)
            if (alpha <= 0f) return@repeat
            val half = D5_TEX_HALF * instScale
            if (half <= 0f) return@repeat
            val centerX = width * 0.5f + px
            val centerY = heightPx * 0.5f + py
            val x0 = max(0, floor(centerX - half).toInt())
            val x1 = min(width - 1, floor(centerX + half).toInt())
            val y0 = max(0, floor(centerY - half).toInt())
            val y1 = min(heightPx - 1, floor(centerY + half).toInt())
            if (x0 > x1 || y0 > y1) return@repeat
            for (y in y0..y1) {
                val dy = (y + 0.5f - centerY) / half
                for (x in x0..x1) {
                    val dx = (x + 0.5f - centerX) / half
                    val mask = patternMaskAt(p, dx, dy)
                    if (mask <= 0f) continue
                    val idx = y * width + x
                    val prev = cov[idx] / D5_COVERAGE_SCALE.toFloat()
                    val now = 1f - (1f - prev) * (1f - alpha * mask)
                    cov[idx] = (now * D5_COVERAGE_SCALE).roundToInt().toShort()
                }
            }
        }
        return cov
    }

    /** 图案覆盖：有自定义图案按局部 UV 采样亮度×alpha，否则用内置软圆。 */
    private fun patternMaskAt(p: D5Params, dx: Float, dy: Float): Float {
        val pattern = p.pattern
        if (pattern == null || p.patternWidth <= 0 || p.patternHeight <= 0) {
            val d = sqrt(dx * dx + dy * dy)
            return 1f - smoothstep(0.62f, 0.92f, d)
        }
        val u = ((dx + 1f) * 0.5f).coerceIn(0f, 1f)
        val v = ((dy + 1f) * 0.5f).coerceIn(0f, 1f)
        val px = min(p.patternWidth - 1, (u * p.patternWidth).toInt())
        val py = min(p.patternHeight - 1, (v * p.patternHeight).toInt())
        val c = pattern[py * p.patternWidth + px]
        val a = (c ushr 24) and 0xFF
        if (a == 0) return 0f
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        val lum = (r * 299 + g * 587 + b * 114) / 1000
        return (lum * a) / (255f * 255f)
    }

    /** 光束场：极坐标多频正弦叠加，按原版 d3_beam.glsl 逐式直译。 */
    private fun generateBeam(w: Int, h: Int, aspect: Float, p: D3Params): FloatArray {
        val out = FloatArray(w * h * 3)
        val density = p.density
        // 原版 iMouse=(soX,soY) 归一到中心后放大 6/5 倍进密度场；静止档 so=0 时与原实现一致。
        val vc = p.soX.coerceIn(-1f, 1f) * 3f
        val vd = p.soY.coerceIn(-1f, 1f) * 2.5f
        for (y in 0 until h) {
            val vy = (y + 0.5f) / h
            for (x in 0 until w) {
                val vx = (x + 0.5f) / w
                var ax = vx * 2f - 1f
                val ay = (1f - vy) * 2f - 1f
                ax *= aspect
                val r = sqrt(ax * ax + ay * ay)
                val a = atan2(ay, ax)
                val vi = beamDensity(a, r, vc, vd, density, aspect, p)
                val vj = a * 0.5f + r * 0.8f + p.chromatic * 5f + vc * 0.2f
                val vp = smoothstep(0.2f, 0.35f, vi)
                val vt = smoothstep(0.05f, 0.45f, r).pow(0.75f)
                val i = (y * w + x) * 3
                for (ch in 0 until 3) {
                    val base = 0.5f + 0.5f * cos(2f * Math.PI.toFloat() * (vj + ch / 3f))
                    var v = (base + (0.6f - base) * vp * 0.9f) * vi
                    v *= vt
                    v *= p.brightness
                    v = v.coerceIn(0f, 1f).pow(1f / max(p.contrast, 0.01f))
                    out[i + ch] = v.coerceIn(0f, 0.65f)
                }
                val lum = out[i] * 0.299f + out[i + 1] * 0.587f + out[i + 2] * 0.114f
                for (ch in 0 until 3) {
                    out[i + ch] = (lum + (out[i + ch] - lum) * p.saturation).coerceIn(0f, 0.65f)
                }
            }
        }
        return out
    }

    /** 单像素光束强度：密度场与厚度带相乘。 */
    private fun beamDensity(
        a: Float,
        r: Float,
        vc: Float,
        vd: Float,
        density: Float,
        aspect: Float,
        p: D3Params,
    ): Float {
        fun rnd(k: Float): Float = (density * k).roundToInt().toFloat()
        val n07 = rnd(0.7f); val n09 = rnd(0.9f); val n10 = rnd(1.0f); val n11 = rnd(1.1f)
        val n13 = rnd(1.3f); val n213 = rnd(2.13f); val n437 = rnd(4.37f); val n851 = rnd(8.51f)
        val n16 = rnd(1.6f); val n3696 = rnd(3.696f); val n7568 = rnd(7.568f); val n14672 = rnd(14.672f)
        val vr = a * 2f
        val vs = vd * 0.3f * sin(a * n07 + vc * 0.5f) + vc * 0.15f * cos(a * n11 + 1.57f)
        val vt = vd * 0.2f * cos(a * n09 - vc * 0.3f + 2.09f) + vc * 0.1f * sin(a * n13 - 0.78f)
        val vu = smoothstep(0f, 0.4f, r)
        val vw = 0.6f * sin(vr + 0.91f) + 0.3f * sin(a * 3f + 2.37f) + 0.1f * sin(a * 6f + 4.13f)
        val vx = vc * 1.2f * vw + vd * 0.8f
        val jitterIn = sin(a * rnd(1.5f) + (vc * 0.2f + vd * 0.15f) * density * 1.5f) * 0.3f
        val vy = r * 0.5f + jitterIn + vs
        var vv = 0.5f * sin(a * n10 + vx + vy * 2.17f)
        vv += 0.25f * sin(a * n213 + vx * 2.13f - vy * 1.31f + 1.73f)
        vv += 0.125f * sin(a * n437 + vx * 4.37f + vy * 0.97f + 3.91f)
        vv += 0.0625f * (1f + vu) * sin(a * n851 + vx * 8.51f - vy * 2.63f + 5.47f)
        val vz = 0.6f * sin(vr + 1.57f) + 0.3f * sin(a * 4f + 3.14f) + 0.1f * sin(a * 7f + 5.83f)
        val vaa = -vc * 0.8f * vz - vd * 0.5f
        val vba = r * 0.8f - jitterIn * 0.6f + vt
        var vca = 0.5f * sin(a * n16 + vaa + vba * 1.83f)
        vca += 0.25f * sin(a * n3696 + vaa * 2.31f - vba * 2.17f + 2.41f)
        vca += 0.125f * sin(a * n7568 + vaa * 4.73f + vba * 1.19f + 4.67f)
        vca += 0.0625f * (1f + vu) * sin(a * n14672 + vaa * 9.17f - vba * 0.83f + 6.31f)
        val field = ((vv * 0.6f + vca * 0.4f) * 0.76190476f + 0.5f).coerceIn(0f, 1f)

        val m10 = rnd(1.0f); val m217 = rnd(2.17f); val m061 = rnd(0.61f); val m341 = rnd(3.41f)
        val m113 = rnd(1.13f); val m271 = rnd(2.71f); val m079 = rnd(0.79f)
        var t = 0.5f * sin(a * m10 + vc * 0.7f + 1.31f)
        t += 0.3f * sin(a * m217 - vd * 0.5f + 3.73f)
        t += 0.2f * sin(a * m061 + vc * 0.4f + 4.89f)
        t += 0.12f * sin(a * m341 + vc * 0.3f + 5.19f)
        t = ((t / 1.12f) * 0.5f + 0.5f).coerceIn(0f, 1f)
        t = sqrt(t)
        val aspectFix = max(aspect, 1f)
        val thick = mix(0.1f, 1.8f, t) * aspectFix
        val soft = mix(0.06f, 0.35f, t) * aspectFix
        val outer = 1f - smoothstep(thick - soft, thick, r)
        var q = 0.5f * sin(a * m113 - vc * 0.5f + 7.83f)
        q += 0.3f * sin(a * m271 + vd * 0.6f + 0.47f)
        q += 0.18f * sin(a * m079 - vc * 0.3f + 3.17f)
        q = ((q / 0.98f) * 0.5f + 0.5f).coerceIn(0f, 1f)
        q = sqrt(q)
        val band = smoothstep(0.65f, 0.85f, q)
        var inner = band * mix(0.15f, 0.7f, q) * aspectFix
        inner = min(inner, thick - 0.1f)
        inner = max(inner, 0f)
        val feather = mix(0.05f, 0.2f, band) * aspectFix
        val ring = smoothstep(inner, inner + feather, r)

        val densityField = smoothstep(p.thicknessMin - mix(0.38f, 0.16f, (r * 1.5f).coerceIn(0f, 1f)),
            p.thicknessMax + mix(0.38f, 0.16f, (r * 1.5f).coerceIn(0f, 1f)), field)
        val mask = densityField * ring * outer
        val v0 = smoothstep(0f, 0.5f, mask)
        var jitter = sin(a * rnd(2.5f) + vc * 0.8f + vd * 0.4f) * 0.5f + sin(r * 2f + jitterIn * 1.5f) * 0.5f
        jitter = jitter * 0.5f + 0.5f
        var q2 = 0.5f + 0.22f * sin(a * 2f + vc * 0.6f + 0.73f) + 0.16f * sin(a * 3f - vd * 0.4f + 2.51f)
        q2 += 0.12f * sin(a * 5f + vc * 0.3f + vd * 0.2f + 4.37f)
        q2 = mix(0.55f, 1f, q2.coerceIn(0f, 1f))
        val edgeA = smoothstep(0f, 0.25f, abs(sin(a)))
        val edgeB = smoothstep(0f, 0.25f, abs(cos(a)))
        val shade = mix(1f, mix(0.85f, 1f, jitter), v0)
        return (mask * shade).pow(1.8f) * q2 * edgeA * edgeB
    }

    /** 原版 `d3_beam_blur.glsl`：中心 4、轴向 2、对角 1，采样偏移 1.5 texel，线性过滤。 */
    internal fun blurBeam(beam: FloatArray, w: Int, h: Int): FloatArray {
        val out = FloatArray(beam.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var r = 0f
                var g = 0f
                var b = 0f
                var k = 0
                while (k < D3_BLUR_TAPS.size) {
                    val fx = (x + D3_BLUR_TAPS[k][0]).coerceIn(0f, (w - 1).toFloat())
                    val fy = (y + D3_BLUR_TAPS[k][1]).coerceIn(0f, (h - 1).toFloat())
                    val wt = D3_BLUR_TAPS[k][2]
                    val x0 = fx.toInt()
                    val y0 = fy.toInt()
                    val x1 = if (x0 + 1 < w) x0 + 1 else x0
                    val y1 = if (y0 + 1 < h) y0 + 1 else y0
                    val tx = fx - x0
                    val ty = fy - y0
                    val w00 = (1f - tx) * (1f - ty) * wt
                    val w10 = tx * (1f - ty) * wt
                    val w01 = (1f - tx) * ty * wt
                    val w11 = tx * ty * wt
                    val i00 = (y0 * w + x0) * 3
                    val i10 = (y0 * w + x1) * 3
                    val i01 = (y1 * w + x0) * 3
                    val i11 = (y1 * w + x1) * 3
                    r += beam[i00] * w00 + beam[i10] * w10 + beam[i01] * w01 + beam[i11] * w11
                    g += beam[i00 + 1] * w00 + beam[i10 + 1] * w10 + beam[i01 + 1] * w01 + beam[i11 + 1] * w11
                    b += beam[i00 + 2] * w00 + beam[i10 + 2] * w10 + beam[i01 + 2] * w01 + beam[i11 + 2] * w11
                    k++
                }
                val o = (y * w + x) * 3
                out[o] = r / 16f
                out[o + 1] = g / 16f
                out[o + 2] = b / 16f
            }
        }
        return out
    }

    private fun sampleBeam(beam: FloatArray, w: Int, h: Int, u: Float, v: Float): FloatArray {
        val fx = (u * w - 0.5f).coerceIn(0f, (w - 1).toFloat())
        val fy = (v * h - 0.5f).coerceIn(0f, (h - 1).toFloat())
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val tx = fx - x0
        val ty = fy - y0
        val out = FloatArray(3)
        for (ch in 0 until 3) {
            val c00 = beam[(y0 * w + x0) * 3 + ch]
            val c10 = beam[(y0 * w + x1) * 3 + ch]
            val c01 = beam[(y1 * w + x0) * 3 + ch]
            val c11 = beam[(y1 * w + x1) * 3 + ch]
            val top = c00 + (c10 - c00) * tx
            val bot = c01 + (c11 - c01) * tx
            out[ch] = top + (bot - top) * ty
        }
        return out
    }

    /** 第四样式原版参数（`Q3/C0454d.java` 默认档，design 1080x2400）。 */
    data class D4Params(
        val smallScale: Float = 257f,
        val smallContrast: Float = 1250f,
        val smallBright: Float = -310f,
        val threshold: Float = 0.72f,
        val softness: Float = 0.86f,
        val densityPower: Float = 48f,
        val spotSize: Float = 29f,
        val spotShape: Float = 1f,
        val spotBoost: Float = 20f,
        val highlightRoll: Float = 10.8f,
        val smallBrightScale: Float = 0.35f,
        val largeScale: Float = 167.7f,
        val largeContrast: Float = 956f,
        val largeBright: Float = -295f,
        val largeThreshold: Float = 0.85f,
        val largeSoftness: Float = 0.4f,
        val largeDensityPower: Float = 4.8f,
        val largeSpotSize: Float = 28f,
        val largeSpotShape: Float = 0.6f,
        val largeSpotBoost: Float = 12.5f,
        val largeHighlightRoll: Float = 2.5f,
        val largeLayerWeight: Float = 1.08f,
        val glitterStrength: Float = 1f,
        val glitterSpeed: Float = 3.8f,
        val glitterGrain: Float = 9.8f,
        val glitterHueJitter: Float = 0.05f,
        val apertureCenterX: Float = 0.5f,
        val apertureCenterY: Float = 0.5f,
        val apertureRadius: Float = 1f,
        val apertureSoftness: Float = 0.25f,
        val particleArea: Float = 0.2f,
        val particleGain: Float = 5.94f,
        val particleGamma: Float = 2.3f,
        val darkFloor: Float = 0.3f,
        val designWidth: Float = 1080f,
        val designHeight: Float = 2400f,
    )

    /**
     * 第四样式：两层 3D simplex 粒子场 + 闪光 + 光圈，再按除法提亮合成。
     *
     * 参数取原版运行时每帧写入的那一组，不是构建期的兜底值：兜底组光圈只到屏幕中部、
     * 大粒子层更密，实机上会显成大色块。粒子场按原版在半分辨率 FBO 生成，
     * 合成时双线性放大；无掩码按全覆盖处理。
     */
    fun composeD4Pixels(
        source: IntArray,
        width: Int,
        height: Int,
        intensity: Float,
        p: D4Params = D4Params(),
        evolution: Float = 0f,
        particleAlpha: Float = 1f,
    ): IntArray {
        val out = IntArray(width * height)
        if (width <= 0 || height <= 0) return out
        val mix = intensity.coerceIn(0f, 1f)
        val fieldW = max(1, width / 2)
        val fieldH = max(1, height / 2)
        val field = d4Field(fieldW, fieldH, p, evolution, particleAlpha)
        for (y in 0 until height) {
            val v = (y + 0.5f) / height
            for (x in 0 until width) {
                val u = (x + 0.5f) / width
                val c = source[y * width + x]
                val br = ((c shr 16) and 0xFF) / 255f
                val bg = ((c shr 8) and 0xFF) / 255f
                val bb = (c and 0xFF) / 255f
                val particle = sampleField(field, fieldW, fieldH, u, v)
                val lum = 0.299f * br + 0.587f * bg + 0.114f * bb
                val floorGain = mixF(p.darkFloor, 1f, smoothstep(0.02f, p.particleArea, lum))
                var pi = particle[0] * floorGain * particle[1]
                pi = pi.coerceAtLeast(0f).pow(max(p.particleGamma, 1f))
                pi *= p.particleGain
                val dr = br - lum
                val dg = bg - lum
                val db = bb - lum
                val dlen = sqrt(dr * dr + dg * dg + db * db)
                val nx = abs(dr) + 0.001f
                val ny = abs(dg) + 0.001f
                val nz = abs(db) + 0.001f
                val nlen = sqrt(nx * nx + ny * ny + nz * nz)
                val nr = nx / nlen * dlen
                val ng = ny / nlen * dlen
                val nb = nz / nlen * dlen
                val vnR = (br * 0.8f + nr * 0.4f).coerceIn(0f, 1f) * pi
                val vnG = (bg * 0.8f + ng * 0.4f).coerceIn(0f, 1f) * pi
                val vnB = (bb * 0.8f + nb * 0.4f).coerceIn(0f, 1f) * pi
                val oR = (br / max(1f - vnR, 0.001f)).coerceIn(0f, 1f)
                val oG = (bg / max(1f - vnG, 0.001f)).coerceIn(0f, 1f)
                val oB = (bb / max(1f - vnB, 0.001f)).coerceIn(0f, 1f)
                out[y * width + x] = pack(
                    (mixF(br, oR, mix) * 255f).roundToInt().coerceIn(0, 255),
                    (mixF(bg, oG, mix) * 255f).roundToInt().coerceIn(0, 255),
                    (mixF(bb, oB, mix) * 255f).roundToInt().coerceIn(0, 255),
                )
            }
        }
        return out
    }

    /** 粒子场：返回 red 与 alpha 两个通道，尺寸为半分辨率。 */
    private fun d4Field(
        w: Int,
        h: Int,
        p: D4Params,
        evolution: Float,
        particleAlpha: Float,
    ): FloatArray {
        val out = FloatArray(w * h * 2)
        val aspect = p.designWidth / p.designHeight
        val resMin = min(p.designWidth, p.designHeight)
        val glitterEvo = evolution * p.glitterSpeed
        val glitterStep = floor(glitterEvo * 3f) * 17.3f
        val largeEvo = evolution * 0.7f + 13.7f
        for (y in 0 until h) {
            val v = (y + 0.5f) / h
            for (x in 0 until w) {
                val u = (x + 0.5f) / w
                val pixX = u * p.designWidth
                val pixY = v * p.designHeight
                var small = d4Layer(
                    u, v, pixX, pixY, p.smallScale, p.smallContrast / 100f,
                    p.smallBright / 100f, p.densityPower, p.threshold, p.softness,
                    p.spotSize, p.spotShape, p.spotBoost, evolution, 0f, p,
                )
                val seed = hash2(pixX, pixY)
                val glintSeed = hash2(pixX + glitterStep, pixY + glitterStep)
                val grain = max(p.glitterGrain * 2f, 1f)
                val gx = pixX / grain
                val gy = pixY / grain
                val grainSeed = hash2(floor(gx) + 0.5f, floor(gy) + 0.5f)
                val ang = seed * 6.28318f
                val dirX = cos(ang)
                val dirY = sin(ang)
                val fracX = gx - floor(gx) - 0.5f
                val fracY = gy - floor(gy) - 0.5f
                val axial = 1f - smoothstep(0f, 0.45f, abs(fracX * dirX + fracY * dirY))
                val cross = 1f - smoothstep(0f, 0.45f, abs(fracX * -dirY + fracY * dirX))
                val glint = max(axial, cross) * glintSeed * (0.3f + 0.7f * grainSeed)
                small *= 1f + p.glitterStrength * glint
                small = roll(small, p.highlightRoll, 3f)
                var large = d4Layer(
                    u, v, pixX, pixY, p.largeScale, p.largeContrast / 100f,
                    p.largeBright / 100f, p.largeDensityPower, p.largeThreshold, p.largeSoftness,
                    p.largeSpotSize, p.largeSpotShape, p.largeSpotBoost, largeEvo, 97.3f, p,
                )
                large = roll(large, p.largeHighlightRoll, 4f)
                val hueR = 1f + (seed - 0.5f) * 2f * p.glitterHueJitter
                val hueG = 1f + (hash2(pixX + 37.2f, pixY + 37.2f) - 0.5f) * 2f * p.glitterHueJitter
                val hueB = 1f + (hash2(pixX + 91.7f, pixY + 91.7f) - 0.5f) * 2f * p.glitterHueJitter
                val fade = if (particleAlpha >= 1f) 1f else smoothstep(seed - 0.5f, seed + 0.5f, particleAlpha)
                val smallR = min(small * p.smallBrightScale, 3f) * hueR * fade
                val smallG = min(small * p.smallBrightScale, 3f) * hueG * fade
                val smallB = min(small * p.smallBrightScale, 3f) * hueB * fade
                val largeR = min(large * 1.2f, 4f) * hueR * fade * p.largeLayerWeight
                val largeG = min(large * 1.2f, 4f) * hueG * fade * p.largeLayerWeight
                val largeB = min(large * 1.2f, 4f) * hueB * fade * p.largeLayerWeight
                val lum = (smallR + largeR) * 0.299f + (smallG + largeG) * 0.587f + (smallB + largeB) * 0.114f
                val apX = (u - p.apertureCenterX) * (p.designWidth / resMin)
                val apY = ((1f - v) - p.apertureCenterY) * (p.designHeight / resMin)
                val apDist = sqrt(apX * apX + apY * apY) - p.apertureRadius
                val alpha = 1f - smoothstep(-p.apertureSoftness, p.apertureSoftness, apDist)
                val i = (y * w + x) * 2
                out[i] = (lum * alpha).coerceIn(0f, 1f)
                out[i + 1] = alpha.coerceIn(0f, 1f)
            }
        }
        return out
    }

    private fun d4Layer(
        u: Float,
        v: Float,
        pixX: Float,
        pixY: Float,
        scale: Float,
        contrast: Float,
        bright: Float,
        densityPower: Float,
        threshold: Float,
        softness: Float,
        spotSize: Float,
        spotShape: Float,
        spotBoost: Float,
        evolution: Float,
        seedOffset: Float,
        p: D4Params,
    ): Float {
        val aspect = p.designWidth / p.designHeight
        val nx = u * aspect * scale + 1.6f
        val ny = v * scale + 1.2f
        var value = simplex3(nx, ny, evolution)
        value = 0.5f + 0.5f * value
        value = (value - 0.5f) * contrast + 0.5f
        value += bright
        value = value.coerceAtLeast(0f)
        val v01 = value.coerceIn(0f, 1f)
        value = v01.coerceAtLeast(1e-3f).pow(densityPower)
        value *= smoothstep(threshold, threshold + softness, value)
        val seed = hash2(pixX + seedOffset, pixY + seedOffset)
        val cell = max(spotSize, 0.1f)
        val gx = u * aspect * (p.designHeight / 200f)
        val gy = v * (p.designHeight / 200f)
        val gCellX = gx / cell
        val gCellY = gy / cell
        val fracX = gCellX - floor(gCellX) - 0.5f
        val fracY = gCellY - floor(gCellY) - 0.5f
        val r = sqrt(fracX * fracX * 4f + fracY * fracY * 4f)
        val circle = 1f - smoothstep(0f, 1f, r)
        val ang = seed * 6.28318f
        val dirX = cos(ang)
        val dirY = sin(ang)
        val axial = 1f - smoothstep(0f, 0.6f, abs(fracX * dirX + fracY * dirY) * 2f)
        val cross = 1f - smoothstep(0f, 0.6f, abs(fracX * -dirY + fracY * dirX) * 2f)
        val star = max(axial, cross)
        val kernel = mixF(circle, max(circle * 0.6f, star), spotShape.coerceIn(0f, 1f))
        return value * (1f + spotBoost * kernel)
    }

    private fun roll(v: Float, amount: Float, cap: Float): Float {
        val k = amount.coerceAtLeast(0f)
        var out = v / (1f + k * v)
        out *= 1f + k
        return min(out, cap)
    }

    /** 3D simplex 噪声，按 `d4_ext.glsl` 的 `_fc` 直译。 */
    private fun simplex3(x: Float, y: Float, z: Float): Float {
        val s = (x + y + z) / 3f
        val i = floor(x + s)
        val j = floor(y + s)
        val k = floor(z + s)
        val t = (i + j + k) / 6f
        val x0 = x - i + t
        val y0 = y - j + t
        val z0 = z - k + t
        val gx = if (x0 >= y0) 1f else 0f
        val gy = if (y0 >= z0) 1f else 0f
        val gz = if (z0 >= x0) 1f else 0f
        val i1x = gx * (1f - gz)
        val i1y = gy * (1f - gx)
        val i1z = gz * (1f - gy)
        val i2x = 1f - gz * (1f - gx)
        val i2y = 1f - gx * (1f - gy)
        val i2z = 1f - gy * (1f - gz)
        val x1 = x0 - i1x + 1f / 6f
        val y1 = y0 - i1y + 1f / 6f
        val z1 = z0 - i1z + 1f / 6f
        val x2 = x0 - i2x + 2f / 6f
        val y2 = y0 - i2y + 2f / 6f
        val z2 = z0 - i2z + 2f / 6f
        val x3 = x0 - 1f + 3f / 6f
        val y3 = y0 - 1f + 3f / 6f
        val z3 = z0 - 1f + 3f / 6f
        fun corner(xx: Float, yy: Float, zz: Float, ii: Float, jj: Float, kk: Float): Float {
            val w = (0.6f - (xx * xx + yy * yy + zz * zz)).coerceAtLeast(0f)
            val w4 = w * w * w * w
            val h = hash3(ii, jj, kk)
            return (h[0] * xx + h[1] * yy + h[2] * zz) * w4
        }
        var acc = corner(x0, y0, z0, i, j, k)
        acc += corner(x1, y1, z1, i + i1x, j + i1y, k + i1z)
        acc += corner(x2, y2, z2, i + i2x, j + i2y, k + i2z)
        acc += corner(x3, y3, z3, i + 1f, j + 1f, k + 1f)
        return acc * 52f
    }

    /** `d4_ext.glsl` 的 `_fa`：三通道伪随机向量。 */
    private fun hash3(i: Float, j: Float, k: Float): FloatArray {
        var vb = 4096f * sin(i * 17f + j * 59.4f + k * 15f)
        val out = FloatArray(3)
        out[2] = frac(512f * vb)
        vb *= 0.125f
        out[0] = frac(512f * vb)
        vb *= 0.125f
        out[1] = frac(512f * vb)
        out[0] -= 0.5f
        out[1] -= 0.5f
        out[2] -= 0.5f
        return out
    }

    /** `d4_ext.glsl` 的 `_fb`：二维哈希。 */
    private fun hash2(x: Float, y: Float): Float {
        val hx = frac(x * 0.1031f)
        val hy = frac(y * 0.1031f)
        val hz = frac(x * 0.1031f)
        val d = hx * (hy + 33.33f) + hy * (hz + 33.33f) + hz * (hx + 33.33f)
        // 原版把 d 加到三分量后不再逐分量取小数，只对乘积取一次。
        return frac((hx + d + hy + d) * (hz + d))
    }

    private fun frac(x: Float): Float = x - floor(x)

    private fun sampleField(field: FloatArray, w: Int, h: Int, u: Float, v: Float): FloatArray {
        val fx = (u * w - 0.5f).coerceIn(0f, (w - 1).toFloat())
        val fy = (v * h - 0.5f).coerceIn(0f, (h - 1).toFloat())
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val tx = fx - x0
        val ty = fy - y0
        fun at(x: Int, y: Int, ch: Int): Float = field[(y * w + x) * 2 + ch]
        val out = FloatArray(2)
        for (ch in 0 until 2) {
            val top = mixF(at(x0, y0, ch), at(x1, y0, ch), tx)
            val bot = mixF(at(x0, y1, ch), at(x1, y1, ch), tx)
            out[ch] = mixF(top, bot, ty)
        }
        return out
    }

    /** 第二样式：以屏幕中心为原点的径向衰减曲线，压暗外圈后再除法提亮。 */
    fun composeD2Pixels(
        source: IntArray,
        width: Int,
        heightPx: Int,
        params: Params,
        time: Float = 0f,
        centerX: Float = 0.5f,
        centerY: Float = 0.5f,
    ): IntArray {
        val out = IntArray(width * heightPx)
        if (width <= 0 || heightPx <= 0) return out
        val cx = centerX.coerceIn(0f, 1f) * width
        val cy = centerY.coerceIn(0f, 1f) * heightPx
        val maxX = maxOf(cx, width - cx)
        val maxY = maxOf(cy, heightPx - cy)
        val maxDist = sqrt(maxX * maxX + maxY * maxY).coerceAtLeast(1e-3f)
        val intensity = params.intensity.coerceIn(0f, 1f)
        val curve = FloatArray(4)
        val eff = FloatArray(3)
        for (y in 0 until heightPx) {
            val v = (y + 0.5f) / heightPx
            for (x in 0 until width) {
                val u = (x + 0.5f) / width
                val dx = u * width - cx
                val dy = v * heightPx - cy
                val d = (sqrt(dx * dx + dy * dy) / maxDist).coerceIn(0f, 1f)
                radialCurve(d, curve)
                val c = source[y * width + x]
                val br = ((c shr 16) and 0xFF) / 255f
                val bg = ((c shr 8) and 0xFF) / 255f
                val bb = (c and 0xFF) / 255f
                val vj = curve[3] * 0.5f
                val kr = br + (curveChannel(br, curve[0]) - br) * vj
                val kg = bg + (curveChannel(bg, curve[1]) - bg) * vj
                val kb = bb + (curveChannel(bb, curve[2]) - bb) * vj
                d2EffectColor(u, v, width, heightPx, centerX, centerY, eff)
                val lr = (kr / (1f - eff[0] + DENOM_EPS)).coerceIn(0f, 1f)
                val lg = (kg / (1f - eff[1] + DENOM_EPS)).coerceIn(0f, 1f)
                val lb = (kb / (1f - eff[2] + DENOM_EPS)).coerceIn(0f, 1f)
                out[y * width + x] = pack(
                    (mix(br, lr, intensity) * 255f).roundToInt().coerceIn(0, 255),
                    (mix(bg, lg, intensity) * 255f).roundToInt().coerceIn(0, 255),
                    (mix(bb, lb, intensity) * 255f).roundToInt().coerceIn(0, 255),
                )
            }
        }
        return out
    }

    /** 径向分段曲线：内圈白、外圈灰，返回 rgb 与 alpha。 */
    internal fun radialCurve(d: Float, out: FloatArray) {
        when {
            d <= 0.1f -> {
                out[0] = 1f; out[1] = 1f; out[2] = 1f; out[3] = 1f
            }
            d <= 0.25f -> {
                val t = (d - 0.1f) / 0.15f
                out[0] = 1f; out[1] = 1f; out[2] = 1f
                out[3] = 1f + (0.6f - 1f) * t
            }
            d <= 0.9f -> {
                val t = (d - 0.25f) / 0.65f
                out[0] = 1f + (0.3f - 1f) * t
                out[1] = 1f + (0.3f - 1f) * t
                out[2] = 1f + (0.3f - 1f) * t
                out[3] = 0.6f + (1f - 0.6f) * t
            }
            else -> {
                out[0] = 0.3f; out[1] = 0.3f; out[2] = 0.3f; out[3] = 1f
            }
        }
    }

    /** 逐通道提亮/压暗曲线：t 小于半走二次压暗，大于半走开方提亮。 */
    internal fun curveChannel(v: Float, t: Float): Float =
        if (t <= 0.5f) {
            v - (1f - 2f * t) * v * (1f - v)
        } else {
            v + (2f * t - 1f) * (sqrt(v) - v)
        }

    private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun mixF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (abs(edge1 - edge0) < 1e-6f) return if (x < edge0) 0f else 1f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun paramsFor(strength: Float): Params = Params(intensity = strength.coerceIn(0f, 1f))
}
