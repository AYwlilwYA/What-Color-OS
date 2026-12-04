package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.CameraMatrices
import com.coloros16.liquidglass.engine.CameraPose
import com.coloros16.liquidglass.engine.Mat4
import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonSceneDriver
import com.coloros16.liquidglass.engine.SceneState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 月球场景解锁飞离段与桌面页镜头位移契约：时长、机位、视场角与映射真值。
 */
class MoonSceneFlyAwayContractTest {

    @Test
    fun flyAwayTruthMatchesVendor() {
        assertEquals(500L, MoonSceneCamera.FLY_AWAY_MS)
        assertEquals(1000L, MoonSceneCamera.FLY_COME_MS)
        assertEquals(14f, MoonSceneCamera.FOV_FLY_AWAY, 0f)
        assertEquals(-27f, MoonSceneCamera.CAMERA_Z_FLY, 0f)
        assertEquals(-22f, MoonSceneCamera.CAMERA_Z, 0f)
        assertEquals(0.25f, MoonSceneCamera.MAX_X_SHIFT, 0f)
        assertEquals(4000L, MoonSceneCamera.SHIFT_MS)
    }

    @Test
    fun lockToHomeFliesOutThenComesBack() {
        val d = MoonSceneDriver(random = Random(3))
        d.reset(SceneState.LOCK)
        assertEquals(MoonSceneCamera.CAMERA_Z, d.pose().z, 1e-4f)
        assertEquals(MoonSceneCamera.FOV_LOCK, d.pose().fovDeg, 1e-4f)

        d.retarget(SceneState.HOME, snap = false)
        d.advance(250)
        val midAway = d.pose()
        assertTrue("飞离段必须后拉: ${midAway.z}", midAway.z < MoonSceneCamera.CAMERA_Z)
        assertTrue("飞离段不得越过远端: ${midAway.z}", midAway.z > MoonSceneCamera.CAMERA_Z_FLY)
        assertTrue("飞离段视场角必须放大: ${midAway.fovDeg}", midAway.fovDeg > MoonSceneCamera.FOV_FLY_AWAY)
        assertTrue("飞离段视场角不得越过锁屏值: ${midAway.fovDeg}", midAway.fovDeg < MoonSceneCamera.FOV_LOCK)

        d.advance(250)
        val awayEnd = d.pose()
        assertEquals(MoonSceneCamera.CAMERA_Z_FLY, awayEnd.z, 1e-3f)
        assertEquals(MoonSceneCamera.FOV_FLY_AWAY, awayEnd.fovDeg, 1e-3f)

        d.advance(500)
        val midCome = d.pose()
        assertTrue("回程必须前推: ${midCome.z}", midCome.z > MoonSceneCamera.CAMERA_Z_FLY)
        assertTrue("回程不得越过起始机位: ${midCome.z}", midCome.z < MoonSceneCamera.CAMERA_Z)
        assertTrue("回程视场角必须收缩: ${midCome.fovDeg}", midCome.fovDeg < MoonSceneCamera.FOV_FLY_AWAY)
        assertTrue("回程视场角不得越过桌面值: ${midCome.fovDeg}", midCome.fovDeg > MoonSceneCamera.FOV_HOME)

        d.advance(500)
        assertEquals(MoonSceneCamera.CAMERA_Z, d.pose().z, 1e-3f)
        assertEquals(MoonSceneCamera.FOV_HOME, d.pose().fovDeg, 1e-3f)
        assertFalse("飞离结束必须停帧", d.needsFrame())
    }

    @Test
    fun flyRunningReflectsTransitionLifecycle() {
        val d = MoonSceneDriver(random = Random(7))
        d.reset(SceneState.LOCK)
        assertFalse(d.flyRunning())
        d.retarget(SceneState.HOME, snap = false)
        assertTrue(d.flyRunning())
        d.advance(1499)
        assertTrue(d.flyRunning())
        d.advance(1)
        assertFalse(d.flyRunning())
    }

    @Test
    fun aodToHomeDoesNotFly() {
        val d = MoonSceneDriver()
        d.reset(SceneState.AOD)
        d.retarget(SceneState.HOME, snap = false)
        d.advance(250)
        assertEquals(MoonSceneCamera.CAMERA_Z, d.pose().z, 0f)
        d.advance(1250)
        assertEquals(MoonSceneCamera.CAMERA_Z, d.pose().z, 0f)
        assertEquals(MoonSceneCamera.FOV_HOME, d.pose().fovDeg, 1e-3f)
    }

    @Test
    fun snapToHomeDoesNotFly() {
        val d = MoonSceneDriver(random = Random(5))
        d.reset(SceneState.LOCK)
        d.retarget(SceneState.HOME, snap = true)
        assertFalse(d.needsFrame())
        assertEquals(MoonSceneCamera.CAMERA_Z, d.pose().z, 0f)
        assertEquals(MoonSceneCamera.FOV_HOME, d.pose().fovDeg, 1e-4f)
    }

    @Test
    fun projectionShiftMapsPageOffsetToNdc() {
        assertEquals(0f, MoonSceneCamera.projectionShiftX(0.5f), 0f)
        assertEquals(MoonSceneCamera.MAX_X_SHIFT, MoonSceneCamera.projectionShiftX(0f), 1e-6f)
        assertEquals(-MoonSceneCamera.MAX_X_SHIFT, MoonSceneCamera.projectionShiftX(1f), 1e-6f)
        assertEquals(-0.125f, MoonSceneCamera.projectionShiftX(0.75f), 1e-6f)
        assertEquals(MoonSceneCamera.MAX_X_SHIFT, MoonSceneCamera.projectionShiftX(-2f), 1e-6f)
        assertEquals(-MoonSceneCamera.MAX_X_SHIFT, MoonSceneCamera.projectionShiftX(3f), 1e-6f)
    }

    @Test
    fun projectionCarriesShiftIntoThirdColumn() {
        val pose = CameraPose()
        pose.fovDeg = MoonSceneCamera.FOV_HOME
        val out = Mat4()
        CameraMatrices.buildProjection(pose, 0.5f, 100f, out, 0.25f)
        assertEquals(-0.25f, out.m[8], 1e-6f)
        CameraMatrices.buildProjection(pose, 0.5f, 100f, out, 0f)
        assertEquals(0f, out.m[8], 0f)
    }
}
