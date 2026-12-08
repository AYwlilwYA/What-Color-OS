package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import com.coloros16.liquidglass.App
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.effect.SpecialAsset
import com.coloros16.liquidglass.log.Lg
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/**
 * 特殊效果素材（蒙版 / 闪卡图案）的跨进程存储。
 *
 * 与光栅素材同一条通道：本地 prefs 是权威副本，同一份 JSON 推到框架存储供 hook 读取。
 * 素材内容（name + base64 PNG）写在这里，配置里只存 name token。
 */
object SpecialAssetRepository {

    private const val TAG = "LgSpecialAssetUi"

    /** 蒙版宽度上限：原版建议 ≤540，base64 体积可控。 */
    const val MASK_MAX_WIDTH = 540

    /** 图案最长边上限，与 [SpecialAssetLoader] 解码上限一致。 */
    const val PATTERN_MAX_SIDE = 256

    fun readMask(context: Context): SpecialAsset.Asset? =
        SpecialAsset.parse(Prefs.read(context).getString(Prefs.KEY_EFFECT_SPECIAL_MASK, null))

    fun readPattern(context: Context): SpecialAsset.Asset? =
        SpecialAsset.parse(Prefs.read(context).getString(Prefs.KEY_EFFECT_SPECIAL_PATTERN, null))

    /** 写蒙版：位图按 [MASK_MAX_WIDTH] 等比缩放、强制不透明 PNG。 */
    fun writeMask(context: Context, name: String, bitmap: Bitmap): SpecialAsset.Asset? {
        val png = encodePng(bitmap, MASK_MAX_WIDTH, forceOpaque = true) ?: return null
        return write(context, Prefs.KEY_EFFECT_SPECIAL_MASK, name, png, readMask(context))
    }

    /** 写图案：最长边压到 [PATTERN_MAX_SIDE]，保留透明区。 */
    fun writePattern(context: Context, name: String, bitmap: Bitmap): SpecialAsset.Asset? {
        val png = encodePng(bitmap, PATTERN_MAX_SIDE, forceOpaque = false) ?: return null
        return write(context, Prefs.KEY_EFFECT_SPECIAL_PATTERN, name, png, readPattern(context))
    }

    fun clearMask(context: Context) = clear(context, Prefs.KEY_EFFECT_SPECIAL_MASK)

    fun clearPattern(context: Context) = clear(context, Prefs.KEY_EFFECT_SPECIAL_PATTERN)

    private fun write(
        context: Context,
        key: String,
        name: String,
        png: String,
        previous: SpecialAsset.Asset?,
    ): SpecialAsset.Asset? {
        val asset = SpecialAsset.Asset(name = name, png = png, rev = (previous?.rev ?: 0) + 1)
        val text = SpecialAsset.toText(asset)
        Prefs.write(context).putString(key, text).apply()
        val service = App.serviceRef
        if (service == null) {
            Lg.i(TAG, "asset write local-only key=$key name=$name rev=${asset.rev}")
            return asset
        }
        return try {
            Prefs.remote(service).edit().putString(key, text).apply()
            Lg.i(TAG, "asset write key=$key name=$name rev=${asset.rev} remote=true")
            asset
        } catch (t: Throwable) {
            Lg.w(TAG, "asset remote write failed key=$key", t)
            asset
        }
    }

    private fun clear(context: Context, key: String) {
        Prefs.write(context).remove(key).apply()
        App.serviceRef?.let { service ->
            runCatching { Prefs.remote(service).edit().remove(key).apply() }
                .onFailure { Lg.w(TAG, "asset remote clear failed key=$key", it) }
        }
        Lg.i(TAG, "asset clear key=$key")
    }

    /**
     * 按宽度上限等比缩小后编码 PNG（[forceOpaque] 时把 alpha 一律置 255）。
     * 入参位图不被回收；返回 base64（NO_WRAP），失败 null。
     */
    fun encodePng(bitmap: Bitmap, maxWidth: Int, forceOpaque: Boolean): String? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        val width = bitmap.width.coerceAtMost(maxWidth)
        val height = (bitmap.height.toFloat() * width / bitmap.width).roundToInt().coerceAtLeast(1)
        val scaled = if (width != bitmap.width || height != bitmap.height) {
            try {
                Bitmap.createScaledBitmap(bitmap, width, height, true)
            } catch (t: Throwable) {
                Lg.w(TAG, "encode scale failed", t)
                return null
            }
        } else {
            bitmap
        }
        return try {
            val pixels = IntArray(scaled.width * scaled.height)
            scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
            if (forceOpaque) {
                for (i in pixels.indices) {
                    val c = pixels[i]
                    val lum = ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
                    pixels[i] = (0xFF shl 24) or (lum shl 16) or (lum shl 8) or lum
                }
            }
            val opaque = Bitmap.createBitmap(pixels, scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
            val out = ByteArrayOutputStream()
            val ok = opaque.compress(Bitmap.CompressFormat.PNG, 100, out)
            opaque.recycle()
            if (!ok) {
                Lg.w(TAG, "encode png failed")
                null
            } else {
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        } catch (t: Throwable) {
            Lg.w(TAG, "encode png failed ${t.javaClass.simpleName}", t)
            null
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }
}
