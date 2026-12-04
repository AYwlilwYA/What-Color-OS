package com.coloros16.liquidglass.engine.effect

import com.coloros16.liquidglass.engine.SceneState

/**
 * 液态效果减弱：把液态特殊效果（`lock.sp.liquid`）的强度按状态打折。
 *
 * 只认液态特殊效果，其余效果原样；息屏与锁屏各有独立开关。
 * 减弱系数与安全态减弱同档（spec/165 §15.10 的 0.25），保证「减弱」在全模块一个口径。
 */
object GlassWeakPolicy {

    /** 减弱后的强度系数：0.25 = 保留四分之一强度。 */
    const val WEAK_SCALE = 0.25f

    /** 该状态下的开关是否打开；桌面不参与。 */
    fun enabledFor(state: SceneState, aodWeak: Boolean, lockWeak: Boolean): Boolean = when (state) {
        SceneState.AOD -> aodWeak
        SceneState.LOCK -> lockWeak
        SceneState.HOME -> false
    }

    /**
     * 求该状态下的特殊效果强度。
     *
     * 非液态效果或开关未开时原样返回；减弱只在液态效果上生效。
     */
    fun intensity(
        state: SceneState,
        specialId: String?,
        intensity: Float,
        aodWeak: Boolean,
        lockWeak: Boolean,
    ): Float {
        if (specialId != EffectCatalog.LOCK_SP_LIQUID) return intensity
        if (!enabledFor(state, aodWeak, lockWeak)) return intensity
        return intensity * WEAK_SCALE
    }
}
