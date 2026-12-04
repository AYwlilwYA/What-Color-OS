package com.coloros16.liquidglass.engine

/**
 * 覆盖舞台释放判定：覆盖窗口只为挂载时那一条边而存在，边没了必须撤。
 *
 * 同态子步骤（`aod-edge-samestate`）会把边短暂清成 null，立即撤会把仍在跑的边切断，
 * 所以「边清空」延时复核，「换边」立即撤。
 */
object StageOverlayReleasePolicy {

    enum class Action { NONE, AFTER_GRACE, NOW }

    fun onEdge(current: TransitionEdge?, overlay: TransitionEdge?): Action {
        if (overlay == null) return Action.NONE
        if (current == overlay) return Action.NONE
        return if (current == null) Action.AFTER_GRACE else Action.NOW
    }
}
