package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.SceneCameraLerp
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SceneTimeline
import com.coloros16.liquidglass.engine.SnowMountainCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoonSceneCameraContractTest {

    private fun poseOf(state: SceneState): SceneCameraLerp.Pose {
        val p = SceneCameraLerp.Pose()
        MoonSceneCamera.target(state, p)
        return p
    }

    @Test
    fun fovOrderMatchesStateDistance() {
        assertEquals(18f, MoonSceneCamera.FOV_AOD, 0f)
        assertEquals(15f, MoonSceneCamera.FOV_LOCK, 0f)
        assertEquals(10f, MoonSceneCamera.FOV_HOME, 0f)
        assertTrue(MoonSceneCamera.FOV_AOD > MoonSceneCamera.FOV_LOCK)
        assertTrue(MoonSceneCamera.FOV_LOCK > MoonSceneCamera.FOV_HOME)
        assertTrue(MoonSceneCamera.FOV_FLY_AWAY < MoonSceneCamera.FOV_LOCK)
        assertTrue(MoonSceneCamera.FOV_FLY_AWAY > MoonSceneCamera.FOV_HOME)
    }

    @Test
    fun cameraIsStaticAcrossStates() {
        val aod = poseOf(SceneState.AOD)
        for (state in listOf(SceneState.LOCK, SceneState.HOME)) {
            val p = poseOf(state)
            assertEquals(aod.px, p.px, 0f)
            assertEquals(aod.py, p.py, 0f)
            assertEquals(aod.pz, p.pz, 0f)
            assertEquals(aod.lx, p.lx, 0f)
            assertEquals(aod.ly, p.ly, 0f)
            assertEquals(aod.lz, p.lz, 0f)
        }
        assertEquals(-22f, aod.pz, 0f)
        assertEquals(1f, aod.lz, 0f)
    }

    @Test
    fun stateValuesMatchSceneTimelineAnchors() {
        for (state in listOf(SceneState.AOD, SceneState.LOCK, SceneState.HOME)) {
            assertEquals(SceneTimeline.anchor(state), MoonSceneCamera.stateValueOf(state), 1e-6f)
            assertEquals(SceneTimeline.anchor(state), poseOf(state).state, 1e-6f)
        }
        assertEquals(0f, MoonSceneCamera.STATE_AOD, 0f)
        assertEquals(0.5f, MoonSceneCamera.STATE_LOCK, 0f)
        assertEquals(1f, MoonSceneCamera.STATE_HOME, 0f)
    }

    @Test
    fun darkChannelTruth() {
        assertEquals(1f, MoonSceneCamera.darkOf(SceneState.AOD), 0f)
        assertEquals(0f, MoonSceneCamera.darkOf(SceneState.LOCK), 0f)
        assertEquals(1f, MoonSceneCamera.darkOf(SceneState.HOME), 0f)
    }

    @Test
    fun moonAodPhasesDescendMonotonically() {
        val out = FloatArray(3)
        for (res in MoonSceneCamera.AodResolution.values()) {
            val ys = (0..2).map {
                MoonSceneCamera.moonAodPosition(it, res, out)
                out[1]
            }
            assertTrue("$res 相位必须纵向递减: $ys", ys[0] > ys[1] && ys[1] > ys[2])
            for (phase in 0..2) {
                MoonSceneCamera.moonAodPosition(phase, res, out)
                assertEquals(0f, out[0], 0f)
                assertEquals(1.2f, out[2], 0f)
            }
        }
    }

    @Test
    fun resolutionStepsAreTenths() {
        val low = FloatArray(3)
        val mid = FloatArray(3)
        val high = FloatArray(3)
        for (phase in 0..2) {
            MoonSceneCamera.moonAodPosition(phase, MoonSceneCamera.AodResolution.LOW, low)
            MoonSceneCamera.moonAodPosition(phase, MoonSceneCamera.AodResolution.MID, mid)
            MoonSceneCamera.moonAodPosition(phase, MoonSceneCamera.AodResolution.HIGH, high)
            assertEquals(mid[1] + 0.1f, high[1], 1e-6f)
            assertEquals(low[1] + 0.1f, mid[1], 1e-6f)
        }
    }

    @Test
    fun aodOffSitsBetweenFirstTwoPhases() {
        val out = FloatArray(3)
        MoonSceneCamera.moonAodOffPosition(out)
        assertTrue(out[1] < MoonSceneCamera.MOON_AOD_Y[0])
        assertTrue(out[1] > MoonSceneCamera.MOON_AOD_Y[1])
        assertEquals(1.2f, out[2], 0f)
    }

    @Test
    fun moonAodPositionClampsOutOfRange() {
        val out = FloatArray(3)
        MoonSceneCamera.moonAodPosition(-3, MoonSceneCamera.AodResolution.LOW, out)
        assertEquals(MoonSceneCamera.MOON_AOD_Y[0], out[1], 0f)
        MoonSceneCamera.moonAodPosition(9, MoonSceneCamera.AodResolution.LOW, out)
        assertEquals(MoonSceneCamera.MOON_AOD_Y[2], out[1], 0f)
    }

    @Test
    fun phraseTablesAreComplete() {
        assertEquals(15, MoonSceneCamera.MOON_PHRASES.size)
        assertEquals(15, MoonSceneCamera.LOCK_PHRASES.size)
        assertEquals(5, MoonSceneCamera.HOME_PHRASES.size)
        for (table in listOf(MoonSceneCamera.MOON_PHRASES, MoonSceneCamera.LOCK_PHRASES, MoonSceneCamera.HOME_PHRASES)) {
            for (p in table) {
                assertEquals(3, p.lightRot.size)
                assertEquals(3, p.moonRot.size)
                assertEquals(3, p.data.size)
                for (v in p.lightRot + p.moonRot + p.data) {
                    assertTrue("关键帧不得含 NaN", !v.isNaN())
                }
            }
        }
    }

    @Test
    fun moonPhraseSweepEnds() {
        val first = MoonSceneCamera.MOON_PHRASES.first()
        val middle = MoonSceneCamera.MOON_PHRASES[7]
        val last = MoonSceneCamera.MOON_PHRASES.last()
        assertEquals(-180f, first.lightRot[1], 0f)
        assertEquals(156.6f, last.lightRot[1], 0f)
        assertEquals(0f, middle.lightRot[0], 0f)
        assertEquals(0f, middle.lightRot[1], 0f)
        assertEquals(0f, middle.lightRot[2], 0f)
        assertEquals(1f, middle.data[1], 0f)
    }

    @Test
    fun lockPhrasesShareLightPerLandGroup() {
        val groups = listOf(0..4, 5..9, 10..14)
        for (g in groups) {
            val base = MoonSceneCamera.LOCK_PHRASES[g.first]
            for (i in g) {
                val p = MoonSceneCamera.LOCK_PHRASES[i]
                for (k in 0..2) {
                    assertEquals("组内光照必须一致", base.lightRot[k], p.lightRot[k], 0f)
                    assertEquals("组内附加通道必须一致", base.data[k], p.data[k], 0f)
                }
            }
        }
        assertNotEquals(
            MoonSceneCamera.LOCK_PHRASES[0].lightRot[0],
            MoonSceneCamera.LOCK_PHRASES[5].lightRot[0],
            0f,
        )
    }

    @Test
    fun satelliteSpansBothSides() {
        assertTrue(MoonSceneCamera.SATELLITE_AOD_POS[2] > 0f)
        assertTrue(MoonSceneCamera.SATELLITE_LOCK_END_POS[2] < 0f)
        for (k in 0..2) {
            assertEquals(
                MoonSceneCamera.SATELLITE_LOCK_KEY_POS[k],
                MoonSceneCamera.SATELLITE_HOME_KEY_POS[k],
                0f,
            )
        }
        assertTrue(MoonSceneCamera.SATELLITE_MAX_SCALE > MoonSceneCamera.SATELLITE_MIN_SCALE)
    }

    @Test
    fun layerMasksAreDisjoint() {
        val all = MoonSceneCamera.LAYER_PARTS + intArrayOf(
            MoonSceneCamera.LAYER_MOON,
            MoonSceneCamera.LAYER_SKY,
            MoonSceneCamera.LAYER_SATELLITE,
        )
        assertEquals(all.size, all.toSet().size)
        assertEquals(MoonSceneCamera.LAYER_ALL_PARTS, MoonSceneCamera.LAYER_PARTS.sum())
        assertEquals(124, MoonSceneCamera.LAYER_ALL_PARTS)
    }

    @Test
    fun durationsOrdered() {
        assertEquals(4000L, MoonSceneCamera.PROGRESS_MS)
        assertEquals(3000L, MoonSceneCamera.AUTO_ROT_MS)
        assertEquals(500L, MoonSceneCamera.LAND_SWITCH_MS)
        assertEquals(3000L, MoonSceneCamera.SATELLITE_ROT_MS)
        assertTrue(MoonSceneCamera.PROGRESS_MS > MoonSceneCamera.AUTO_ROT_MS)
        assertTrue(MoonSceneCamera.AUTO_ROT_MS > MoonSceneCamera.LAND_SWITCH_MS)
        assertTrue(MoonSceneCamera.SATELLITE_AOD_FIRST_MS < MoonSceneCamera.SATELLITE_HOME_MS)
    }

    @Test
    fun cameraIsNotCopiedFromSnowMountain() {
        assertNotEquals(SnowMountainCamera.AOD_POS[2], MoonSceneCamera.CAMERA_Z, 0f)
        assertEquals(0f, poseOf(SceneState.AOD).px, 0f)
        assertNotEquals(SnowMountainCamera.AOD_POS[0], poseOf(SceneState.AOD).px, 0f)
    }
}
