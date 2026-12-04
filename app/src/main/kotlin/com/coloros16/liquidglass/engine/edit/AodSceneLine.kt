package com.coloros16.liquidglass.engine.edit

/**
 * 息屏「场景化信息」行文案：把流体云事件的正文压成一行。
 *
 * 取值优先正文、副题、胶囊文字、标题；无正文时用进度兜底。
 */
object AodSceneLine {

    /** 单行最大字符数，超出截断。 */
    const val MAX_CHARS = 26

    private val WHITESPACE = Regex("\\s+")

    data class Input(
        val body: String = "",
        val subtitle: String = "",
        val title: String = "",
        val compact: String = "",
        val progressPercent: Int? = null,
    )

    fun text(input: Input?): String? {
        if (input == null) return null
        val raw = firstNonBlank(input.body, input.subtitle, input.compact, input.title)
        val line = raw?.let { sanitize(it, MAX_CHARS) }
        if (line != null) return line
        val percent = input.progressPercent ?: return null
        if (percent <= 0 || percent >= 100) return null
        return "进行中 $percent%"
    }

    /** 单行化任意文案，超长按 [max] 截断并加省略号；空白返回 null。 */
    fun oneLine(raw: String?, max: Int = MAX_CHARS): String? {
        if (raw.isNullOrBlank()) return null
        return sanitize(raw, max)
    }

    private fun firstNonBlank(vararg values: String): String? =
        values.firstOrNull { it.isNotBlank() }

    private fun sanitize(raw: String, max: Int): String? {
        val one = WHITESPACE.replace(raw, " ").trim()
        if (one.isEmpty()) return null
        val limit = max.coerceAtLeast(1)
        if (one.length <= limit) return one
        var cut = limit
        val code = one[cut - 1].code
        if (code in 0xD800..0xDBFF) cut--
        return one.take(cut).trimEnd() + "…"
    }
}
