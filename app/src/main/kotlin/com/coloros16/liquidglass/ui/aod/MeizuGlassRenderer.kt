package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import com.coloros16.liquidglass.engine.effect.EffectCatalog

/**
 * 魅族锁屏玻璃效果（长虹/波浪/雾花）：按官方 glass shader 做条纹/波浪/磨砂折射。
 *
 * 长虹=直线条纹水平折射，波浪=正弦波浪双向折射，雾花=灰度梯度磨砂折射；
 * 遮罩把效果约束在屏幕中部带状区域，边缘原样露出壁纸。
 */
object MeizuGlassRenderer {

    const val RAINBOW = 0
    const val WAVE = 1
    const val FOG = 2

    fun kindOf(effectId: String?): Int? = when (effectId) {
        EffectCatalog.LOCK_WP_RAINBOW -> RAINBOW
        EffectCatalog.LOCK_WP_WAVE -> WAVE
        EffectCatalog.LOCK_WP_FOG -> FOG
        else -> null
    }

    /**
     * 官方 `glassState` 六槽原序：取景缩放 / 线宽 / 线距 / 遮罩阈值 / 横向偏移 / 纵向偏移。
     *
     * AOD 档取景缩放 0.87（原版 `glassState(0)` 槽 0）——息屏壁纸按 0.87 居中缩放采样；
     * 遮罩阈值取 1（槽 3）⇒ `mask > 1` 恒假，整屏原样输出，折射不可见是原版真值。
     */
    fun params(kind: Int, aod: Boolean = false): FloatArray = when {
        aod -> {
            val width = if (kind == WAVE) 0.072f else 0.076f
            floatArrayOf(0.87f, width, width, 1f, 0f, 0f)
        }
        kind == WAVE -> floatArrayOf(1f, 0.05f, 0.05f, 0f, 0.03f, 0.007f)
        else -> floatArrayOf(1f, 0.04f, 0.04f, 0f, 0.03f, 0f)
    }

    private const val FOG_GRAY_W = 768
    private const val FOG_GRAY_H = 1365
    private const val FOG_MASK_SIZE = 1024

    private val fogLock = Any()
    private var fogGrayCache: Bitmap? = null
    private var fogMaskCache: Bitmap? = null

    /**
     * 雾花位移场与遮罩纹理，首次调用生成后复用。
     *
     * 位移场是多倍频平滑噪声叠加细颗粒，遮罩是白噪声逐像素门控；
     * 两者都不依赖素材文件，尺寸固定，供预览与 hook 共用。
     */
    fun fogTextures(): Pair<Bitmap, Bitmap>? = synchronized(fogLock) {
        val cachedGray = fogGrayCache
        val cachedMask = fogMaskCache
        if (cachedGray != null && !cachedGray.isRecycled && cachedMask != null && !cachedMask.isRecycled) {
            return cachedGray to cachedMask
        }
        val gray = runCatching { generateFogGray(FOG_GRAY_W, FOG_GRAY_H) }.getOrNull() ?: return null
        val mask = runCatching { generateFogMask(FOG_MASK_SIZE) }.getOrNull()
        if (mask == null) {
            gray.recycle()
            return null
        }
        fogGrayCache = gray
        fogMaskCache = mask
        gray to mask
    }

    private fun smooth(t: Float): Float = t * t * (3f - 2f * t)

    private fun generateFogGray(w: Int, h: Int): Bitmap {
        val random = java.util.Random(0x5EEDF0L)
        val field = FloatArray(w * h)
        var amplitude = 1f
        var total = 0f
        var cols = 14
        var rows = 25
        repeat(5) {
            val lattice = FloatArray((cols + 1) * (rows + 1)) { random.nextFloat() }
            for (y in 0 until h) {
                val gy = y.toFloat() / h * rows
                val y0 = gy.toInt().coerceIn(0, rows - 1)
                val ty = smooth(gy - y0)
                val row0 = y0 * (cols + 1)
                val row1 = row0 + cols + 1
                val base = y * w
                for (x in 0 until w) {
                    val gx = x.toFloat() / w * cols
                    val x0 = gx.toInt().coerceIn(0, cols - 1)
                    val tx = smooth(gx - x0)
                    val v0 = lattice[row0 + x0] + (lattice[row0 + x0 + 1] - lattice[row0 + x0]) * tx
                    val v1 = lattice[row1 + x0] + (lattice[row1 + x0 + 1] - lattice[row1 + x0]) * tx
                    field[base + x] += (v0 + (v1 - v0) * ty) * amplitude
                }
            }
            total += amplitude
            amplitude *= 0.5f
            cols *= 2
            rows *= 2
        }
        val pixels = IntArray(w * h)
        for (i in pixels.indices) {
            val cloud = field[i] / total
            val grain = random.nextFloat() - 0.5f
            val v = (0.36f + cloud * 0.28f + grain * 0.30f).coerceIn(0f, 1f)
            val level = (v * 255f).toInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (level shl 16) or (level shl 8) or level
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    private fun generateFogMask(size: Int): Bitmap {
        val random = java.util.Random(0xA11CE5L)
        val pixels = IntArray(size * size)
        for (i in pixels.indices) {
            val level = random.nextInt(256)
            pixels[i] = (0xFF shl 24) or (level shl 16) or (level shl 8) or level
        }
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, size, 0, 0, size, size)
        }
    }

    private val renderLock = Any()

    /** 程序与画笔每次渲染各自新建：uniform 是着色器实例状态，共用一份会被并发渲染互相覆盖。 */
    private fun newProgram(): RuntimeShader? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(SHADER) }.getOrNull()
        } else {
            null
        }

    /**
     * 把壁纸按玻璃效果折射后铺满整屏。
     * [kind] 取 [RAINBOW]/[WAVE]/[FOG]；[intensity] 0–1 控制折射强度；
     * [fogGray]/[fogMask] 仅雾花用（灰度图与遮罩图，缺省回退程序化磨砂）。
     */
    fun render(
        wallpaper: Bitmap,
        kind: Int,
        widthPx: Int,
        heightPx: Int,
        intensity: Float,
        fogGray: Bitmap? = null,
        fogMask: Bitmap? = null,
        aod: Boolean = false,
    ): Bitmap? {
        val shader = newProgram() ?: return null
        if (widthPx <= 0 || heightPx <= 0) return null
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val wallShader = BitmapShader(wallpaper, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val strength = intensity.coerceIn(0f, 1f)
        val p = params(kind, aod)
        return runCatching {
            shader.setInputBuffer("uWall", wallShader)
            shader.setFloatUniform("uSize", widthPx.toFloat(), heightPx.toFloat())
            shader.setFloatUniform("uWallSize", wallpaper.width.toFloat(), wallpaper.height.toFloat())
            shader.setFloatUniform("uKind", kind.toFloat())
            shader.setFloatUniform("uStrength", strength)
            shader.setFloatUniform("uTiling", p[0])
            shader.setFloatUniform("uLineWidth", p[1])
            shader.setFloatUniform("uLineOffset", p[2])
            shader.setFloatUniform("uMaskThreshold", p[3])
            shader.setFloatUniform("uOffsetX", p[4] * strength)
            shader.setFloatUniform("uOffsetY", p[5] * strength)
            shader.setFloatUniform("uLineFrequency", 40f)
            shader.setFloatUniform("uLineAmplitude", 0.045f)
            if (kind == FOG) {
                val pair = if (fogGray != null && fogMask != null) fogGray to fogMask else fogTextures()
                val gray = pair?.first ?: wallpaper
                val mask = pair?.second ?: wallpaper
                val phase = java.util.Random().nextFloat()
                shader.setInputBuffer("uGray", BitmapShader(gray, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
                shader.setInputBuffer("uMask", BitmapShader(mask, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
                shader.setFloatUniform("uGraySize", gray.width.toFloat(), gray.height.toFloat())
                shader.setFloatUniform("uMaskSize", mask.width.toFloat(), mask.height.toFloat())
                shader.setFloatUniform("uMaskUvScale", 0.5f, 0.88f)
                shader.setFloatUniform("uMaskUvOffset", phase, phase)
                shader.setFloatUniform("uMinGray", 0f)
                shader.setFloatUniform("uDudv", 1f / gray.width, 1f / gray.height)
            }
            paint.shader = shader
            logUniforms(kind, aod, p, strength)
            drawHardware(widthPx, heightPx, paint)
        }.getOrElse {
            android.util.Log.w("MeizuGlass", "render failed kind=$kind", it)
            paint.shader = null
            null
        }
    }

    /** 均匀量诊断：只在档位变化或距上次超过 2s 时打一条，供真机核六槽取值。 */
    private var lastLogAt = 0L
    private var lastLogKey = ""

    private fun logUniforms(kind: Int, aod: Boolean, p: FloatArray, strength: Float) {
        val key = "$kind/$aod/${p.joinToString(",")}"
        val now = android.os.SystemClock.uptimeMillis()
        if (key == lastLogKey && now - lastLogAt < 2000L) return
        lastLogKey = key
        lastLogAt = now
        android.util.Log.i(
            "MeizuGlass",
            "meizu-glass kind=$kind aod=$aod tiling=${"%.3f".format(p[0])} " +
                "w=${"%.3f".format(p[1])} off=${"%.3f".format(p[2])} thr=${"%.2f".format(p[3])} " +
                "dx=${"%.3f".format(p[4])} dy=${"%.3f".format(p[5])} strength=${"%.2f".format(strength)}",
        )
    }

    /**
     * RuntimeShader 只能画在硬件画布上：用 ImageReader 的硬件 Surface 当离屏画布，
     * 画完取回最新一帧按行读像素。串行化避免多线程共用一块 Surface。
     */
    private fun drawHardware(widthPx: Int, heightPx: Int, paint: Paint): Bitmap? = synchronized(renderLock) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val reader = android.media.ImageReader.newInstance(
            widthPx, heightPx, android.graphics.PixelFormat.RGBA_8888, 2,
            android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or
                android.hardware.HardwareBuffer.USAGE_CPU_READ_OFTEN,
        )
        val handlerThread = android.os.HandlerThread("meizu-glass-readback")
        handlerThread.start()
        val handler = android.os.Handler(handlerThread.looper)
        val latch = java.util.concurrent.CountDownLatch(1)
        var image: android.media.Image? = null
        reader.setOnImageAvailableListener({ r ->
            image?.close()
            image = r.acquireLatestImage()
            latch.countDown()
        }, handler)
        try {
            val canvas = reader.surface.lockHardwareCanvas()
            try {
                canvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
                canvas.drawRect(0f, 0f, widthPx.toFloat(), heightPx.toFloat(), paint)
            } finally {
                reader.surface.unlockCanvasAndPost(canvas)
            }
            if (!latch.await(2, java.util.concurrent.TimeUnit.SECONDS)) return null
            val img = image ?: return null
            val plane = img.planes[0]
            val buffer = plane.buffer
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val out = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val row = ByteArray(rowStride)
            val pixels = IntArray(widthPx)
            for (y in 0 until heightPx) {
                buffer.position(y * rowStride)
                buffer.get(row, 0, rowStride)
                for (x in 0 until widthPx) {
                    val base = x * pixelStride
                    val r = row[base].toInt() and 0xFF
                    val g = row[base + 1].toInt() and 0xFF
                    val b = row[base + 2].toInt() and 0xFF
                    val a = row[base + 3].toInt() and 0xFF
                    pixels[x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                }
                out.setPixels(pixels, 0, widthPx, 0, y, widthPx, 1)
            }
            out
        } finally {
            paint.shader = null
            image?.close()
            reader.close()
            handlerThread.quitSafely()
        }
    }

    private const val SHADER = """
uniform shader uWall;
uniform shader uGray;
uniform shader uMask;
uniform vec2 uSize;
uniform vec2 uWallSize;
uniform vec2 uGraySize;
uniform vec2 uMaskSize;
uniform float uKind;
uniform float uStrength;
uniform float uTiling;
uniform float uLineWidth;
uniform float uLineOffset;
uniform float uMaskThreshold;
uniform float uOffsetX;
uniform float uOffsetY;
uniform float uLineFrequency;
uniform float uLineAmplitude;
uniform float uMinGray;
uniform vec2 uDudv;
uniform vec2 uMaskUvScale;
uniform vec2 uMaskUvOffset;

float interp(float x) { return x * x * x; }

float lineGray(vec2 uv) {
    float x = uv.x - (0.5 - uLineWidth * 0.5);
    float diff = mod(x, uLineOffset);
    for (int i = 0; i < 10; i++) {
        if (diff > uLineWidth) { return -1.0; }
        else if (diff < 0.0) { diff += uLineOffset; }
        else { return interp(diff / uLineWidth); }
    }
    return interp(diff / uLineWidth);
}

float waveGray(vec2 uv) {
    float x = uv.x - (0.5 - uLineAmplitude - uLineWidth * 0.5);
    float f = uLineAmplitude * sin(uv.y * uLineFrequency) + uLineAmplitude;
    float diff = mod(x, uLineOffset) - f;
    for (int i = 0; i < 10; i++) {
        if (diff > uLineWidth) { return -1.0; }
        else if (diff < 0.0) { diff += uLineOffset; }
        else { return interp(diff / uLineWidth); }
    }
    return interp(diff / uLineWidth);
}

float straightG(float gray, float maskOffset) {
    float gap = 0.01;
    if (maskOffset > gap) {
        float a = 0.7;
        if (abs(gray - a) < 0.07) { return abs(gray - a); }
        if (gray < a) { return abs(gray - a) / a; }
        return abs(gray - a) / (1.0 - a);
    }
    return abs(maskOffset - gap * 0.5);
}

float waveG(float gray, float maskOffset) {
    float gap = 0.01;
    if (maskOffset > gap) { return abs(gray - 0.5) * 2.0; }
    return abs(maskOffset - gap * 0.5);
}

vec2 wallUv(vec2 uv) {
    vec2 lock = uv * uTiling + (1.0 - uTiling) * 0.5;
    return clamp(lock, 0.0, 1.0) * uWallSize;
}

vec4 main(vec2 coord) {
    vec2 uv = coord / uSize;
    vec3 base = uWall.eval(wallUv(uv)).rgb;
    if (uStrength <= 0.001) { return vec4(base, 1.0); }

    if (uKind < 0.5) {
        float mask = clamp(1.0 - abs(uv.x - 0.5) * 2.0, 0.0, 1.0);
        if (mask <= uMaskThreshold) { return vec4(base, 1.0); }
        float gray = lineGray(uv);
        float maskOffset = abs(mask - uMaskThreshold);
        if (gray < 0.0 && maskOffset > 0.01) { return vec4(base, 1.0); }
        float g = straightG(gray, maskOffset);
        float ox = (1.0 - sqrt(g) - 0.5) * 2.0;
        vec2 off = vec2(ox, 0.0) * vec2(uOffsetX, uOffsetY);
        return vec4(uWall.eval(wallUv(uv + off)).rgb, 1.0);
    }

    if (uKind < 1.5) {
        float f = uLineAmplitude * sin(uv.y * uLineFrequency);
        float dist = abs((uv.x - 0.5) - f);
        float mask = clamp(1.0 - dist / (0.5 + uLineAmplitude), 0.0, 1.0);
        if (mask <= uMaskThreshold) { return vec4(base, 1.0); }
        float gray = waveGray(uv);
        float maskOffset = abs(mask - uMaskThreshold);
        if (gray < 0.0 && maskOffset > 0.01) { return vec4(base, 1.0); }
        float g = waveG(gray, maskOffset);
        float ox = (1.0 - sqrt(g) - 0.5) * 2.0;
        vec2 off = vec2(ox, -ox) * vec2(uOffsetX, uOffsetY);
        return vec4(uWall.eval(wallUv(uv + off)).rgb, 1.0);
    }

    float mask = uMask.eval((uv * uMaskUvScale + uMaskUvOffset) * uMaskSize).r;
    if (mask <= uMaskThreshold) { return vec4(base, 1.0); }
    float maskOffset = abs(mask - uMaskThreshold);
    if (maskOffset < 0.05) { return vec4(base, 1.0); }
    vec2 guv = uv * uGraySize;
    float g1 = max(uGray.eval(guv).r, uMinGray);
    float g2 = max(uGray.eval(guv - vec2(uDudv.x, 0.0) * uGraySize).r, uMinGray);
    float g3 = max(uGray.eval(guv - vec2(0.0, uDudv.y) * uGraySize).r, uMinGray);
    vec2 off = vec2(g2 - g1, g3 - g1) * (0.1 * uStrength);
    return vec4(uWall.eval(wallUv(uv + off)).rgb, 1.0);
}
"""
}
