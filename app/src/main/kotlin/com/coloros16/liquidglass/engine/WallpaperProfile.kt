package com.coloros16.liquidglass.engine

import com.coloros16.liquidglass.engine.effect.EffectSettings

// 每个配置保留各面的图片引用。
internal data class WallpaperProfile(
    val images: AodWallpaperImages,
    val photo: String = "",
    val frame: String = "",
    val follow: Boolean = true,
    val source: String = "home",
) {
    fun resolved() = images.resolve(photo)

    fun bind(settings: EffectSettings) {
        settings.aodPhoto = photo
        settings.aodFramePhoto = frame
        settings.homeFollowLock = follow
    }

    fun withImage(state: SceneState, uri: String): WallpaperProfile = when (state) {
        SceneState.AOD -> copy(photo = uri, images = AodWallpaperImages(
            images.lock.takeUnless { AodWallpaperImages.custom(it) }.orEmpty(),
            images.home.takeUnless { AodWallpaperImages.custom(it) }.orEmpty(),
        ))
        SceneState.LOCK -> copy(images = images.copy(lock = uri, home = if (follow) uri else images.home))
        SceneState.HOME -> copy(images = images.copy(home = uri))
    }
}

internal object WallpaperRoute {
    const val KEY = "wallpaper_3d_profile"
    const val STATIC = "images"

    fun select(styleId: String, active: Boolean, profile: WallpaperProfile): String {
        val scene = Scene3DKind.fromStyle(styleId)
        if (scene != null) return scene.id
        val images = profile.resolved()
        return if (active || AodWallpaperImages.custom(images.home) || AodWallpaperImages.custom(images.lock)) STATIC else ""
    }
}

// 重定向时从上一帧的混合比例继续。
internal class WallpaperMix {
    private var from = 0f
    private var to = 0f
    private var start = 0L

    fun set(home: Boolean, now: Long, snap: Boolean = false) {
        val next = if (home) 1f else 0f
        if (!snap && next == to) return
        from = if (snap) next else value(now)
        start = now
        to = next
    }

    fun moving(now: Long) = from != to && now - start < 320L

    fun value(now: Long): Float {
        val t = ((now - start) / 320f).coerceIn(0f, 1f)
        return from + (to - from) * t * t * (3f - 2f * t)
    }
}
