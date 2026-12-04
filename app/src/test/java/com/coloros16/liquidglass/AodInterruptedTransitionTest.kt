package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SailLensMotion
import com.coloros16.liquidglass.engine.TransitionClock
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.WallpaperZoomSettle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AodInterruptedTransitionTest {
    @Test fun reversingStartsOnTheExactSameSample() {
        var now = 0L
        val clock = TransitionClock { now }
        val edge = TransitionEdge.AOD_TO_LOCK
        clock.play(edge, 1000)
        now = 630
        assertTrue(clock.advance())
        val sample = clock.state()
        clock.play(edge, 1000, sample.t, to = 0f)
        assertEquals(sample.edge, clock.state().edge)
        assertEquals(sample.t, clock.state().t, 0f)
        now += 100
        assertTrue(clock.advance())
        assertEquals(0.53f, clock.state().t, 1e-6f)
        now += 530
        assertFalse(clock.advance())
        assertEquals(0f, clock.state().t, 0f)
    }

    @Test fun bothDesktopEdgesMeetTheirStaticZoom() {
        val out = TransitionEdge.LOCK_TO_HOME
        val back = TransitionEdge.HOME_TO_LOCK
        assertEquals(1.1f, WallpaperZoomSettle.edgeZoom(out, 0f, 1.1f), 1e-6f)
        assertEquals(1f, WallpaperZoomSettle.edgeZoom(out, 1f, 1.1f), 1e-6f)
        assertEquals(1f, WallpaperZoomSettle.edgeZoom(back, 0f, 1.1f), 1e-6f)
        assertEquals(1.1f, WallpaperZoomSettle.edgeZoom(back, 1f, 1.1f), 1e-6f)
        assertTrue(WallpaperZoomSettle.edgeZoom(out, 0.5f, 1.1f) in 1.04f..1.06f)
    }

    @Test fun desktopEdgesNeverPaintTheAodLens() {
        for (edge in listOf(TransitionEdge.LOCK_TO_HOME, TransitionEdge.HOME_TO_LOCK)) {
            for (t in listOf(0f, 0.5f, 1f)) {
                assertEquals(0f, SailLensMotion.wallpaperVisibility(edge, t, 1f), 0f)
            }
        }
    }

    @Test fun sailPictureRegistersBeforeItYieldsToWallpaper() {
        val fadeFrom = SailLensMotion.EXIT_FADE_FROM
        for (edge in listOf(TransitionEdge.AOD_TO_LOCK, TransitionEdge.AOD_TO_HOME)) {
            val t = 0.86f
            val a = SailLensMotion.wallpaperAlignment(edge, t)
            val pose = SailLensMotion.Pose()
            val expanded = SailLensMotion.expandedScale(2f)
            SailLensMotion.sample(edge, t, 0.49f, 0.435f, expanded, pose, spinDeg = -287f)
            SailLensMotion.alignWallpaperPose(pose, a)
            assertEquals(0f, SailLensMotion.wallpaperAngle(-287f, a), 1e-5f)
            assertEquals(0.5f, pose.centerX, 1e-5f)
            assertEquals(0.5f, pose.centerY, 1e-5f)
            assertEquals(expanded, pose.scale, 1e-5f)
            assertEquals(0.5f / 1.1f, SailLensMotion.wallpaperSampleZoom(pose.scale, 1.1f, a), 1e-5f)
            assertTrue("淡出起点镜片已基本配准", SailLensMotion.wallpaperAlignment(edge, fadeFrom) >= 0.98f)
            assertEquals(1f, SailLensMotion.wallpaperVisibility(edge, fadeFrom, 0f), 1e-5f)
            assertTrue(
                "窗口内必须真的开始淡出",
                SailLensMotion.wallpaperVisibility(edge, (fadeFrom + 1f) / 2f, 1f) < 0.9f,
            )
            assertEquals(0f, SailLensMotion.wallpaperVisibility(edge, 1f, 1f), 1e-5f)
        }
    }
}
