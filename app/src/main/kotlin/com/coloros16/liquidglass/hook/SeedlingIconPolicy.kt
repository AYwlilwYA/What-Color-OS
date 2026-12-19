package com.coloros16.liquidglass.hook

internal object SeedlingIconPolicy {
    const val EDGE = 128
    const val MAX_BYTES = 256 * 1024

    fun sampleSize(width: Int, height: Int): Int? {
        if (width !in 1..2048 || height !in 1..2048) return null
        var sample = 1
        while (maxOf(width, height) > EDGE * sample) sample *= 2
        return sample
    }

    data class Cells(val left: Any? = null, val right: Any? = null)

    // 按显式位置取图，未知多图模板不猜测左右顺序。
    fun imageCells(map: Map<*, *>?): Cells {
        if (map == null || map.isEmpty() || map.size > 32) return Cells()
        var left: Any? = null
        var right: Any? = null
        var generic: Any? = null
        var leftCount = 0
        var rightCount = 0
        var genericCount = 0
        for ((name, image) in map) {
            if (name !is String || name.length > 48 || image == null) continue
            when (name.lowercase().replace("_", "").replace("-", "")) {
                "left", "lefticon", "iconleft", "leftimage", "starticon", "firsticon" -> {
                    left = image
                    leftCount++
                }
                "right", "righticon", "iconright", "rightimage", "endicon", "lasticon",
                "trailingicon", "statusicon", "toprighticon" -> {
                    right = image
                    rightCount++
                }
                "icon", "image", "appicon", "smallicon", "logo" -> {
                    generic = image
                    genericCount++
                }
            }
        }
        return Cells(
            left.takeIf { leftCount == 1 } ?: generic.takeIf { genericCount == 1 },
            right.takeIf { rightCount == 1 },
        )
    }
}
