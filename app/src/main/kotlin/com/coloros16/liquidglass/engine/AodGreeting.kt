package com.coloros16.liquidglass.engine

object AodGreeting {
    const val DEFAULT = "晚安，好梦"
    const val MAX_LINE = 24

    fun validate(raw: String): String? {
        val lines = raw.trim().lines().map { it.trim() }
        if (lines.size > 2 || lines.any { it.isBlank() || it.codePointCount(0, it.length) > MAX_LINE }) return null
        return lines.joinToString("\n")
    }

    fun display(raw: String) = validate(raw) ?: DEFAULT
}
