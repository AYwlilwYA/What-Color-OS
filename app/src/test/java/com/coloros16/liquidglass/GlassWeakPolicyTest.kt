package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.effect.EffectCatalog
import com.coloros16.liquidglass.engine.effect.GlassWeakPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 液态效果减弱策略：只作用于液态特殊效果，息屏/锁屏各自独立。
 */
class GlassWeakPolicyTest {

    private fun i(
        state: SceneState,
        special: String?,
        intensity: Float = 0.8f,
        aod: Boolean = false,
        lock: Boolean = false,
    ): Float = GlassWeakPolicy.intensity(state, special, intensity, aod, lock)

    @Test
    fun `息屏开关只打息屏液态`() {
        assertEquals(0.2f, i(SceneState.AOD, EffectCatalog.LOCK_SP_LIQUID, 0.8f, aod = true), 1e-6f)
        assertEquals(0.8f, i(SceneState.AOD, EffectCatalog.LOCK_SP_LIQUID, 0.8f, aod = false), 1e-6f)
        assertEquals("锁屏开关不管息屏", 0.8f, i(SceneState.AOD, EffectCatalog.LOCK_SP_LIQUID, 0.8f, lock = true), 1e-6f)
    }

    @Test
    fun `锁屏开关只打锁屏液态`() {
        assertEquals(0.2f, i(SceneState.LOCK, EffectCatalog.LOCK_SP_LIQUID, 0.8f, lock = true), 1e-6f)
        assertEquals("息屏开关不管锁屏", 0.8f, i(SceneState.LOCK, EffectCatalog.LOCK_SP_LIQUID, 0.8f, aod = true), 1e-6f)
    }

    @Test
    fun `非液态效果原样`() {
        for (id in listOf(
            EffectCatalog.LOCK_SP_LENTICULAR,
            EffectCatalog.LOCK_SP_FLASH_CARD,
            EffectCatalog.LOCK_SP_BOKEH,
            EffectCatalog.LOCK_SP_NONE,
            null,
        )) {
            assertEquals("$id 不该被打折", 0.8f, i(SceneState.AOD, id, 0.8f, aod = true), 1e-6f)
            assertEquals("$id 不该被打折", 0.8f, i(SceneState.LOCK, id, 0.8f, lock = true), 1e-6f)
        }
    }

    @Test
    fun `桌面不参与减弱`() {
        assertEquals(0.8f, i(SceneState.HOME, EffectCatalog.LOCK_SP_LIQUID, 0.8f, aod = true, lock = true), 1e-6f)
        assertFalse(GlassWeakPolicy.enabledFor(SceneState.HOME, true, true))
    }

    @Test
    fun `开关状态按面区分`() {
        assertTrue(GlassWeakPolicy.enabledFor(SceneState.AOD, true, false))
        assertFalse(GlassWeakPolicy.enabledFor(SceneState.AOD, false, true))
        assertTrue(GlassWeakPolicy.enabledFor(SceneState.LOCK, false, true))
        assertFalse(GlassWeakPolicy.enabledFor(SceneState.LOCK, true, false))
    }

    @Test
    fun `减弱系数与安全态同档`() {
        assertEquals(0.25f, GlassWeakPolicy.WEAK_SCALE, 0f)
        assertEquals(0.25f, i(SceneState.AOD, EffectCatalog.LOCK_SP_LIQUID, 1f, aod = true), 1e-6f)
    }
}
