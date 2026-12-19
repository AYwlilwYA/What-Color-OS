package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class MoonContinuityTest {
    private val light = floatArrayOf(0f, 0f, -1f)

    @Test fun lateSystemPumpDoesNotPullBackAnUnlockAlreadyInProgress() {
        val clock = TransitionClock { 1000L }
        val edge = TransitionEdge.LOCK_TO_HOME
        clock.play(edge, 1000L, source = ClockSource.INTERNAL_TIMELINE)
        clock.advance(1498L)
        clock.acceptSystemProgress(edge, 0.330f)
        clock.acceptSystemProgress(edge, 0.475f)
        assertEquals(0.498f, clock.state().t, 0.0001f)
        assertTrue(clock.state().playing)
        clock.acceptSystemProgress(edge, 0.56f)
        clock.acceptSystemProgress(edge, 0.60f)
        assertEquals(ClockSource.SYSTEM_PUMP, clock.state().source)
        clock.acceptSystemProgress(edge, 0.43f)
        assertEquals(0.43f, clock.state().t, 0f)
        clock.acceptSystemProgress(TransitionEdge.HOME_TO_LOCK, 0.10f)
        assertEquals(TransitionEdge.HOME_TO_LOCK, clock.state().edge)
    }

    @Test fun previewCoversAllSixEdgesWithExactEndpoints() {
        val out = MoonSceneHandoff.Sample()
        val ref = MoonSceneHandoff.Sample()
        for (edge in TransitionEdge.values()) {
            for (p in listOf(0f, 1f)) {
                val state = if (p == 0f) edge.from else edge.to
                MoonSceneHandoff.preview(state, edge, p, 3, 2, light, out)
                MoonSceneHandoff.preview(state, null, 0f, 3, 2, light, ref)
                assertArrayEquals(ref.pose.pos, out.pose.pos, 0f)
                assertArrayEquals(ref.pose.light, out.pose.light, 0f)
                assertArrayEquals(ref.pose.euler, out.pose.euler, 0f)
                assertEquals(ref.fovDeg, out.fovDeg, 0f)
            }
            for (i in 1..99) {
                MoonSceneHandoff.preview(edge.to, edge, i / 100f, 3, 2, light, out)
                assertTrue(out.pose.pos.all { it.isFinite() })
                assertTrue(out.fovDeg in 9.9f..18.1f)
            }
        }
    }

    @Test fun sleepLastFrameMatchesStaticAndHiddenWallpaper() {
        for (edge in listOf(TransitionEdge.LOCK_TO_AOD, TransitionEdge.HOME_TO_AOD)) {
            val driver = MoonSceneDriver(random = Random(1))
            driver.reset(edge.from)
            val landing = driver.landingIndex()
            driver.retarget(SceneState.AOD, false)
            val handoff = MoonSceneHandoff.Sample()
            for (step in 0..10) {
                if (step > 0) driver.advance(50L)
                assertTrue(MoonSceneHandoff.sample(edge, step / 10f, landing, landing, light, handoff))
                assertArrayEquals(driver.moonPose().pos, handoff.pose.pos, 0.0001f)
                assertEquals(driver.pose().fovDeg, handoff.fovDeg, 0.0001f)
            }
            val end = MoonSceneLanding.Pose()
            MoonSceneLanding.target(SceneState.AOD, -1, light, end)
            assertArrayEquals(end.pos, handoff.pose.pos, 0.0001f)
            assertEquals(MoonSceneCamera.FOV_AOD, handoff.fovDeg, 0.0001f)
        }
    }

    @Test fun flightInterruptedBySleepOrLockRetainsDisplayedPose() {
        for (target in listOf(SceneState.AOD, SceneState.LOCK)) {
            for (ms in listOf(115L, 500L, 775L, 1250L)) {
                val driver = MoonSceneDriver(random = Random(2))
                driver.reset(SceneState.LOCK)
                driver.retarget(SceneState.HOME, false)
                driver.advance(ms)
                val z = driver.pose().z
                val fov = driver.pose().fovDeg
                val pos = driver.moonPose().pos.copyOf()
                driver.retarget(target, false)
                assertEquals(z, driver.pose().z, 0.0001f)
                assertEquals(fov, driver.pose().fovDeg, 0.0001f)
                assertArrayEquals(pos, driver.moonPose().pos, 0.0001f)
                driver.advance(MoonSceneLanding.LAND_MS)
                assertEquals(MoonSceneCamera.fovOf(target), driver.pose().fovDeg, 0.0001f)
            }
        }
    }

    @Test fun quickUnlockDoesNotFlyAwayFromHalfFinishedLockEntry() {
        val driver = MoonSceneDriver(random = Random(1))
        driver.reset(SceneState.AOD)
        driver.retarget(SceneState.LOCK, false)
        driver.advance(120L)
        val pos = driver.moonPose().pos.copyOf()
        driver.retarget(SceneState.HOME, false)
        assertArrayEquals(pos, driver.moonPose().pos, 0f)
        assertFalse(driver.flyRunning())
        driver.advance(MoonSceneLanding.LAND_MS)
        assertEquals(MoonSceneCamera.FOV_HOME, driver.pose().fovDeg, 0f)
    }

    @Test fun reverseAndRelayCarryTheVisibleSphereOnlyUntilHandoffCompletes() {
        for (edge in listOf(TransitionEdge.LOCK_TO_AOD, TransitionEdge.LOCK_TO_HOME, TransitionEdge.AOD_TO_HOME)) {
            val track = MoonSceneHandoff.Track()
            assertTrue(track.update(TransitionEdge.AOD_TO_LOCK, 0.45f, 0.6f, 3, 1, light))
            val pos = track.frame.pose.pos.copyOf()
            val fov = track.frame.fovDeg
            val reverse = edge == TransitionEdge.LOCK_TO_AOD
            val start = if (reverse) 0.55f else 0f
            val alpha = if (edge.from == SceneState.AOD) 1f else 0f
            assertTrue(track.update(edge, start, alpha, 5, 2, light))
            assertArrayEquals(pos, track.frame.pose.pos, 0.0001f)
            assertEquals(fov, track.frame.fovDeg, 0.0001f)
            assertEquals(0.6f, track.alpha, 0.0001f)
            val end = if (reverse) 1f else 0f
            track.update(edge, 1f, end, 5, 2, light)
            assertEquals(end, track.alpha, 0f)
            track.reset()
            assertFalse(track.update(TransitionEdge.LOCK_TO_HOME, 0f, 0f, 5, 2, light))
        }
    }
}
