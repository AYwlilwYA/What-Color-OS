package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.MoonSceneDriver
import com.coloros16.liquidglass.engine.MoonSceneSatellite
import com.coloros16.liquidglass.engine.SceneState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 月球场景卫星契约：三态关键帧真值、飞入档与概率、两段式采样端点、可见性窗口。
 */
class MoonSceneSatelliteContractTest {

    private fun startPose(scale: Float = MoonSceneSatellite.MIN_SCALE, visible: Boolean = false): MoonSceneSatellite.Pose {
        val p = MoonSceneSatellite.Pose()
        p.pos[0] = 0f
        p.pos[1] = 0f
        p.pos[2] = 0f
        p.euler[0] = 0f
        p.euler[1] = 0f
        p.euler[2] = 0f
        p.scale = scale
        p.visible = visible
        return p
    }

    @Test
    fun keyframeTruthMatchesSource() {
        assertArrayEquals(floatArrayOf(1.016f, -1.087f, 0.234f), MoonSceneSatellite.LOCK_KEY_POS, 0f)
        assertArrayEquals(floatArrayOf(-0.087f, -215.65f, 41.955f), MoonSceneSatellite.LOCK_KEY_EULER, 0f)
        assertArrayEquals(floatArrayOf(0.8f, -0.74f, -1.01f), MoonSceneSatellite.LOCK_END_POS, 0f)
        assertArrayEquals(floatArrayOf(-27.911f, -144.944f, 39.12f), MoonSceneSatellite.LOCK_END_EULER, 0f)
        assertArrayEquals(floatArrayOf(0.55f, 0.76f, 1.747f), MoonSceneSatellite.AOD_POS, 0f)
        assertArrayEquals(floatArrayOf(4.921f, -228.37f, 42.465f), MoonSceneSatellite.AOD_EULER, 0f)
        assertEquals(0.2f, MoonSceneSatellite.KEY_SCALE, 0f)
        assertEquals(1f, MoonSceneSatellite.MAX_SCALE, 0f)
        assertEquals(0.1f, MoonSceneSatellite.MIN_SCALE, 0f)
        assertEquals(0.05f, MoonSceneSatellite.OFFSET_JITTER, 0f)
    }

    @Test
    fun durationTruthMatchesSource() {
        assertEquals(400L, MoonSceneSatellite.AOD_FIRST_MS)
        assertEquals(1100L, MoonSceneSatellite.AOD_SECOND_MS)
        assertEquals(100L, MoonSceneSatellite.LOCK_FIRST_MS)
        assertEquals(1400L, MoonSceneSatellite.LOCK_SECOND_MS)
        assertEquals(600L, MoonSceneSatellite.HOME_FIRST_MS)
        assertEquals(600L, MoonSceneSatellite.HOME_SECOND_MS)
        assertEquals(3000L, MoonSceneSatellite.ROT_MS)
        assertEquals(10f, MoonSceneSatellite.ROT_DEG, 0f)
    }

    @Test
    fun lockFlyOnlyOnOuterLandingGroups() {
        for (i in 0..4) assertTrue("下标 $i 属于飞入档", MoonSceneSatellite.fliesOnLock(i))
        for (i in 5..9) assertFalse("下标 $i 不飞入", MoonSceneSatellite.fliesOnLock(i))
        for (i in 10..14) assertTrue("下标 $i 属于飞入档", MoonSceneSatellite.fliesOnLock(i))
        assertFalse(MoonSceneSatellite.fliesOnLock(-1))
        assertFalse(MoonSceneSatellite.fliesOnLock(15))
    }

    @Test
    fun lockFlyChanceIsOneThird() {
        val random = Random(0x5EED)
        var hits = 0
        val rounds = 3000
        repeat(rounds) { if (MoonSceneSatellite.fliesOnLock(0, random)) hits++ }
        val ratio = hits.toFloat() / rounds
        assertTrue("命中率应接近三分之一，实测 $ratio", ratio in 0.28f..0.39f)
    }

    @Test
    fun aodTransitionEndsAtRestPoseAndVisible() {
        val start = startPose()
        val out = MoonSceneSatellite.Pose()
        val done = MoonSceneSatellite.aodTransition().sample(start, 1500L, out)
        assertTrue(done)
        assertArrayEquals(MoonSceneSatellite.AOD_POS, out.pos, 1e-4f)
        assertArrayEquals(MoonSceneSatellite.AOD_EULER, out.euler, 1e-4f)
        assertEquals(MoonSceneSatellite.MIN_SCALE, out.scale, 1e-5f)
        assertTrue("息屏稳定期卫星可见", out.visible)
    }

    @Test
    fun aodTransitionHidesDuringFirstLeg() {
        val start = startPose()
        val out = MoonSceneSatellite.Pose()
        val done = MoonSceneSatellite.aodTransition().sample(start, 200L, out)
        assertFalse(done)
        assertFalse("第一段是准备段，不可见", out.visible)
        assertTrue("位置应已离开起点", out.pos[2] > 0f)
    }

    @Test
    fun lockTransitionEndsAtMaxScaleAndVisible() {
        val start = startPose(visible = true)
        val out = MoonSceneSatellite.Pose()
        val done = MoonSceneSatellite.lockTransition().sample(start, 1500L, out)
        assertTrue(done)
        assertArrayEquals(MoonSceneSatellite.LOCK_END_POS, out.pos, 1e-4f)
        assertArrayEquals(MoonSceneSatellite.LOCK_END_EULER, out.euler, 1e-3f)
        assertEquals(MoonSceneSatellite.MAX_SCALE, out.scale, 1e-5f)
        assertTrue(out.visible)
    }

    @Test
    fun lockTransitionSecondLegStartsAtKeyframe() {
        val start = startPose()
        val out = MoonSceneSatellite.Pose()
        val done = MoonSceneSatellite.lockTransition().sample(start, 100L, out)
        assertFalse(done)
        assertArrayEquals(MoonSceneSatellite.LOCK_KEY_POS, out.pos, 1e-4f)
        assertArrayEquals(MoonSceneSatellite.LOCK_KEY_EULER, out.euler, 1e-3f)
        assertEquals(MoonSceneSatellite.KEY_SCALE, out.scale, 1e-5f)
        assertTrue("第二段开始可见", out.visible)
    }

    @Test
    fun homeTransitionHoldsEulerAndHidesAtEnd() {
        val start = startPose()
        start.euler[0] = 12f
        start.euler[1] = 34f
        start.euler[2] = 56f
        val transit = MoonSceneSatellite.homeTransition()
        val mid = MoonSceneSatellite.Pose()
        transit.sample(start, 900L, mid)
        assertArrayEquals("桌面转场不插值朝向", floatArrayOf(12f, 34f, 56f), mid.euler, 1e-4f)
        val end = MoonSceneSatellite.Pose()
        val done = transit.sample(start, 1200L, end)
        assertTrue(done)
        assertArrayEquals(MoonSceneSatellite.AOD_POS, end.pos, 1e-4f)
        assertEquals(MoonSceneSatellite.MIN_SCALE, end.scale, 1e-5f)
        assertFalse("桌面转场结束后隐藏", end.visible)
    }

    @Test
    fun homeTransitionKeepsEnteringVisibility() {
        val hidden = startPose(visible = false)
        val out = MoonSceneSatellite.Pose()
        MoonSceneSatellite.homeTransition().sample(hidden, 300L, out)
        assertFalse(out.visible)
        val shown = startPose(visible = true)
        MoonSceneSatellite.homeTransition().sample(shown, 300L, out)
        assertTrue("进入时可见则转场中继续可见", out.visible)
    }

    @Test
    fun driverAodResetShowsSatelliteAtRestPose() {
        val d = MoonSceneDriver(random = Random(7))
        d.reset(SceneState.AOD)
        val s = d.satellitePose()
        assertTrue(s.visible)
        assertArrayEquals(MoonSceneSatellite.AOD_POS, s.pos, 1e-4f)
        assertEquals(MoonSceneSatellite.MIN_SCALE, s.scale, 1e-5f)
        assertFalse("就位后不需要补帧", d.needsFrame())
    }

    @Test
    fun driverHomeTransitionHidesSatelliteAfterSettle() {
        val d = MoonSceneDriver(random = Random(7))
        d.reset(SceneState.AOD)
        assertTrue(d.retarget(SceneState.HOME, snap = false))
        assertTrue("卫星转场未完成时必须继续出帧", d.needsFrame())
        repeat(200) { d.advance(16L) }
        assertFalse(d.needsFrame())
        assertFalse("桌面稳定后卫星隐藏", d.satellitePose().visible)
    }

    @Test
    fun driverLockSatelliteEndsAtMaxScaleWhenFlying() {
        val d = MoonSceneDriver(random = Random(0))
        d.reset(SceneState.LOCK)
        val s = d.satellitePose()
        if (s.visible) {
            assertEquals("命中飞入时终值缩放为最大", MoonSceneSatellite.MAX_SCALE, s.scale, 1e-5f)
        }
        repeat(200) { d.advance(16L) }
        assertFalse(d.needsFrame())
    }
}
