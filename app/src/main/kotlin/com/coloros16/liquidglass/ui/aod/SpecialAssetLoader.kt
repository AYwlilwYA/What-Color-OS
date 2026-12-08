package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.coloros16.liquidglass.engine.effect.SpecialAsset
import com.coloros16.liquidglass.engine.effect.SubjectMask
import com.coloros16.liquidglass.log.Lg

/**
 * 特殊效果素材解码：prefs 里的 base64 PNG 转成掩码或图案像素。
 *
 * 预览（App 进程）与 hook（SystemUI）共用；解码按「文本身份 + 目标尺寸」缓存，逐帧路径不重复解码。
 */
object SpecialAssetLoader {

    private const val TAG = "LgSpecialAsset"
    private const val PATTERN_MAX_SIDE = 256

    data class Pattern(val pixels: IntArray, val width: Int, val height: Int)

    private val lock = Any()
    private val maskCache = HashMap<String, SubjectMask>()
    private val patternCache = HashMap<Int, Pattern>()

    /** 掩码：白=生效、黑=排除，按亮度取值（alpha 不参与），直接拉伸到目标尺寸。 */
    fun mask(text: String?, width: Int, height: Int): SubjectMask? {
        if (width <= 0 || height <= 0) return null
        val asset = SpecialAsset.parse(text) ?: return null
        val key = "${asset.png.hashCode()}:${asset.png.length}:${width}x$height"
        synchronized(lock) { maskCache[key]?.let { return it } }
        val raw = decode(asset.png) ?: return null
        val scaled = if (raw.width == width && raw.height == height) {
            raw
        } else {
            val s = try {
                Bitmap.createScaledBitmap(raw, width, height, true)
            } catch (t: Throwable) {
                null
            }
            if (s != null && s !== raw) raw.recycle() else raw
            s
        } ?: return null
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        if (scaled !== raw) scaled.recycle() else raw.recycle()
        val alpha = ByteArray(width * height)
        for (i in pixels.indices) {
            val c = pixels[i]
            val lum = ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
            alpha[i] = lum.toByte()
        }
        val mask = SubjectMask(width, height, alpha)
        synchronized(lock) {
            if (maskCache.size > 8) maskCache.clear()
            maskCache[key] = mask
        }
        return mask
    }

    /** 图案：D5 粒子纹理，最长边限制到 [PATTERN_MAX_SIDE]。 */
    fun pattern(text: String?): Pattern? {
        val asset = SpecialAsset.parse(text) ?: return null
        val key = SpecialAsset.identity(text)
        synchronized(lock) { patternCache[key]?.let { return it } }
        val raw = decode(asset.png) ?: return null
        val longest = maxOf(raw.width, raw.height)
        val base = if (longest > PATTERN_MAX_SIDE) {
            val scale = PATTERN_MAX_SIDE.toFloat() / longest
            val s = try {
                Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            } catch (t: Throwable) {
                null
            }
            if (s != null && s !== raw) raw.recycle() else raw
            s
        } else {
            raw
        } ?: return null
        val w = base.width
        val h = base.height
        val pixels = IntArray(w * h)
        base.getPixels(pixels, 0, w, 0, 0, w, h)
        base.recycle()
        val out = Pattern(pixels, w, h)
        synchronized(lock) {
            if (patternCache.size > 4) patternCache.clear()
            patternCache[key] = out
        }
        return out
    }

    private fun decode(pngBase64: String): Bitmap? = try {
        val bytes = Base64.decode(pngBase64, Base64.NO_WRAP)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (t: Throwable) {
        Lg.w(TAG, "decode failed ${t.javaClass.simpleName}")
        null
    }
}
