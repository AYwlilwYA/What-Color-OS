package com.coloros16.liquidglass.engine

/**
 * 月球落地点读取时机（纯 JVM）：边开始或同边重播时读一次，边内逐帧不读。
 *
 * 进度回退超过 [RESET_EPSILON] 视为同边重播；边清空或显式 [reset] 后，下一次同边也算新边。
 */
class MoonLandingGate {

    private var edge: TransitionEdge? = null
    private var t = 0f

    /** 本帧是否应重读落地点。 */
    fun due(next: TransitionEdge?, nextT: Float): Boolean {
        val e = next
        if (e == null) {
            reset()
            return false
        }
        val fire = e != edge || nextT + RESET_EPSILON < t
        edge = e
        t = nextT
        return fire
    }

    /** 清空已记录的边，下一次调用必然触发。 */
    fun reset() {
        edge = null
        t = 0f
    }

    private companion object {
        const val RESET_EPSILON = 0.25f
    }
}
