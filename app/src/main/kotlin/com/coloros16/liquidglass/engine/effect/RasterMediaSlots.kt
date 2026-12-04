package com.coloros16.liquidglass.engine.effect

/**
 * 光栅素材槽：封面 + 两张光栅图，各存一张 JPEG 的 base64。
 *
 * 与原版光栅编辑器三个有序位一致（封面 / 光栅1 / 光栅2），A/B 是两张不同的图。
 * 文本是固定三键 JSON，值只含 base64 字符，不需要转义。
 */
object RasterMediaSlots {

    const val PREFS_KEY = "aod_media_raster"

    const val SLOT_COVER = "cover"
    const val SLOT_IMG1 = "img1"
    const val SLOT_IMG2 = "img2"

    data class Media(
        val cover: String? = null,
        val img1: String? = null,
        val img2: String? = null,
    ) {
        val hasPair: Boolean get() = !img1.isNullOrEmpty() && !img2.isNullOrEmpty()

        val empty: Boolean get() = cover.isNullOrEmpty() && img1.isNullOrEmpty() && img2.isNullOrEmpty()
    }

    fun toText(media: Media): String = buildString {
        append('{')
        append('"').append(SLOT_COVER).append("\":\"").append(media.cover.orEmpty()).append('"').append(',')
        append('"').append(SLOT_IMG1).append("\":\"").append(media.img1.orEmpty()).append('"').append(',')
        append('"').append(SLOT_IMG2).append("\":\"").append(media.img2.orEmpty()).append('"')
        append('}')
    }

    fun parse(text: String?): Media {
        if (text.isNullOrBlank()) return Media()
        return Media(
            cover = valueOf(text, SLOT_COVER),
            img1 = valueOf(text, SLOT_IMG1),
            img2 = valueOf(text, SLOT_IMG2),
        )
    }

    private fun valueOf(text: String, key: String): String? {
        val at = text.indexOf("\"$key\":\"")
        if (at < 0) return null
        val start = at + key.length + 4
        val end = text.indexOf('"', start)
        if (end <= start) return null
        return text.substring(start, end).takeIf { it.isNotEmpty() }
    }

    /** 换槽后的缓存身份：任一张变化都要重建。 */
    fun identity(media: Media?): Int {
        if (media == null) return 0
        return (media.cover.hashCode() * 31 + media.img1.hashCode()) * 31 + media.img2.hashCode()
    }
}
