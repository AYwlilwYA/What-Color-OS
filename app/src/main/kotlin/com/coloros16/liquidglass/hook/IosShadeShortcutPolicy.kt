package com.coloros16.liquidglass.hook

internal object IosShadeShortcutPolicy {
    // 保留图标与系统圆底的固有尺寸比例。
    fun edge(diameter: Int, circle: Int, icon: Int): Int {
        if (diameter <= 0 || circle <= 0 || icon <= 0) return 0
        return ((diameter.toLong() * minOf(icon, circle) + circle / 2) / circle).toInt()
    }

    fun canLaunch(enabled: Boolean, visible: Boolean, locked: Boolean?) =
        enabled && visible && locked == false
}
