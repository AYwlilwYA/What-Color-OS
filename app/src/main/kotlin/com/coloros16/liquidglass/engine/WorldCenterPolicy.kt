package com.coloros16.liquidglass.engine

data class ContentAnchor(val centerX: Float, val centerY: Float)

/**
 * 世界层圆心（镜片中心 / 照片展开起点）：固定取样式锚点。
 *
 * 内容构图与时钟是两个独立编辑对象，圆心不取时钟的有效位（样式锚点 + 用户偏移），
 * 否则挪动时钟会把镜片与照片一起带走，交接时内容跟着位移。
 */
object WorldCenterPolicy {

    /** 镜片圆心的样式缺省值。 */
    const val LENS_X = 0.5f
    const val LENS_Y = 0.6f

    /** 照片圆心的样式缺省值。 */
    const val PHOTO_X = 0.5f
    const val PHOTO_Y = 0.435f

    /** 镜片圆心：样式锚点，锚点缺失取缺省。 */
    fun lensCenter(anchor: ContentAnchor?): Pair<Float, Float> =
        (anchor?.centerX ?: LENS_X) to (anchor?.centerY ?: LENS_Y)

    /** 照片圆心：样式锚点，锚点缺失取缺省。 */
    fun photoCenter(anchor: ContentAnchor?): Pair<Float, Float> =
        (anchor?.centerX ?: PHOTO_X) to (anchor?.centerY ?: PHOTO_Y)
}
