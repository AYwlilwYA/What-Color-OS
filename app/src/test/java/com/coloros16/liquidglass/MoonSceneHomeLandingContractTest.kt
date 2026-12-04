package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonSceneDriver
import com.coloros16.liquidglass.engine.MoonSceneLanding
import com.coloros16.liquidglass.engine.SceneState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 桌面落地点契约：默认下标、越界夹紧、桌面态按切换时长平滑换位姿、非桌面态暂存后生效。
 */
class MoonSceneHomeLandingContractTest {

    @Test
    fun homeIndexDefaultsToZeroAndClampsToTable() {
        val random = Random(1)
        assertEquals(0, MoonSceneLanding.HOME_DEFAULT_INDEX)
        assertEquals(0, MoonSceneLanding.indexFor(SceneState.HOME, false, -1, random))
        assertEquals(4, MoonSceneLanding.indexFor(SceneState.HOME, false, -1, random, 4))
        assertEquals(4, MoonSceneLanding.indexFor(SceneState.HOME, false, -1, random, 99))
        assertEquals(0, MoonSceneLanding.indexFor(SceneState.HOME, false, -1, random, -5))
        assertEquals(
            MoonSceneCamera.HOME_PHRASES.size - 1,
            MoonSceneLanding.indexFor(SceneState.HOME, false, -1, random, Int.MAX_VALUE),
        )
    }

    @Test
    fun homeLandingChangeAnimatesPoseWhileHome() {
        val d = MoonSceneDriver(random = Random(3))
        d.reset(SceneState.HOME)
        assertEquals(0, d.landingIndex())
        assertArrayEquals(MoonSceneCamera.HOME_PHRASES[0].data, d.moonPose().pos, 0f)

        assertTrue(d.setHomeLanding(3))
        assertEquals(3, d.landingIndex())
        assertTrue("桌面换落点必须排过渡帧", d.needsFrame())
        assertFalse("起手不能瞬移", d.moonPose().pos.contentEquals(MoonSceneCamera.HOME_PHRASES[3].data))

        d.advance(MoonSceneCamera.LAND_SWITCH_MS / 2)
        assertTrue("半程仍在过渡", d.needsFrame())
        assertFalse("半程不得提前到位", d.moonPose().pos.contentEquals(MoonSceneCamera.HOME_PHRASES[3].data))

        d.advance(MoonSceneCamera.LAND_SWITCH_MS)
        assertArrayEquals("到时长必须精确到位", MoonSceneCamera.HOME_PHRASES[3].data, d.moonPose().pos, 1e-6f)
        assertArrayEquals(MoonSceneCamera.HOME_PHRASES[3].data, d.moonTargetPose().pos, 0f)
        assertFalse("到位后停帧", d.needsFrame())

        assertFalse("同值重复设置不算变化", d.setHomeLanding(3))
        assertTrue("越界输入按表尾夹紧且算变化", d.setHomeLanding(99))
        assertEquals(MoonSceneCamera.HOME_PHRASES.size - 1, d.landingIndex())
    }

    @Test
    fun homeLandingStoredWhileLockedAppliesOnHomeEntry() {
        val d = MoonSceneDriver(random = Random(5))
        d.reset(SceneState.LOCK)
        assertFalse("非桌面态只暂存，不触发重绘", d.setHomeLanding(2))

        d.retarget(SceneState.HOME, snap = false)
        assertEquals("进入桌面必须用暂存的下标", 2, d.landingIndex())
        d.advance(MoonSceneLanding.LAND_MS)
        assertArrayEquals(MoonSceneCamera.HOME_PHRASES[2].data, d.moonPose().pos, 1e-6f)
    }

    @Test
    fun homeLandingChangeMidEntryRetargetsWithoutSnap() {
        val d = MoonSceneDriver(random = Random(9))
        d.reset(SceneState.LOCK)
        d.retarget(SceneState.HOME, snap = false)
        d.advance(300)
        assertTrue("过渡必须仍在推进", d.needsFrame())

        assertTrue(d.setHomeLanding(1))
        d.advance(200)
        assertTrue("换落点后相机过渡仍在推进", d.needsFrame())

        d.advance(1000)
        assertEquals(MoonSceneCamera.CAMERA_Z, d.pose().z, 1e-3f)
        assertEquals(1, d.landingIndex())
        assertArrayEquals("进入桌面后必须落在新落点", MoonSceneCamera.HOME_PHRASES[1].data, d.moonPose().pos, 1e-6f)
    }

    @Test
    fun homeLandingResetDoesNotDisturbLockLanding() {
        val d = MoonSceneDriver(random = Random(11))
        d.reset(SceneState.LOCK)
        val lockIndex = d.landingIndex()
        d.setHomeLanding(4)
        assertEquals("锁屏落点与桌面落点互不影响", lockIndex, d.landingIndex())
        d.retarget(SceneState.HOME, snap = true)
        assertEquals(4, d.landingIndex())
    }
}
