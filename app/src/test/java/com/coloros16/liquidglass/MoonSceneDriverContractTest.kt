package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonSceneDriver
import com.coloros16.liquidglass.engine.MoonSceneLanding
import com.coloros16.liquidglass.engine.SceneCameraDriver
import com.coloros16.liquidglass.engine.SceneDriver
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SceneWorldLayout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 月球场景三态驱动契约：固定机位、视场角随状态量插值、收敛停帧、远面盖住星壳。
 */
class MoonSceneDriverContractTest {

    private fun settle(driver: SceneDriver, steps: Int = 400, dtMs: Long = 16L) {
        repeat(steps) { driver.advance(dtMs) }
    }

    @Test
    fun resetSnapsToAodTruth() {
        val d = MoonSceneDriver()
        d.reset(SceneState.AOD)
        assertEquals(SceneState.AOD, d.state)
        val p = d.pose()
        assertEquals(0f, p.x, 0f)
        assertEquals(0f, p.y, 0f)
        assertEquals(MoonSceneCamera.CAMERA_Z, p.z, 0f)
        assertEquals(180f, p.yawDeg, 1e-3f)
        assertEquals(0f, p.pitchDeg, 1e-3f)
        assertEquals(MoonSceneCamera.FOV_AOD, p.fovDeg, 1e-4f)
        assertEquals(1f, d.dark(), 0f)
        assertFalse("就位后不需要补帧", d.needsFrame())
    }

    @Test
    fun lockStateUsesMidFovAndBrightDark() {
        val d = MoonSceneDriver()
        d.reset(SceneState.LOCK)
        assertEquals(MoonSceneCamera.FOV_LOCK, d.pose().fovDeg, 1e-4f)
        assertEquals(0f, d.dark(), 0f)
        assertEquals(MoonSceneCamera.STATE_LOCK, d.current.state, 0f)
    }

    @Test
    fun retargetHomeZoomsInWithoutMovingCamera() {
        val d = MoonSceneDriver()
        d.reset(SceneState.AOD)
        assertTrue(d.retarget(SceneState.HOME, snap = false))
        assertTrue("换目标后必须继续出帧", d.needsFrame())
        settle(d)
        assertFalse("收敛后必须停帧", d.needsFrame())
        val p = d.pose()
        assertEquals(MoonSceneCamera.FOV_HOME, p.fovDeg, 0.01f)
        assertEquals(0f, p.x, 0f)
        assertEquals(0f, p.y, 0f)
        assertEquals(MoonSceneCamera.CAMERA_Z, p.z, 0f)
        assertEquals(180f, p.yawDeg, 1e-3f)
    }

    @Test
    fun transitionKeepsPositionAndDescendsFov() {
        val d = MoonSceneDriver()
        d.reset(SceneState.AOD)
        d.retarget(SceneState.HOME, snap = false)
        d.advance(16)
        val p = d.pose()
        val fov = p.fovDeg
        assertTrue("过渡首帧视场角必须已下降: $fov", fov < MoonSceneCamera.FOV_AOD)
        assertTrue("过渡首帧视场角不得越过目标: $fov", fov > MoonSceneCamera.FOV_HOME)
        assertEquals(0f, p.x, 0f)
        assertEquals(0f, p.y, 0f)
        assertEquals(MoonSceneCamera.CAMERA_Z, p.z, 0f)
    }

    @Test
    fun snapRetargetJumpsWithoutFrames() {
        val d = MoonSceneDriver()
        d.reset(SceneState.AOD)
        assertTrue(d.retarget(SceneState.HOME, snap = true))
        assertFalse("直落目标后不需要补帧", d.needsFrame())
        assertEquals(MoonSceneCamera.FOV_HOME, d.pose().fovDeg, 1e-4f)
    }

    @Test
    fun sameStateRetargetReportsNoChange() {
        val d = MoonSceneDriver()
        d.reset(SceneState.LOCK)
        assertFalse(d.retarget(SceneState.LOCK, snap = false))
    }

    @Test
    fun farPlaneCoversStarShellFromCamera() {
        val d = MoonSceneDriver()
        val need = SceneWorldLayout.STAR_RADIUS + abs(MoonSceneCamera.CAMERA_Z)
        assertTrue("远面 ${d.farPlane()} 必须盖住星壳最远点 $need", d.farPlane() > need)
    }

    @Test
    fun moonDriverHasNoBodyRotation() {
        val d = MoonSceneDriver()
        d.reset(SceneState.HOME)
        d.advance(16)
        assertEquals(0f, d.rot(), 0f)
    }

    @Test
    fun snowDriverStillImplementsTheSharedSurface() {
        val snow: SceneDriver = SceneCameraDriver()
        snow.reset(SceneState.AOD)
        val aodZ = snow.pose().z
        snow.retarget(SceneState.HOME, snap = false)
        settle(snow)
        assertFalse(snow.needsFrame())
        assertTrue("雪山驱动必须仍是推近机位", abs(snow.pose().z - aodZ) > 1f)
    }

    @Test
    fun fovInterpolatesBetweenStateAnchors() {
        assertEquals(MoonSceneCamera.FOV_AOD, MoonSceneCamera.fovAt(0f), 1e-4f)
        assertEquals(16.5f, MoonSceneCamera.fovAt(0.25f), 1e-4f)
        assertEquals(MoonSceneCamera.FOV_LOCK, MoonSceneCamera.fovAt(0.5f), 1e-4f)
        assertEquals(12.5f, MoonSceneCamera.fovAt(0.75f), 1e-4f)
        assertEquals(MoonSceneCamera.FOV_HOME, MoonSceneCamera.fovAt(1f), 1e-4f)
    }

    @Test
    fun fovClampsOutOfRangeState() {
        assertEquals(MoonSceneCamera.FOV_AOD, MoonSceneCamera.fovAt(-1f), 1e-4f)
        assertEquals(MoonSceneCamera.FOV_HOME, MoonSceneCamera.fovAt(2f), 1e-4f)
    }

    @Test
    fun moonRadiusMatchesMeshScale() {
        assertEquals(1f, MoonSceneCamera.MOON_RADIUS, 0f)
        assertEquals(1, MoonSceneCamera.AOD_REST_PHASE)
    }

    @Test
    fun aodRestPoseIsCenteredPhase() {
        val d = MoonSceneDriver()
        d.reset(SceneState.AOD)
        val pose = d.moonPose()
        assertEquals(0f, pose.pos[0], 0f)
        assertEquals(MoonSceneCamera.MOON_AOD_Y[MoonSceneCamera.AOD_REST_PHASE], pose.pos[1], 0f)
        assertEquals(MoonSceneCamera.MOON_Z, pose.pos[2], 0f)
        assertArrayEquals(MoonSceneCamera.START_MOON_EULER, pose.euler, 0f)
        assertArrayEquals(floatArrayOf(0f, 0f, -1f), pose.light, 0f)
        assertFalse(d.needsFrame())
    }

    @Test
    fun aodLightInjectionUpdatesRestingPose() {
        val d = MoonSceneDriver()
        d.reset(SceneState.AOD)
        d.setAodLight(0.866f, 0f, -0.5f)
        assertArrayEquals(floatArrayOf(0.866f, 0f, -0.5f), d.moonPose().light, 0f)
    }

    @Test
    fun lockLandingReachesTableTarget() {
        val d = MoonSceneDriver(random = Random(7))
        d.reset(SceneState.AOD)
        d.retarget(SceneState.LOCK, snap = false)
        settle(d)
        val index = d.landingIndex()
        assertTrue("锁屏落地点下标必须在表内: $index", index in 0 until MoonSceneCamera.LOCK_PHRASES.size)
        val phrase = MoonSceneCamera.LOCK_PHRASES[index]
        assertArrayEquals(phrase.data, d.moonPose().pos, 1e-4f)
        assertArrayEquals(phrase.moonRot, d.moonPose().euler, 1e-3f)
        assertEquals(1f, length(d.moonPose().light), 1e-3f)
    }

    @Test
    fun homeLandingReachesDefaultTarget() {
        val d = MoonSceneDriver()
        d.reset(SceneState.AOD)
        d.retarget(SceneState.HOME, snap = false)
        settle(d)
        assertEquals(MoonSceneLanding.HOME_DEFAULT_INDEX, d.landingIndex())
        assertArrayEquals(
            MoonSceneCamera.HOME_PHRASES[MoonSceneLanding.HOME_DEFAULT_INDEX].data,
            d.moonPose().pos,
            1e-4f,
        )
    }

    @Test
    fun landingTransitionTakesOneAndHalfSeconds() {
        val d = MoonSceneDriver()
        d.reset(SceneState.AOD)
        d.retarget(SceneState.HOME, snap = false)
        d.advance(1499)
        assertTrue("未到时长必须继续出帧", d.needsFrame())
        d.advance(1)
        assertFalse("到时必须停帧", d.needsFrame())
    }

    @Test
    fun landingTransitionMovesMoonTowardTarget() {
        val d = MoonSceneDriver()
        d.reset(SceneState.AOD)
        d.retarget(SceneState.HOME, snap = false)
        d.advance(750)
        val midZ = d.moonPose().pos[2]
        val targetZ = MoonSceneCamera.HOME_PHRASES[MoonSceneLanding.HOME_DEFAULT_INDEX].data[2]
        assertTrue("中段必须离开息屏位: $midZ", midZ < MoonSceneCamera.MOON_Z)
        assertTrue("中段不得越过目标: $midZ", midZ > targetZ)
        assertEquals(1f, length(d.moonPose().light), 1e-3f)
    }

    @Test
    fun snapRetargetJumpsToLandingPose() {
        val d = MoonSceneDriver()
        d.reset(SceneState.AOD)
        d.retarget(SceneState.LOCK, snap = true)
        assertFalse(d.needsFrame())
        assertArrayEquals(
            MoonSceneCamera.LOCK_PHRASES[d.landingIndex()].data,
            d.moonPose().pos,
            1e-4f,
        )
    }

    @Test
    fun resetLockUsesRandomLandingInRange() {
        val d = MoonSceneDriver(random = Random(11))
        d.reset(SceneState.LOCK)
        val index = d.landingIndex()
        assertTrue(index in 0 until MoonSceneCamera.LOCK_PHRASES.size)
        assertArrayEquals(MoonSceneCamera.LOCK_PHRASES[index].data, d.moonPose().pos, 1e-4f)
    }

    private fun length(v: FloatArray): Float = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
}
