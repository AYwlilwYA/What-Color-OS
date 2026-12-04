package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.util.Log
import com.coloros16.liquidglass.engine.ClockSdfMath
import kotlin.math.ceil

/**
 * 玻璃字的字形距离场：把时间串光栅化成掩码，再由 [ClockSdfMath] 生成 SDF 与法线。
 *
 * 位图按基准字号缓存，实际字号只缩放距离场；折射与边缘光在
 * [ClockGlassSdfProgram] 的 AGSL 中求值。
 */
object ClockGlassSdf {

    /** 字形光栅化基准字号；实际字号按比例缩放距离场。 */
    const val CANONICAL_FONT_PX = 192f

    /** SDF 位图四周留白（相对基准字号），覆盖边缘折射带。 */
    const val PAD_RATIO = 0.35f

    /** 留白像素（基准字号下）。 */
    const val PAD_PX = CANONICAL_FONT_PX * PAD_RATIO

    private const val GLYPH_CACHE_MAX = 4

    private const val TAG = "LgClockSdf"

    /** 玻璃 SDF 的底图来源；仅在支持 RuntimeShader 的版本提供。 */
    class Source(val backdrop: Bitmap, val width: Float, val height: Float, val tint: Int)

    /** 字形距离场位图与它在基准字号下的布局。 */
    class Glyph(
        val bitmap: Bitmap,
        val textWidth: Float,
        val ascent: Float,
        val pad: Float,
    )

    fun sourceOrNull(backdrop: Bitmap?, width: Float, height: Float, tint: Int): Source? {
        if (Build.VERSION.SDK_INT < 33) return null
        if (backdrop == null || backdrop.isRecycled) return null
        if (width <= 0f || height <= 0f) return null
        return Source(backdrop, width, height, tint)
    }

    private class GlyphKey(
        val text: String,
        val typeface: Typeface,
        val letterSpacing: Float,
        val scaleX: Float,
    ) {
        override fun equals(other: Any?): Boolean =
            other is GlyphKey && text == other.text && typeface === other.typeface &&
                letterSpacing == other.letterSpacing && scaleX == other.scaleX

        override fun hashCode(): Int {
            var h = text.hashCode()
            h = h * 31 + System.identityHashCode(typeface)
            h = h * 31 + letterSpacing.hashCode()
            return h * 31 + scaleX.hashCode()
        }
    }

    private val glyphs = LinkedHashMap<GlyphKey, Glyph>(GLYPH_CACHE_MAX, 0.75f, true)

    private var warned = false

    /**
     * 取该时间串的玻璃着色器；不可用（版本低 / 光栅失败 / AGSL 编译失败）返回 null，
     * 调用方退回 Canvas 版玻璃。
     */
    fun obtain(
        source: Source?,
        text: String,
        typeface: Typeface,
        fontPx: Float,
        letterSpacing: Float,
        textScaleX: Float,
        centerX: Float,
        baseline: Float,
    ): Shader? {
        if (source == null || text.isEmpty() || fontPx <= 0f) return null
        if (Build.VERSION.SDK_INT < 33) return null
        val glyph = glyphOf(text, typeface, letterSpacing, textScaleX) ?: return null
        return try {
            ClockGlassSdfProgram.obtain(source, glyph, fontPx, centerX, baseline)
        } catch (t: Throwable) {
            warnOnce(t)
            null
        }
    }

    /** 字形距离场位图；同一文案 / 字型 / 字距 / 横向缩放只建一次。 */
    private fun glyphOf(
        text: String,
        typeface: Typeface,
        letterSpacing: Float,
        scaleX: Float,
    ): Glyph? {
        val key = GlyphKey(text, typeface, letterSpacing, scaleX)
        synchronized(glyphs) {
            glyphs[key]?.takeIf { !it.bitmap.isRecycled }?.let { return it }
        }
        val glyph = buildGlyph(text, typeface, letterSpacing, scaleX) ?: return null
        synchronized(glyphs) {
            while (glyphs.size >= GLYPH_CACHE_MAX) {
                val eldest = glyphs.keys.firstOrNull() ?: break
                glyphs.remove(eldest)
            }
            glyphs[key] = glyph
        }
        return glyph
    }

    private fun buildGlyph(
        text: String,
        typeface: Typeface,
        letterSpacing: Float,
        scaleX: Float,
    ): Glyph? {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.typeface = typeface
            textSize = CANONICAL_FONT_PX
            this.letterSpacing = letterSpacing
            textScaleX = scaleX
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
        }
        val textWidth = paint.measureText(text)
        if (textWidth <= 0f) return null
        val metrics = paint.fontMetrics
        val pad = PAD_PX
        val bitmapWidth = ceil(textWidth + pad * 2f).toInt().coerceAtLeast(1)
        val bitmapHeight = ceil(metrics.descent - metrics.ascent + pad * 2f).toInt().coerceAtLeast(1)
        val mask = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
        try {
            Canvas(mask).drawText(text, bitmapWidth / 2f, pad - metrics.ascent, paint)
            val pixels = IntArray(bitmapWidth * bitmapHeight)
            mask.getPixels(pixels, 0, bitmapWidth, 0, 0, bitmapWidth, bitmapHeight)
            val inside = BooleanArray(pixels.size) { (pixels[it] ushr 24) >= 128 }
            val sdf = ClockSdfMath.signedDistance(inside, bitmapWidth, bitmapHeight)
            val encoded = ClockSdfMath.encodeArgb(sdf, bitmapWidth, bitmapHeight, pad)
            val out = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
            out.setPixels(encoded, 0, bitmapWidth, 0, 0, bitmapWidth, bitmapHeight)
            Log.i(
                TAG,
                "sdf-glyph-ready text=$text size=${bitmapWidth}x$bitmapHeight " +
                    "pad=${pad.toInt()} w=${textWidth.toInt()}",
            )
            return Glyph(out, textWidth, metrics.ascent, pad)
        } finally {
            mask.recycle()
        }
    }

    private fun warnOnce(t: Throwable) {
        if (warned) return
        warned = true
        Log.w(TAG, "sdf-glass-unavailable ${t.javaClass.simpleName}: ${t.message}")
    }

    /** 热重载或底图释放后清缓存。 */
    fun reset() {
        synchronized(glyphs) { glyphs.clear() }
        if (Build.VERSION.SDK_INT >= 33) ClockGlassSdfProgram.reset()
    }
}
