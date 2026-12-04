package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.EffectCatalog
import com.coloros16.liquidglass.engine.effect.HomeMotion
import com.coloros16.liquidglass.engine.effect.IconEntranceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeMotionTest {
    private fun pose(id: String, timeMs: Long) = IconEntranceState().also {
        HomeMotion.iconEntrance(id, timeMs, 420f, 60f, it)
    }

    @Test fun foregroundAndBackgroundApproachOneFromOppositeDepths() {
        val fore = EffectCatalog.HOME_ICON_FOREGROUND_FLY
        val back = EffectCatalog.HOME_ICON_BACKGROUND_FLY
        assertTrue(pose(fore, 20L).scale > pose(fore, 200L).scale)
        assertTrue(pose(fore, 200L).scale > 1f)
        assertTrue(pose(back, 20L).scale < pose(back, 200L).scale)
        assertTrue(pose(back, 200L).scale < 1f)
    }

    @Test fun rotationMovesTheGridInAndSettles() {
        val id = EffectCatalog.HOME_ICON_ROTATE_FLY
        val start = pose(id, 0L)
        val mid = pose(id, 210L)
        val end = pose(id, 420L)
        assertEquals(-HomeMotion.ROTATE_FLY_DEG, start.rotationDeg, 1e-5f)
        assertTrue(mid.rotationDeg in start.rotationDeg..0f)
        assertTrue(mid.scale in start.scale..1f)
        assertEquals(0f, end.rotationDeg, 1e-5f)
        assertEquals(1f, end.scale, 1e-5f)
    }

    @Test fun dissolveChangesOnlyAlpha() {
        val id = EffectCatalog.HOME_ICON_CROSSFADE
        for (ms in 0L..420L step 20L) {
            val p = pose(id, ms)
            assertEquals(1f, p.scale, 1e-5f)
            assertEquals(0f, p.rotationDeg, 1e-5f)
            assertTrue(p.alpha in 0f..1f)
        }
    }

    @Test fun everyEffectEndsOnTheStaticGrid() {
        val effects = EffectCatalog.of(com.coloros16.liquidglass.engine.effect.EffectKind.HOME_ICON)
        for (effect in effects) {
            assertEquals(0f, pose(effect.id, 0L).alpha, 1e-5f)
            val end = pose(effect.id, 420L)
            assertEquals(1f, end.alpha, 1e-5f)
            assertEquals(1f, end.scale, 1e-5f)
            assertEquals(0f, end.rotationDeg, 1e-5f)
        }
    }
}
