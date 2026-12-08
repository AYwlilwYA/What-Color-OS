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

    /** 照片类世界层输入：静止帧倾斜、帧对、取景裁切与月球落点，与旧链同源。 */
    var tiltDeg: Float = 0f
    var framePair: Boolean = false
    var cropX: Float = 0.5f
    var cropY: Float = 0.5f
    var cropSize: Float = 1f
    var cropAngle: Float = 0f
    var moonLandingLock: Int = 0
    var moonLandingHome: Int = 0

    val clock: ClockPose = ClockPose()

    /** 系统层采样与转场参数：两侧渲染只认这一份，禁止各自持有实例。 */
    val layers: SystemSceneMotion.Layers = SystemSceneMotion.Layers()
    val params: TransitionParams = TransitionParams()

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
        tiltDeg = 0f
        framePair = false
        cropX = 0.5f
        cropY = 0.5f
        cropSize = 1f
        cropAngle = 0f
        moonLandingLock = 0
        moonLandingHome = 0
        clock.reset()
        layers.reset()
        params.reset()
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
        tiltDeg = other.tiltDeg
        framePair = other.framePair
        cropX = other.cropX
        cropY = other.cropY
        cropSize = other.cropSize
        cropAngle = other.cropAngle
        moonLandingLock = other.moonLandingLock
        moonLandingHome = other.moonLandingHome
        clock.copyFrom(other.clock)
        layers.copyFrom(other.layers)
        params.copyFrom(other.params)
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
        var tiltX: Float = 0f
        var tiltY: Float = 0f
        var perspective: Float = ClockPerspective.DEFAULT_DISTANCE

        fun reset() {
            centerX = 0.5f
            centerY = 0.5f
            scale = 1f
            stretchX = 1f
            stretchY = 1f
            alpha = 0f
            rotationDeg = 0f
            tiltX = 0f
            tiltY = 0f
            perspective = ClockPerspective.DEFAULT_DISTANCE
        }

        fun copyFrom(other: ClockPose) {
            centerX = other.centerX
            centerY = other.centerY
            scale = other.scale
            stretchX = other.stretchX
            stretchY = other.stretchY
            alpha = other.alpha
            rotationDeg = other.rotationDeg
            tiltX = other.tiltX
            tiltY = other.tiltY
            perspective = other.perspective
        }
    }
}
