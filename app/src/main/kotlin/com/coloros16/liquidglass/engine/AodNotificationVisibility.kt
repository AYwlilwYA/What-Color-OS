package com.coloros16.liquidglass.engine

internal object AodNotificationVisibility {
    // 局部息屏独占画面，全景模式可沿用宿主共享的锁屏通知。
    fun factor(
        state: SceneState, edge: TransitionEdge?, partial: Boolean,
        panoramic: Boolean, bouncer: Boolean, lockAlpha: Float,
    ): Float = when {
        bouncer || (panoramic && !partial) -> 1f
        edge == null -> if (state == SceneState.AOD) 0f else 1f
        !AodStaticSurfacePolicy.edgeHitsAod(edge) -> 1f
        edge.from == SceneState.HOME || edge.to == SceneState.HOME -> 0f
        lockAlpha.isFinite() -> lockAlpha.coerceIn(0f, 1f)
        else -> 1f
    }

    // 系统在转场中接手属性时，以新值为基准，撤销时只恢复自己写过的值。
    class Multiplier {
        private var baseline = 1f
        private var written = Float.NaN

        fun apply(current: Float, factor: Float): Float {
            if (current != written) baseline = current
            written = baseline * factor
            return written
        }

        fun restore(current: Float): Float = if (current == written) baseline else current
    }
}
