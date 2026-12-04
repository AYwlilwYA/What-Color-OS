package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonSceneDriver
import com.coloros16.liquidglass.engine.MoonSceneHandoff
import com.coloros16.liquidglass.engine.MoonSceneLanding
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 息屏月球交接契约：边内位姿必须等于壁纸同一时刻的弹簧位姿，落地点下标夹紧。
 */
class MoonSceneHandoffContractTest {

    private val light = floatArrayOf(0f, 0f, -1f)

    @Test
    fun aodToLockStartsAtAodPose() {
        val s = sample(TransitionEdge.AOD_TO_LOCK, 0f)
        assertArrayEquals(aodPos(), s.pose.pos, 1e-6f)
        assertArrayEquals(MoonSceneCamera.START_MOON_EULER, s.pose.euler, 1e-4f)
        assertEquals(MoonSceneCamera.FOV_AOD, s.fovDeg, 1e-4f)
    }

    @Test
    fun aodToLockMatchesWallpaperSpringAtEdgeEnd() {
        val s = sample(TransitionEdge.AOD_TO_LOCK, 1f, lockIndex = 6)
        val expected = expectedPose(SceneState.AOD, SceneState.LOCK, -1, 6, TransitionEdge.AOD_TO_LOCK, 1f)
        assertArrayEquals(expected.first.pos, s.pose.pos, 1e-5f)
        assertArrayEquals(expected.first.euler, s.pose.euler, 1e-4f)
        assertEquals(expected.second, s.fovDeg, 1e-4f)
    }

    @Test
    fun lockToAodStartsAtLockPose() {
        val s = sample(TransitionEdge.LOCK_TO_AOD, 0f, lockIndex = 9)
        assertArrayEquals(MoonSceneCamera.LOCK_PHRASES[9].data, s.pose.pos, 1e-5f)
        assertArrayEquals(MoonSceneCamera.LOCK_PHRASES[9].moonRot, s.pose.euler, 1e-4f)
        assertEquals(MoonSceneCamera.FOV_LOCK, s.fovDeg, 1e-4f)
    }

    @Test
    fun homeEdgesUseHomeIndex() {
        val s = sample(TransitionEdge.AOD_TO_HOME, 0f, homeIndex = 3)
        val expected = expectedPose(SceneState.AOD, SceneState.HOME, -1, 3, TransitionEdge.AOD_TO_HOME, 0f)
        assertArrayEquals(expected.first.pos, s.pose.pos, 1e-5f)
        val mid = sample(TransitionEdge.HOME_TO_AOD, 0f, homeIndex = 4)
        assertArrayEquals(MoonSceneCamera.HOME_PHRASES[4].data, mid.pose.pos, 1e-5f)
    }

    @Test
    fun outOfRangeIndexClampsToTableEnd() {
        val s = sample(TransitionEdge.AOD_TO_LOCK, 0.5f, lockIndex = 999)
        val expected = expectedPose(
            SceneState.AOD, SceneState.LOCK, -1,
            MoonSceneCamera.LOCK_PHRASES.size - 1, TransitionEdge.AOD_TO_LOCK, 0.5f,
        )
        assertArrayEquals(expected.first.pos, s.pose.pos, 1e-5f)
    }

    @Test
    fun lockHomeEdgesDoNotHandoff() {
        val out = MoonSceneHandoff.Sample()
        assertFalse(MoonSceneHandoff.sample(TransitionEdge.LOCK_TO_HOME, 0.5f, 0, 0, light, out))
        assertFalse(MoonSceneHandoff.sample(TransitionEdge.HOME_TO_LOCK, 0.5f, 0, 0, light, out))
    }

    @Test
    fun fovFollowsWallpaperStateBlend() {
        val s = sample(TransitionEdge.AOD_TO_LOCK, 0.72f, lockIndex = 2)
        val f = MoonSceneLanding.springFraction(
            (0.72f * SystemSceneMotion.durationOf(TransitionEdge.AOD_TO_LOCK)) / MoonSceneLanding.LAND_MS,
        )
        val value = MoonSceneCamera.STATE_AOD +
            (MoonSceneCamera.STATE_LOCK - MoonSceneCamera.STATE_AOD) * f
        assertEquals(MoonSceneCamera.fovAt(value), s.fovDeg, 1e-4f)
    }

    @Test
    fun aodEntryPrePicksLockLandingAndLockConsumesIt() {
        val d = MoonSceneDriver(random = Random(7))
        d.reset(SceneState.AOD)
        val pending = d.pendingLockLandingIndex()
        assertTrue("进息屏必须先抽好锁屏落点: $pending", pending in 0 until MoonSceneCamera.LOCK_PHRASES.size)
        d.retarget(SceneState.LOCK, snap = true)
        assertEquals("进锁屏必须消费预抽落点", pending, d.landingIndex())
        assertEquals(-1, d.pendingLockLandingIndex())
    }

    @Test
    fun lockToAodReusesCurrentLockLanding() {
        val d = MoonSceneDriver(random = Random(11))
        d.reset(SceneState.LOCK)
        val lock = d.landingIndex()
        d.retarget(SceneState.AOD, snap = true)
        assertEquals("锁屏进息屏必须沿用当前落点", lock, d.pendingLockLandingIndex())
        d.retarget(SceneState.LOCK, snap = true)
        assertEquals(lock, d.landingIndex())
    }

    private fun sample(
        edge: TransitionEdge,
        t: Float,
        lockIndex: Int = 0,
        homeIndex: Int = 0,
    ): MoonSceneHandoff.Sample {
        val out = MoonSceneHandoff.Sample()
        assertTrue(MoonSceneHandoff.sample(edge, t, lockIndex, homeIndex, light, out))
        return out
    }

    private fun expectedPose(
        fromState: SceneState,
        toState: SceneState,
        fromIndex: Int,
        toIndex: Int,
        edge: TransitionEdge,
        t: Float,
    ): Pair<MoonSceneLanding.Pose, Float> {
        val from = MoonSceneLanding.Pose()
        val to = MoonSceneLanding.Pose()
        val out = MoonSceneLanding.Pose()
        MoonSceneLanding.target(fromState, fromIndex, light, from)
        MoonSceneLanding.target(toState, toIndex, light, to)
        val f = MoonSceneLanding.springFraction(
            (t * SystemSceneMotion.durationOf(edge)) / MoonSceneLanding.LAND_MS,
        )
        MoonSceneLanding.lerpPose(from, to, f, out)
        val fromValue = MoonSceneCamera.stateValueOf(fromState)
        val toValue = MoonSceneCamera.stateValueOf(toState)
        return out to MoonSceneCamera.fovAt(fromValue + (toValue - fromValue) * f)
    }

    private fun aodPos(): FloatArray = floatArrayOf(
        0f,
        MoonSceneCamera.MOON_AOD_Y[MoonSceneCamera.AOD_REST_PHASE],
        MoonSceneCamera.MOON_Z,
    )
}
