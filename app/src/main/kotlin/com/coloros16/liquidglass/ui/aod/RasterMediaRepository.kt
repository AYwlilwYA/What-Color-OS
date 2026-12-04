package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Base64
import com.coloros16.liquidglass.App
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.effect.RasterMediaSlots
import com.coloros16.liquidglass.log.Lg
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/**
 * 光栅素材（封面 / 光栅图 1 / 光栅图 2）的读写与编解码。
 *
 * 本地 XML 是权威副本供预览直接读；同一份文本同步到框架存储供 hook 读。
 */
object RasterMediaRepository {

    private const val TAG = "LgRasterMedia"

    /** 存储宽度上限：锁屏全屏图，1080 足够且 base64 体积可控。 */
    const val MAX_WIDTH = 1080
    const val JPEG_QUALITY = 85

    fun read(context: Context): RasterMediaSlots.Media =
        RasterMediaSlots.parse(Prefs.read(context).getString(RasterMediaSlots.PREFS_KEY, null))

    /** 写本地并把同一份文本推到框架存储；返回是否推到框架（未连接时为 false）。 */
    fun write(context: Context, media: RasterMediaSlots.Media): Boolean {
        val text = RasterMediaSlots.toText(media)
        Prefs.write(context).putString(RasterMediaSlots.PREFS_KEY, text).apply()
        val service = App.serviceRef ?: return false
        return try {
            Prefs.remote(service).edit().putString(RasterMediaSlots.PREFS_KEY, text).apply()
            true
        } catch (t: Throwable) {
            Lg.w(TAG, "remote write failed", t)
            false
        }
    }

    fun valueOf(media: RasterMediaSlots.Media, slot: String): String? = when (slot) {
        RasterMediaSlots.SLOT_COVER -> media.cover
        RasterMediaSlots.SLOT_IMG1 -> media.img1
        RasterMediaSlots.SLOT_IMG2 -> media.img2
        else -> null
    }

    fun withSlot(media: RasterMediaSlots.Media, slot: String, value: String?): RasterMediaSlots.Media =
        when (slot) {
            RasterMediaSlots.SLOT_COVER -> media.copy(cover = value)
            RasterMediaSlots.SLOT_IMG1 -> media.copy(img1 = value)
            RasterMediaSlots.SLOT_IMG2 -> media.copy(img2 = value)
            else -> media
        }

    /** 解码 base64 JPEG；失败返回 null。 */
    fun decode(base64: String?): Bitmap? {
        if (base64.isNullOrEmpty()) return null
        return try {
            val bytes = Base64.decode(base64, Base64.NO_WRAP)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (t: Throwable) {
            Lg.w(TAG, "decode failed ${t.javaClass.simpleName}")
            null
        }
    }

    /** 按宽度上限等比缩放后编码为 JPEG base64；入参位图不被回收。 */
    fun encode(bitmap: Bitmap, maxWidth: Int = MAX_WIDTH): String? {
        if (bitmap.isRecycled || bitmap.width <= 0) return null
        val scaled = if (bitmap.width > maxWidth) {
            val h = (bitmap.height.toFloat() * maxWidth / bitmap.width).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bitmap, maxWidth, h, true)
        } else {
            bitmap
        }
        return try {
            ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        } catch (t: Throwable) {
            Lg.w(TAG, "encode failed ${t.javaClass.simpleName}")
            null
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    /** 顺时针旋转 90°；原图被回收，返回新图。 */
    fun rotate(bitmap: Bitmap): Bitmap {
        val matrix = Matrix().apply { postRotate(90f) }
        val out = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (out !== bitmap) bitmap.recycle()
        return out
    }

    /** 采样解码相册原图：长边压到 [MAX_PICK_EDGE] 以内再做裁剪，控制内存。 */
    fun decodePicked(context: Context, uri: android.net.Uri): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        } catch (t: Throwable) {
            Lg.w(TAG, "pick bounds failed", t)
            return null
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_PICK_EDGE) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return try {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (t: Throwable) {
            Lg.w(TAG, "pick decode failed", t)
            null
        }
    }

    private const val MAX_PICK_EDGE = 2048
}
