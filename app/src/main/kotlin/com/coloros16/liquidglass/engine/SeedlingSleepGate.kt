package com.coloros16.liquidglass.engine

internal object SeedlingSleepGate {
    // 息屏转场早于灭屏广播，确认已回到可交互场景后才放行
    fun waitForDisplay(
        pending: Boolean,
        edge: TransitionEdge?,
        interactive: Boolean,
        locked: Boolean,
    ): Boolean = when {
        edge?.to == SceneState.AOD -> true
        !pending -> false
        !interactive -> true
        edge == null -> locked
        else -> false
    }
}
