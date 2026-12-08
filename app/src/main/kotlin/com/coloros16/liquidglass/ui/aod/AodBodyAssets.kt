package com.coloros16.liquidglass.ui.aod

import com.coloros16.liquidglass.engine.Scene3DKind

/** 息屏球体按场景种类取贴图：行星只有反照率，月球另有法线。 */
object AodBodyAssets {

    fun albedoOf(kind: Scene3DKind): String? = when (kind) {
        Scene3DKind.MOON -> "wallpaper/moon_albedo.webp"
        Scene3DKind.EARTH -> "wallpaper/earth_day.webp"
        Scene3DKind.MARS -> "wallpaper/mars_day.webp"
        Scene3DKind.SATURN -> "wallpaper/saturn_day.webp"
        else -> null
    }

    fun normalOf(kind: Scene3DKind): String? =
        if (kind == Scene3DKind.MOON) "wallpaper/moon_normal.webp" else null
}
