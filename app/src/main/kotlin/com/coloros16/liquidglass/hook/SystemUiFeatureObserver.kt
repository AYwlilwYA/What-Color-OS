package com.coloros16.liquidglass.hook

import android.content.ContentResolver
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.log.Lg

// 只接收变更信号，实际开关始终从框架读取。
internal object SystemUiFeatureObserver {
    private const val TAG = "LgUiFeatures"
    private val main = Handler(Looper.getMainLooper())
    private var resolver: ContentResolver? = null
    private val update = Runnable {
        if (resolver == null) return@Runnable
        runCatching { com.coloros16.liquidglass.hook.aod.AodStageHook.refreshStyle() }
            .onFailure { Lg.w(TAG, "aod style refresh failed", it) }
        runCatching { WallpaperEffectHook.refreshImages() }
            .onFailure { Lg.w(TAG, "wallpaper refresh failed", it) }
        runCatching { IosNotificationCenterHook.refreshSettings() }
            .onFailure { Lg.w(TAG, "shade refresh failed", it) }
        runCatching { RightBackSidebarHook.refreshSettings() }
            .onFailure { Lg.w(TAG, "sidebar refresh failed", it) }
    }
    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            // 等远端偏好缓存到期后合并重读一次。
            main.removeCallbacks(update)
            main.postDelayed(update, 600L)
        }
    }
    private val register = Runnable {
        if (resolver != null) return@Runnable
        runCatching {
            val context = BlurDrawHook.resolveSystemUiContext() ?: return@runCatching
            if (context.packageName != "com.android.systemui") return@runCatching
            val content = context.contentResolver
            content.registerContentObserver(Uri.parse(Prefs.SYSTEM_UI_FEATURES_URI), false, observer)
            resolver = content
            Lg.i(TAG, "observing")
        }.onFailure { Lg.w(TAG, "register failed", it) }
    }

    fun install() { main.post(register) }

    fun shutdown() {
        main.removeCallbacks(register)
        main.removeCallbacks(update)
        val old = resolver
        resolver = null
        runCatching { old?.unregisterContentObserver(observer) }
    }
}
