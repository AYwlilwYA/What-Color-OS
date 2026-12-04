package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.StageRenderSnapshot
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StageRenderSnapshotTest {

    @Test
    fun defaultsAreNeutral() {
        val s = StageRenderSnapshot()
        assertEquals("", s.styleId)
        assertEquals(SceneState.HOME, s.state)
        assertNull(s.edge)
        assertEquals(0f, s.t, 1e-6f)
        assertEquals(1f, s.wallpaperScale, 1e-6f)
        assertEquals(1f, s.contentAlpha, 1e-6f)
        assertEquals(0.5f, s.clock.centerX, 1e-6f)
        assertEquals(0f, s.clock.alpha, 1e-6f)
    }

    @Test
    fun resetRestoresEveryField() {
        val s = StageRenderSnapshot()
        s.styleId = "aod.sail"
        s.state = SceneState.AOD
        s.edge = TransitionEdge.LOCK_TO_AOD
        s.t = 0.42f
        s.wallpaperScale = 1.12f
        s.dim = 0.3f
        s.aodAlpha = 0.8f
        s.spinDeg = -45f
        s.allowDynamic = true
        s.colorMix = 0.5f
        s.contentAlpha = 0.2f
        s.clock.centerX = 0.13f
        s.clock.centerY = 0.025f
        s.clock.scale = 0.16f
        s.clock.stretchX = 1.2f
        s.clock.stretchY = 0.8f
        s.clock.alpha = 1f
        s.clock.rotationDeg = 9f
        s.reset()
        assertEquals("", s.styleId)
        assertEquals(SceneState.HOME, s.state)
        assertNull(s.edge)
        assertEquals(0f, s.t, 1e-6f)
        assertEquals(1f, s.wallpaperScale, 1e-6f)
        assertEquals(0f, s.dim, 1e-6f)
        assertEquals(0f, s.aodAlpha, 1e-6f)
        assertEquals(0f, s.spinDeg, 1e-6f)
        assertEquals(false, s.allowDynamic)
        assertEquals(0f, s.colorMix, 1e-6f)
        assertEquals(1f, s.contentAlpha, 1e-6f)
        assertEquals(0.5f, s.clock.centerX, 1e-6f)
        assertEquals(0.5f, s.clock.centerY, 1e-6f)
        assertEquals(1f, s.clock.scale, 1e-6f)
        assertEquals(0f, s.clock.alpha, 1e-6f)
    }

    @Test
    fun copyFromIsDeepForClockPose() {
        val src = StageRenderSnapshot()
        src.styleId = "aod.wallpaper"
        src.state = SceneState.LOCK
        src.edge = TransitionEdge.LOCK_TO_HOME
        src.t = 0.7f
        src.clock.centerX = 0.22f
        src.clock.centerY = 0.025f
        src.clock.alpha = 0.5f
        val dst = StageRenderSnapshot()
        dst.copyFrom(src)
        assertEquals("aod.wallpaper", dst.styleId)
        assertEquals(SceneState.LOCK, dst.state)
        assertEquals(TransitionEdge.LOCK_TO_HOME, dst.edge)
        assertEquals(0.7f, dst.t, 1e-6f)
        assertEquals(0.22f, dst.clock.centerX, 1e-6f)
        assertEquals(0.5f, dst.clock.alpha, 1e-6f)
        src.clock.centerX = 0.9f
        src.clock.alpha = 0f
        assertEquals("副本不得跟随源变化", 0.22f, dst.clock.centerX, 1e-6f)
        assertEquals(0.5f, dst.clock.alpha, 1e-6f)
    }

    @Test
    fun reusedInstanceOverwritesAllFields() {
        val s = StageRenderSnapshot()
        s.clock.centerX = 0.9f
        s.clock.alpha = 1f
        s.reset()
        s.state = SceneState.AOD
        s.edge = TransitionEdge.HOME_TO_AOD
        s.t = 0.1f
        assertTrue(s.clock.alpha == 0f)
        assertEquals(SceneState.AOD, s.state)
        assertEquals(TransitionEdge.HOME_TO_AOD, s.edge)
    }
}
