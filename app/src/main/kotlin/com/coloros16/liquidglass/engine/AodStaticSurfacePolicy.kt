package com.coloros16.liquidglass.engine

/**
 * 静止落位面：宿主类名之外还看真实显示态。
 *
 * 宿主仍是息屏根、设备却已亮且没有息屏边在跑时，按息屏面继续落位会把自绘息屏钟、
 * 世界层盖到锁屏上；反过来，息屏边在跑或面板仍在 DOZE 时不许翻面，否则入息屏边末段会假翻转。
 */
object AodStaticSurfacePolicy {

    /**
     * @param host 宿主舞台按类名判出的面
     * @param held 换宿主等待期钉住的绘制面（优先于宿主与显示态）
     * @param edgeHitsAod 当前边是否以息屏为一端
     * @param awakeStable 设备已亮且该状态持续满稳定窗
     * @param displayDozing 面板处于 DOZE / DOZE_SUSPEND
     */
    fun resolve(
        host: SceneState,
        held: SceneState?,
        edgeHitsAod: Boolean,
        awakeStable: Boolean,
        displayDozing: Boolean,
    ): SceneState {
        // 换宿主等待期钉住的绘制面优先：那时设备已亮但必须继续出息屏画面，直到新边起播
        if (held != null) return held
        val base = host
        if (base != SceneState.AOD) return base
        if (edgeHitsAod) return base
        if (!awakeStable || displayDozing) return base
        return SceneState.LOCK
    }

    /** 边是否以息屏为一端：这类边的绘制面由 `layerForEdge` 选息屏层，落位面不参与。 */
    fun edgeHitsAod(edge: TransitionEdge?): Boolean =
        edge != null && (edge.from == SceneState.AOD || edge.to == SceneState.AOD)
}
