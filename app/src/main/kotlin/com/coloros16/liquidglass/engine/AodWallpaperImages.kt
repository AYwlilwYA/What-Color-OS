package com.coloros16.liquidglass.engine

// 区分首轮同步图和用户主动选取的图片。
internal data class AodWallpaperImages(val lock: String = "", val home: String = "") {
    val empty: Boolean get() = lock.isEmpty() && home.isEmpty()
    fun text(): String = if (empty) "" else "$lock|$home"

    // 分面选图优先，通用照片覆盖初始同步图，独立选图不串到另一面。
    fun resolve(photo: String): AodWallpaperImages {
        val first = lock.takeIf { custom(it) } ?: photo.ifBlank { lock }
        val second = home.takeIf { custom(it) } ?: photo.ifBlank { home }
        return AodWallpaperImages(first, second)
    }

    companion object {
        const val KEY = "aod.wallpaper.images"
        const val LOCK = "wall_lock"
        const val HOME = "wall_home"
        const val INITIAL_LOCK = "sync_lock"
        const val INITIAL_HOME = "sync_home"

        fun custom(uri: String): Boolean = uri.isNotBlank() &&
            !uri.contains("/$INITIAL_LOCK/") && !uri.contains("/$INITIAL_HOME/")

        fun parse(raw: String): AodWallpaperImages {
            if (raw.count { it == '|' } != 1) return AodWallpaperImages()
            return AodWallpaperImages(raw.substringBefore('|'), raw.substringAfter('|'))
        }
    }
}
