package com.coloros16.liquidglass.engine

import kotlin.math.PI
import kotlin.math.cos

/**
 * 镜片壁纸自转门：只有启航款、且息屏静止态或含息屏的四条边才转。
 *
 * 预览与 hook 共用同一判定，避免两侧各写一套导致真机在不该转的态上转。
 */
object AodSpinGate {

    /** 自转是否该推进。[isLens] 为当前样式是否镜片款，[edge] 为空表示静止态。 */
    fun active(allowDynamic: Boolean, isLens: Boolean, state: SceneState, edge: TransitionEdge?): Boolean {
        if (!allowDynamic || !isLens) return false
        if (edge == null) return state == SceneState.AOD
        return edge == TransitionEdge.AOD_TO_LOCK || edge == TransitionEdge.AOD_TO_HOME ||
            edge == TransitionEdge.LOCK_TO_AOD || edge == TransitionEdge.HOME_TO_AOD
    }

    /** 边内自转速度倍率：进息屏两条边按边进度加速 0→1，离场两条边维持满速。 */
    fun speedFactor(edge: TransitionEdge?, t: Float): Float = when (edge) {
        TransitionEdge.LOCK_TO_AOD, TransitionEdge.HOME_TO_AOD -> enterRamp(t)
        else -> 1f
    }

    /** 加速减速曲线（半余弦），0→1 单调，端点精确。 */
    fun enterRamp(progress: Float): Float {
        val x = progress.coerceIn(0f, 1f)
        return (0.5 * (1.0 - cos(PI * x))).toFloat()
    }

    /**
     * 息屏静止态帧链是否该逐帧：自转门开，或混色/照片倾斜幅度非零。
     *
     * 总闸开但三参数全零时画面不动，不该武装任何回调。
     * [tiltEnabled] 为当前样式是否消费照片倾斜：只有留光款动，其余照片款拿到该参数也不动。
     * [spinWindowRunning] 为自转起播窗口是否仍在推进；窗口结束后自转不再算作在动，
     * 混色与倾斜仍可各自维持帧链。
     */
    fun stillAnimating(
        allowDynamic: Boolean,
        isLens: Boolean,
        rotateSpeed: Float,
        colorMix: Float,
        photoTilt: Float,
        tiltEnabled: Boolean = false,
        spinWindowRunning: Boolean = true,
    ): Boolean {
        if (!allowDynamic) return false
        if (spinWindowRunning && active(allowDynamic, isLens, SceneState.AOD, null) && rotateSpeed > 0f) return true
        if (isLens && colorMix > 0f) return true
        return tiltEnabled && photoTilt > 0f
    }
}
