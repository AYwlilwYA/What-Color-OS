package com.coloros16.liquidglass.hook.aod

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.effect.RasterMediaSlots
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface

/**
 * 光栅素材读取与解码。
 *
 * 素材由 App 侧写入框架存储（base64 JPEG），hook 在 SystemUI 里按尺寸解码并缓存；
 * 读文本有 TTL，解码按「文本身份 + 尺寸」命中，逐帧取图不产生 IPC。
 */
internal object RasterMediaStore {

    private const val TAG = "LgRasterMedia"
    private const val TTL_MS = 2000L

    private val lock = Any()
    private val cache = HashMap<String, Bitmap>()
    private var lastReadAt = 0L
    private var media = RasterMediaSlots.Media()
    private var lastText: String? = null

    /** 素材版次：文本变化即自增，供缓存键判断是否要重建。 */
    @Volatile
    var version: Int = 0
        private set

    fun read(api: XposedInterface?): RasterMediaSlots.Media {
        if (api == null) return media
        val now = SystemClock.uptimeMillis()
        synchronized(lock) {
            if (now - lastReadAt < TTL_MS) return media
            lastReadAt = now
        }
        val text = try {
            Prefs.read(api).getString(RasterMediaSlots.PREFS_KEY, null)
        } catch (t: Throwable) {
            null
        }
        val next = RasterMediaSlots.parse(text)
        synchronized(lock) {
            if (text != lastText) {
                lastText = text
                version++
            }
            media = next
        }
        return next
    }

    /** 按目标尺寸取图；文本为空或解码失败返回 null。 */
    fun bitmap(base64: String?, width: Int, height: Int): Bitmap? {
        if (base64.isNullOrEmpty() || width <= 0 || height <= 0) return null
        val key = "${base64.hashCode()}|${base64.length}|${width}x$height"
        synchronized(lock) { cache[key]?.let { if (!it.isRecycled) return it } }
        val raw = try {
            val bytes = Base64.decode(base64, Base64.NO_WRAP)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (t: Throwable) {
            Lg.w(TAG, "decode failed ${t.javaClass.simpleName}")
            null
        } ?: return null
        val out = if (raw.width == width && raw.height == height) {
            raw
        } else {
            val scaled = try {
                Bitmap.createScaledBitmap(raw, width, height, true)
            } catch (t: Throwable) {
                null
            }
            if (scaled != null && scaled !== raw) raw.recycle() else raw
            scaled
        } ?: return null
        synchronized(lock) { cache[key] = out }
        return out
    }

    fun hasPair(media: RasterMediaSlots.Media): Boolean = media.hasPair
}
