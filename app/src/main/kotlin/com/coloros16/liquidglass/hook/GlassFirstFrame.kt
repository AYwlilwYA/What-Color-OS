package com.coloros16.liquidglass.hook

internal object GlassFirstFrame {
    fun canUseHost(tag: String, attached: Boolean, width: Int, height: Int): Boolean =
        (tag == "notifCard" || tag == "swipe") && attached && width > 0 && height > 0

    fun canMatchBySize(tag: String): Boolean =
        tag != "notifCard" && tag != "swipe" && tag != "seedling"

    fun overlapsSource(
        left: Float, top: Float, right: Float, bottom: Float,
        width: Float, height: Float,
    ): Boolean =
        left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite() &&
            maxOf(left, 0f) < minOf(right, width) && maxOf(top, 0f) < minOf(bottom, height)
}
