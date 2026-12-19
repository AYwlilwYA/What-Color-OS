package com.coloros16.liquidglass.engine

internal object GalaxyLight {
    // 仅在星点仍聚拢时增强细线亮度，展开成整幅照片前完全撤去。
    fun weight(photoId: Int, aodFraction: Float): Float {
        if (photoId != 5 || !aodFraction.isFinite()) return 0f
        val t = ((aodFraction - .55f) / .45f).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
