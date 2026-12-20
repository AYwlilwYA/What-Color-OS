package com.coloros16.liquidglass.engine

internal enum class PresetBackdrop(val style: String, val code: Int) {
    COAST("aod.fullscreen", 10),
    SAIL("aod.sail", 20),
    AFTERGLOW("aod.leave_light", 30),
    MOON("aod.starmoon", 40),
    DAWN("aod.door", 50),
    RIDGE("aod.mountain", 60),
    GALAXY("aod.galaxy", 70);

    fun pair(authority: String): AodWallpaperImages {
        fun uri(id: Int) = "content://$authority/$SLOT/$id.jpg"
        return AodWallpaperImages(uri(code), uri(code + 1))
    }

    companion object {
        const val SLOT = "preset"
        fun of(style: String) = entries.firstOrNull { it.style == style }
        fun asset(id: Int) = entries.firstOrNull { id == it.code || id == it.code + 1 }

        // 已保存的单面选图优先，初次同步的系统图不能遮盖主题。
        fun resolve(style: String, base: WallpaperProfile, authority: String, fresh: Boolean = false): WallpaperProfile {
            val pair = of(style)?.pair(authority) ?: return base
            if (fresh) return WallpaperProfile(pair, follow = false)
            if (base.photo.isNotBlank()) return base
            fun explicit(value: String) = AodWallpaperImages.custom(value) && !value.contains("/$SLOT/")
            val lock = base.images.lock.takeIf(::explicit) ?: pair.lock
            val home = base.images.home.takeIf(::explicit) ?: pair.home
            return base.copy(images = AodWallpaperImages(lock, home))
        }
    }
}
