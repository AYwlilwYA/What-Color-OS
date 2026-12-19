package com.coloros16.liquidglass.hook

internal object PanelBackdropPolicy {
    fun keepNative(
        hostName: String?,
        displayWidth: Int, displayHeight: Int,
        width: Int, height: Int,
        mappedWidth: Float, mappedHeight: Float,
    ): Boolean {
        if (hostName?.contains("Scrim") == true) return true
        if (displayWidth <= 0 || displayHeight <= 0) return false
        val limitW = displayWidth * 0.9f
        val limitH = displayHeight * 0.9f
        return (width >= limitW && height >= limitH) ||
            (mappedWidth >= limitW && mappedHeight >= limitH)
    }
}
