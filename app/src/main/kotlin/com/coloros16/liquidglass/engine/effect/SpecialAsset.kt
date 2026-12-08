package com.coloros16.liquidglass.engine.effect

/**
 * 特殊效果素材（蒙版 / 闪卡图案）：prefs 里的一小段 JSON，PNG 以 base64 存放。
 *
 * 文本只含固定三键，值不含引号，解析不需要通用 JSON 库（engine 保持纯 JVM）。
 */
object SpecialAsset {

    const val KEY_NAME = "name"
    const val KEY_PNG = "png"
    const val KEY_REV = "rev"

    data class Asset(
        val name: String = "",
        val png: String = "",
        val rev: Int = 0,
    ) {
        val usable: Boolean get() = png.isNotEmpty()
    }

    fun toText(asset: Asset): String = buildString(64 + asset.png.length) {
        append('{')
        append('"').append(KEY_NAME).append("\":\"").append(asset.name).append('"').append(',')
        append('"').append(KEY_PNG).append("\":\"").append(asset.png).append('"').append(',')
        append('"').append(KEY_REV).append("\":").append(asset.rev)
        append('}')
    }

    fun parse(text: String?): Asset? {
        if (text.isNullOrBlank()) return null
        val png = stringOf(text, KEY_PNG) ?: return null
        if (png.isEmpty()) return null
        return Asset(
            name = stringOf(text, KEY_NAME).orEmpty(),
            png = png,
            rev = intOf(text, KEY_REV) ?: 0,
        )
    }

    /** 素材文本身份：任一字符变化都要触发重建；空文本为 0。 */
    fun identity(text: String?): Int {
        if (text.isNullOrBlank()) return 0
        return text.hashCode() * 31 + text.length
    }

    private fun stringOf(text: String, key: String): String? {
        val at = text.indexOf("\"$key\":\"")
        if (at < 0) return null
        val start = at + key.length + 4
        val end = text.indexOf('"', start)
        if (end < start) return null
        return text.substring(start, end)
    }

    private fun intOf(text: String, key: String): Int? {
        val at = text.indexOf("\"$key\":")
        if (at < 0) return null
        val start = text.indexOf(':', at) + 1
        if (start <= 0) return null
        var end = start
        while (end < text.length && text[end] != ',' && text[end] != '}') end++
        if (end <= start) return null
        return text.substring(start, end).trim().toIntOrNull()
    }
}
