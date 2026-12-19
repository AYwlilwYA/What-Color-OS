package com.coloros16.liquidglass.hook

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import java.util.zip.CRC32

internal object SeedlingIconAssets {
    data class Icon(val source: Long, val bitmap: Bitmap?)
    data class Assets(
        val left: Icon?,
        val right: Icon?,
        val progress: Icon?,
        val track: Int?,
        val fraction: Float?,
    )

    // 仅缓存自有位图，绘制器仍可能持有已移出缓存的图像。
    private val cache = LruCache<String, Assets>(12)

    fun get(id: String): Assets? = cache.get(id)
    fun release(id: String) { cache.remove(id) }
    fun clear() { cache.evictAll() }

    private fun root(provider: Any?, size: Int): View? {
        if (provider == null || Looper.myLooper() !== Looper.getMainLooper()) return null
        return runCatching {
            val list = provider.javaClass.getMethod("getViewListBySize", Int::class.javaPrimitiveType)
                .invoke(provider, size) as? List<*>
            list?.firstOrNull() as? View
        }.getOrNull()
    }

    private class Compact {
        var left: Bitmap? = null
        var right: Bitmap? = null
        var fraction: Float? = null
        var remaining = 32

        fun read(view: View, x: Float, width: Int, depth: Int = 0) {
            if (remaining-- <= 0 || depth > 6 || view.visibility != View.VISIBLE ||
                view.alpha <= 0f || view.width <= 0 || view.height <= 0) return
            when (view) {
                is ImageView -> {
                    val bitmap = (view.drawable as? BitmapDrawable)?.bitmap ?: return
                    if (view.imageAlpha == 0 || view.width > width * 0.48f) return
                    val center = (x + view.width * 0.5f) / width
                    if (center in 0f..0.4f && left == null) left = bitmap
                    if (center in 0.6f..1f && right == null) right = bitmap
                }
                is ProgressBar -> if (!view.isIndeterminate && view.max > view.min) {
                    fraction = ((view.progress.toFloat() - view.min) / (view.max.toFloat() - view.min))
                        .takeIf { it in 0f..1f }
                }
                is ViewGroup -> for (i in 0 until view.childCount) {
                    if (remaining <= 0) break
                    val child = view.getChildAt(i) ?: continue
                    read(child, x + child.x - view.scrollX, width, depth + 1)
                }
            }
        }
    }

    fun update(
        id: String, provider: Any?, icon: Bitmap?, left: ByteArray?, right: ByteArray?,
        progress: ByteArray?, track: Int?,
    ): Assets {
        val previous = get(id)
        val compact = Compact()
        root(provider, 7)?.let { view ->
            runCatching {
                if (view.isLaidOut && view.isAttachedToWindow && view.isShown && view.windowVisibility == View.VISIBLE) {
                    compact.read(view, 0f, view.width)
                }
            }
        }
        val leftIcon = image(left, compact.left, previous?.left)
            ?.takeIf { it.bitmap != null } ?: image(null, icon, previous?.left)
        val rightIcon = image(right, compact.right, previous?.right)
        val progressIcon = image(progress, null, previous?.progress)
        val assets = Assets(
            leftIcon, rightIcon, progressIcon, track, compact.fraction,
        )
        cache.put(id, assets)
        return assets
    }

    private fun image(bytes: ByteArray?, bitmap: Bitmap?, previous: Icon?): Icon? {
        if (bytes != null && bytes.size in 1..SeedlingIconPolicy.MAX_BYTES) {
            val crc = CRC32().apply { update(bytes) }.value
            val source = (bytes.size.toLong() shl 32) or crc
            val item = cached(previous, source) { decode(bytes) }
            if (item.bitmap != null || bitmap == null) return item
        }
        if (bitmap == null || bitmap.isRecycled) return null
        val source = Long.MIN_VALUE or (bitmap.generationId.toLong() and 0xffffffffL)
        return cached(previous, source) { copy(bitmap) }
    }

    private inline fun cached(previous: Icon?, source: Long, decode: () -> Bitmap?): Icon {
        if (previous?.source == source && previous.bitmap?.isRecycled != true) return previous
        return Icon(source, runCatching { decode() }.getOrNull())
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        opts.inSampleSize = SeedlingIconPolicy.sampleSize(opts.outWidth, opts.outHeight) ?: return null
        opts.inJustDecodeBounds = false
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        return if (maxOf(bitmap.width, bitmap.height) <= SeedlingIconPolicy.EDGE) bitmap else copy(bitmap)
    }

    private fun copy(bitmap: Bitmap): Bitmap? {
        val width = bitmap.width
        val height = bitmap.height
        SeedlingIconPolicy.sampleSize(width, height) ?: return null
        val size = maxOf(width, height)
        val edge = SeedlingIconPolicy.EDGE
        if (size <= edge) return bitmap.copy(Bitmap.Config.ARGB_8888, false)
        val source = if (bitmap.config == Bitmap.Config.HARDWARE) {
            if (size > edge * 2) return null
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        } else bitmap
        val w = maxOf(1, width * edge / size)
        val h = maxOf(1, height * edge / size)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawBitmap(source, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }
}
