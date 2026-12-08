package com.coloros16.liquidglass.engine

/**
 * 舞台帧快照的唯一装配点：把样式、系统层采样、动态状态与时钟姿态写进 [StageRenderSnapshot]。
 *
 * 真机 V2 幕布与 App 预览共用同一份字段定义；渲染层只读快照，不再各自写死参数。
 */
object StageSnapshotEvaluator {

    /** 世界层/内容层基础字段：系统层采样 + 可见度与缩放。 */
    fun fillWorld(
        out: StageRenderSnapshot,
        styleId: String,
        state: SceneState,
        edge: TransitionEdge?,
        t: Float,
        layers: SystemSceneMotion.Layers,
        contentAlpha: Float,
        wallpaperScale: Float,
    ): StageRenderSnapshot {
        out.styleId = styleId
        out.state = state
        out.edge = edge
        out.t = t
        out.dim = layers.dim
        out.aodAlpha = layers.aodAlpha
        out.contentAlpha = contentAlpha
        out.wallpaperScale = wallpaperScale
        return out
    }

    /** 动态状态字段：开关、自转角与混色由求值方给真值，渲染侧不得再写死。 */
    fun fillWorldState(
        out: StageRenderSnapshot,
        allowDynamic: Boolean,
        spinDeg: Float,
        colorMix: Float,
    ): StageRenderSnapshot {
        out.allowDynamic = allowDynamic
        out.spinDeg = spinDeg
        out.colorMix = colorMix
        return out
    }

    /**
     * 照片类世界层字段：静止帧倾斜、帧对、取景裁切与月球落点。
     *
     * 与动态状态分开装配：这些值只随样式与配置变，边内不插值。
     */
    fun fillWorldPhoto(
        out: StageRenderSnapshot,
        tiltDeg: Float,
        framePair: Boolean,
        cropX: Float,
        cropY: Float,
        cropSize: Float,
        cropAngle: Float,
        moonLandingLock: Int,
        moonLandingHome: Int,
    ): StageRenderSnapshot {
        out.tiltDeg = tiltDeg
        out.framePair = framePair
        out.cropX = cropX
        out.cropY = cropY
        out.cropSize = cropSize
        out.cropAngle = cropAngle
        out.moonLandingLock = moonLandingLock
        out.moonLandingHome = moonLandingHome
        return out
    }

    /** 时钟姿态；无自绘钟时归零，避免沿用上一帧姿态。 */
    fun fillClock(out: StageRenderSnapshot, pose: ClockAnchor?) {
        if (pose == null) {
            out.clock.reset()
            return
        }
        out.clock.centerX = pose.centerX
        out.clock.centerY = pose.centerY
        out.clock.scale = pose.scale
        out.clock.stretchX = pose.stretchX
        out.clock.stretchY = pose.stretchY
        out.clock.alpha = pose.alpha
        out.clock.rotationDeg = pose.rotationDeg
        out.clock.tiltX = pose.tiltX
        out.clock.tiltY = pose.tiltY
        out.clock.perspective = pose.perspective
    }

    /** 时钟姿态（状态机可变形）：预览侧直接以当前姿态装配快照。 */
    fun fillClock(out: StageRenderSnapshot, pose: ClockPose) {
        out.clock.centerX = pose.centerX
        out.clock.centerY = pose.centerY
        out.clock.scale = pose.scale
        out.clock.stretchX = pose.stretchX
        out.clock.stretchY = pose.stretchY
        out.clock.alpha = pose.alpha
        out.clock.rotationDeg = pose.rotationDeg
        out.clock.tiltX = pose.tiltX
        out.clock.tiltY = pose.tiltY
        out.clock.perspective = pose.perspective
    }
}
