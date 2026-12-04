package com.coloros16.liquidglass.engine

/**
 * 一帧渲染输入：真机舞台与 App 预览共用的唯一数据模型。
 *
 * 复用同一个实例逐帧改写，禁止在帧回调里新建对象。
 */
class StageRenderSnapshot {

    var styleId: String = ""
    var state: SceneState = SceneState.HOME
    var edge: TransitionEdge? = null
    var t: Float = 0f
    var wallpaperScale: Float = 1f
    var dim: Float = 0f
    var aodAlpha: Float = 0f
    var spinDeg: Float = 0f
    var allowDynamic: Boolean = false
    var colorMix: Float = 0f
    var contentAlpha: Float = 1f
    val clock: ClockPose = ClockPose()

    fun reset() {
        styleId = ""
        state = SceneState.HOME
        edge = null
        t = 0f
        wallpaperScale = 1f
        dim = 0f
        aodAlpha = 0f
        spinDeg = 0f
        allowDynamic = false
        colorMix = 0f
        contentAlpha = 1f
        clock.reset()
    }

    fun copyFrom(other: StageRenderSnapshot) {
        styleId = other.styleId
        state = other.state
        edge = other.edge
        t = other.t
        wallpaperScale = other.wallpaperScale
        dim = other.dim
        aodAlpha = other.aodAlpha
        spinDeg = other.spinDeg
        allowDynamic = other.allowDynamic
        colorMix = other.colorMix
        contentAlpha = other.contentAlpha
        clock.copyFrom(other.clock)
    }

    /** 自绘时钟姿态；与 ClockAnchor 同字段但独立可变，避免逐帧复制锚点对象。 */
    class ClockPose {
        var centerX: Float = 0.5f
        var centerY: Float = 0.5f
        var scale: Float = 1f
        var stretchX: Float = 1f
        var stretchY: Float = 1f
        var alpha: Float = 0f
        var rotationDeg: Float = 0f

        fun reset() {
            centerX = 0.5f
            centerY = 0.5f
            scale = 1f
            stretchX = 1f
            stretchY = 1f
            alpha = 0f
            rotationDeg = 0f
        }

        fun copyFrom(other: ClockPose) {
            centerX = other.centerX
            centerY = other.centerY
            scale = other.scale
            stretchX = other.stretchX
            stretchY = other.stretchY
            alpha = other.alpha
            rotationDeg = other.rotationDeg
        }
    }
}
