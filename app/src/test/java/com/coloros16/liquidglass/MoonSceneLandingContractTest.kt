package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonSceneLanding
import com.coloros16.liquidglass.engine.SceneState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 月球落地点契约：三态目标位姿、落地点下标、弹簧过渡曲线、旋转与光照换算。
 */
class MoonSceneLandingContractTest {

    private fun targetOf(state: SceneState, index: Int, aodLight: FloatArray = floatArrayOf(0f, 0f, -1f)): MoonSceneLanding.Pose {
        val p = MoonSceneLanding.Pose()
        MoonSceneLanding.target(state, index, aodLight, p)
        return p
    }

    @Test
    fun landingCountsMatchTables() {
        assertEquals(0, MoonSceneLanding.count(SceneState.AOD))
        assertEquals(MoonSceneCamera.LOCK_PHRASES.size, MoonSceneLanding.count(SceneState.LOCK))
        assertEquals(MoonSceneCamera.HOME_PHRASES.size, MoonSceneLanding.count(SceneState.HOME))
        assertEquals(15, MoonSceneLanding.count(SceneState.LOCK))
        assertEquals(5, MoonSceneLanding.count(SceneState.HOME))
    }

    @Test
    fun landingDurationIsOneAndHalfSeconds() {
        assertEquals(1500L, MoonSceneLanding.LAND_MS)
    }

    @Test
    fun springStartsAtZeroAndEndsNearOne() {
        assertEquals(0f, MoonSceneLanding.springFraction(0f), 1e-5f)
        assertEquals(1f, MoonSceneLanding.springFraction(1f), 0.01f)
        assertTrue("弹簧前段必须快于线性", MoonSceneLanding.springFraction(0.5f) > 0.85f)
        assertEquals(MoonSceneLanding.springFraction(0f), MoonSceneLanding.springFraction(-1f), 0f)
        assertEquals(MoonSceneLanding.springFraction(1f), MoonSceneLanding.springFraction(2f), 0f)
    }

    @Test
    fun springIsMonotonicOnUnitInterval() {
        var prev = -1f
        for (i in 0..100) {
            val v = MoonSceneLanding.springFraction(i / 100f)
            assertTrue("弹簧曲线不得回退: i=$i v=$v prev=$prev", v >= prev - 1e-4f)
            prev = v
        }
    }

    @Test
    fun lockIndexReusedWhenPreviousWasStaticLock() {
        val idx = MoonSceneLanding.indexFor(SceneState.LOCK, true, 7, Random(1))
        assertEquals(7, idx)
    }

    @Test
    fun lockIndexRandomOnFreshLock() {
        val idx = MoonSceneLanding.indexFor(SceneState.LOCK, false, -1, Random(42))
        assertTrue("落地点下标必须在表内: $idx", idx in 0 until MoonSceneCamera.LOCK_PHRASES.size)
        val again = MoonSceneLanding.indexFor(SceneState.LOCK, false, -1, Random(42))
        assertEquals("同种子必须同结果", idx, again)
    }

    @Test
    fun lockIndexFallsBackWhenPreviousOutOfRange() {
        val idx = MoonSceneLanding.indexFor(SceneState.LOCK, true, 99, Random(3))
        assertTrue(idx in 0 until MoonSceneCamera.LOCK_PHRASES.size)
    }

    @Test
    fun homeAndAodIndicesAreFixed() {
        assertEquals(MoonSceneLanding.HOME_DEFAULT_INDEX, MoonSceneLanding.indexFor(SceneState.HOME, true, 3, Random(1)))
        assertEquals(0, MoonSceneLanding.HOME_DEFAULT_INDEX)
        assertEquals(-1, MoonSceneLanding.indexFor(SceneState.AOD, true, 3, Random(1)))
    }

    @Test
    fun aodTargetUsesRestPhaseAndStartEuler() {
        val light = floatArrayOf(0.866f, 0f, -0.5f)
        val p = targetOf(SceneState.AOD, -1, light)
        assertEquals(0f, p.pos[0], 0f)
        assertEquals(MoonSceneCamera.MOON_AOD_Y[MoonSceneCamera.AOD_REST_PHASE], p.pos[1], 0f)
        assertEquals(MoonSceneCamera.MOON_Z, p.pos[2], 0f)
        assertArrayEquals(MoonSceneCamera.START_MOON_EULER, p.euler, 0f)
        assertArrayEquals(light, p.light, 0f)
    }

    @Test
    fun lockTargetComesFromLandingTable() {
        for (index in 0 until MoonSceneCamera.LOCK_PHRASES.size) {
            val phrase = MoonSceneCamera.LOCK_PHRASES[index]
            val p = targetOf(SceneState.LOCK, index)
            assertArrayEquals("第 $index 组位置", phrase.data, p.pos, 0f)
            assertArrayEquals("第 $index 组月球朝向", phrase.moonRot, p.euler, 0f)
            assertEquals("第 $index 组光照必须是单位向量", 1f, length(p.light), 1e-4f)
        }
    }

    @Test
    fun homeTargetComesFromLandingTable() {
        for (index in 0 until MoonSceneCamera.HOME_PHRASES.size) {
            val phrase = MoonSceneCamera.HOME_PHRASES[index]
            val p = targetOf(SceneState.HOME, index)
            assertArrayEquals(phrase.data, p.pos, 0f)
            assertArrayEquals(phrase.moonRot, p.euler, 0f)
            assertEquals(1f, length(p.light), 1e-4f)
        }
    }

    @Test
    fun landingIndexClampsToTableEnds() {
        val low = targetOf(SceneState.LOCK, -5)
        assertArrayEquals(MoonSceneCamera.LOCK_PHRASES.first().data, low.pos, 0f)
        val high = targetOf(SceneState.LOCK, 99)
        assertArrayEquals(MoonSceneCamera.LOCK_PHRASES.last().data, high.pos, 0f)
    }

    @Test
    fun rotationIsIdentityAtZeroEuler() {
        val rot = FloatArray(9)
        MoonSceneLanding.rotationYXZ(floatArrayOf(0f, 0f, 0f), rot)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), rot, 1e-6f)
    }

    @Test
    fun rotationPitchNinetyMapsZToNegativeY() {
        val rot = FloatArray(9)
        MoonSceneLanding.rotationYXZ(floatArrayOf(90f, 0f, 0f), rot)
        assertEquals(0f, rot[2], 1e-5f)
        assertEquals(-1f, rot[5], 1e-5f)
        assertEquals(0f, rot[8], 1e-5f)
    }

    @Test
    fun rotationYawNinetyMapsZToPositiveX() {
        val rot = FloatArray(9)
        MoonSceneLanding.rotationYXZ(floatArrayOf(0f, 90f, 0f), rot)
        assertEquals(1f, rot[2], 1e-5f)
        assertEquals(-1f, rot[6], 1e-5f)
    }

    @Test
    fun moonRotationMirrorsXAxisOnly() {
        val euler = floatArrayOf(23f, -47f, 118f)
        val raw = FloatArray(9)
        val mirrored = FloatArray(9)
        MoonSceneLanding.rotationYXZ(euler, raw)
        MoonSceneLanding.moonRotation(euler, mirrored)
        val flipped = setOf(1, 2, 3, 6)
        for (i in 0 until 9) {
            val expected = if (i in flipped) -raw[i] else raw[i]
            assertEquals("元素 $i", expected, mirrored[i], 1e-5f)
        }
    }

    @Test
    fun lightFullMoonPointsAtCamera() {
        val out = FloatArray(3)
        MoonSceneLanding.lightDirection(floatArrayOf(0f, 0f, 0f), out)
        assertArrayEquals(floatArrayOf(0f, 0f, -1f), out, 1e-6f)
    }

    @Test
    fun lightLandingVariantsAreUnitAndLitFromAboveForMidGroup() {
        val out = FloatArray(3)
        MoonSceneLanding.lightDirection(MoonSceneCamera.LOCK_PHRASES[5].lightRot, out)
        assertEquals(1f, length(out), 1e-4f)
        assertTrue("第二组光照必须来自上方: ${out.toList()}", out[1] > 0.5f)
        MoonSceneLanding.lightDirection(MoonSceneCamera.LOCK_PHRASES[0].lightRot, out)
        assertTrue("第一组光照必须来自下方: ${out.toList()}", out[1] < -0.5f)
    }

    @Test
    fun lightAllLandingPhrasesUnitLength() {
        val out = FloatArray(3)
        for (phrase in MoonSceneCamera.LOCK_PHRASES + MoonSceneCamera.HOME_PHRASES) {
            MoonSceneLanding.lightDirection(phrase.lightRot, out)
            assertEquals(1f, length(out), 1e-4f)
        }
    }

    @Test
    fun lerpEulerTakesShortestArc() {
        val out = FloatArray(3)
        MoonSceneLanding.lerpEuler(floatArrayOf(170f, 0f, 0f), floatArrayOf(-170f, 0f, 0f), 0.5f, out)
        assertEquals(180f, kotlin.math.abs(out[0]), 1e-3f)
        MoonSceneLanding.lerpEuler(floatArrayOf(0f, 0f, 0f), floatArrayOf(90f, 0f, 0f), 0.5f, out)
        assertEquals(45f, out[0], 1e-4f)
    }

    @Test
    fun lerpDirectionNormalizes() {
        val out = FloatArray(3)
        MoonSceneLanding.lerpDirection(floatArrayOf(0f, 0f, -1f), floatArrayOf(1f, 0f, 0f), 0.5f, out)
        assertEquals(1f, length(out), 1e-5f)
        assertTrue(out[0] > 0.5f && out[2] < -0.5f)
    }

    @Test
    fun lerpPoseHitsBothEndpoints() {
        val from = targetOf(SceneState.AOD, -1)
        val to = targetOf(SceneState.LOCK, 5)
        val out = MoonSceneLanding.Pose()
        MoonSceneLanding.lerpPose(from, to, 0f, out)
        assertArrayEquals(from.pos, out.pos, 0f)
        assertArrayEquals(from.euler, out.euler, 1e-5f)
        MoonSceneLanding.lerpPose(from, to, 1f, out)
        assertArrayEquals(to.pos, out.pos, 0f)
        assertArrayEquals(to.euler, out.euler, 1e-4f)
        assertArrayEquals(to.light, out.light, 1e-5f)
    }

    @Test
    fun landingPositionsDifferFromAodRest() {
        val aod = targetOf(SceneState.AOD, -1)
        for (index in 0 until MoonSceneLanding.count(SceneState.LOCK)) {
            val lock = targetOf(SceneState.LOCK, index)
            assertNotEquals("锁屏落点必须离开息屏位: $index", aod.pos[2], lock.pos[2], 1f)
        }
    }

    private fun length(v: FloatArray): Float = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
}
