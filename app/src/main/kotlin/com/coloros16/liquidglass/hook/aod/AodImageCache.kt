package com.coloros16.liquidglass.hook.aod

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import com.coloros16.liquidglass.BuildConfig
import com.coloros16.liquidglass.config.EffectConfigStore
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.AodWallpaperImages
import com.coloros16.liquidglass.hook.RuntimeWorkPolicy
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.provider.AodPhotoChannel
import io.github.libxposed.api.XposedInterface

// 壁纸引擎与三态世界层共享不可变图像，按配置版本在后台解码。
internal object AodImageCache {
    private const val TAG = "LgAodPhoto"
    private val worker = RuntimeWorkPolicy.executor("lg-aod-images")
    private class Pairing(val images: AodWallpaperImages) {
        @Volatile var lock: Bitmap? = null
        @Volatile var home: Bitmap? = null
        var pending = false
        var retryAt = 0L
        var render: (() -> Unit)? = null
        var redraw: (() -> Unit)? = null
    }

    @Volatile private var current = Pairing(AodWallpaperImages())
    private var checkedAt = -1L
    val images: AodWallpaperImages get() = current.images

    fun bitmap(home: Boolean): Bitmap? = if (home) current.home else current.lock

    fun contains(source: String): Boolean = source.isNotBlank() && (source == images.lock || source == images.home)

    fun lookup(source: String): Bitmap? {
        val pair = current
        return when (source) {
            "" -> null
            pair.images.lock -> pair.lock
            pair.images.home -> pair.home
            else -> null
        }
    }

    private fun trusted(raw: String): String {
        if (raw.isBlank()) return ""
        val uri = Uri.parse(raw)
        return if (uri.scheme == "content" && uri.authority == AodPhotoChannel.authority(BuildConfig.APPLICATION_ID) &&
            AodPhotoChannel.slotForPath(uri.path) != null) raw else ""
    }

    private fun read(api: XposedInterface): AodWallpaperImages {
        val prefs = Prefs.read(api)
        if (!prefs.getBoolean(Prefs.KEY_MASTER, false) || !prefs.getBoolean(Prefs.KEY_ALIVE_AOD_STYLE, false))
            return AodWallpaperImages()
        val saved = AodWallpaperImages.parse(prefs.getString(AodWallpaperImages.KEY, "").orEmpty())
        return AodWallpaperImages(trusted(saved.lock), trusted(saved.home))
            .resolve(trusted(EffectConfigStore.read(prefs).aodPhoto))
    }

    @Synchronized
    fun ensure(api: XposedInterface?, engine: Boolean = false, force: Boolean = false, ready: () -> Unit): Boolean {
        val now = SystemClock.uptimeMillis()
        if (api != null && (force || checkedAt < 0L || now - checkedAt >= 500L)) {
            checkedAt = now
            val images = runCatching { read(api) }.getOrElse { AodWallpaperImages() }
            if (images != current.images) current = Pairing(images)
        }
        val pair = current
        val sources = pair.images
        if (sources.empty) return false
        val complete = (sources.lock.isEmpty() || pair.lock != null) && (sources.home.isEmpty() || pair.home != null)
        if (complete || now < pair.retryAt) return true
        if (engine) pair.redraw = ready else pair.render = ready
        if (pair.pending) return true
        pair.pending = true
        runCatching {
            worker.queue.clear()
            worker.execute {
                if (current !== pair) return@execute
                val ctx = runCatching { Lg.processContext() }.getOrNull()
                val lock = pair.lock ?: decode(ctx, sources.lock)
                val home = if (sources.home == sources.lock) lock else pair.home ?: decode(ctx, sources.home)
                val callbacks = synchronized(this) {
                    if (current !== pair) return@execute
                    pair.lock = lock
                    pair.home = home
                    pair.pending = false
                    pair.retryAt = SystemClock.uptimeMillis() + 2500L
                    listOfNotNull(pair.render, pair.redraw).also {
                        pair.render = null
                        pair.redraw = null
                    }
                }
                Lg.i(TAG, "wallpaper images lock=${lock?.width} home=${home?.width} shared=${lock === home}")
                callbacks.forEach { runCatching(it) }
            }
        }.onFailure {
            pair.pending = false
            pair.retryAt = now + 2500L
            Lg.w(TAG, "wallpaper worker failed ${it.javaClass.simpleName}")
        }
        return true
    }

    private fun decode(context: Context?, raw: String): Bitmap? {
        if (context == null || raw.isBlank()) return null
        return runCatching {
            context.contentResolver.openInputStream(Uri.parse(raw))?.use { BitmapFactory.decodeStream(it) }
        }.onFailure { Lg.w(TAG, "wallpaper decode failed ${it.javaClass.simpleName}") }.getOrNull()
    }

    @Synchronized
    fun clear() {
        current = Pairing(AodWallpaperImages())
        checkedAt = -1L
    }
}
