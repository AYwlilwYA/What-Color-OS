package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodBodyScene
import com.coloros16.liquidglass.engine.AodSuperGeometry
import com.coloros16.liquidglass.engine.AodSuperMesh
import com.coloros16.liquidglass.engine.AodSuperProjection
import com.coloros16.liquidglass.engine.AodSuperSnow
import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.Scene3DKind
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AodSuperArtTest {
    private val width = 1080f
    private val height = 2376f
    private val fov = MoonSceneCamera.FOV_AOD

    private fun camera(kind: Scene3DKind): AodSuperProjection {
        val framed = FloatArray(4)
        AodBodyScene.frame(kind, floatArrayOf(0f, 0f, MoonSceneCamera.MOON_Z), fov, width / height, 0f, framed)
        return AodSuperProjection().also { assertTrue(it.set(width, height, framed, fov)) }
    }

    @Test fun bothHalvesMeetExactlyAndUseTheSameRadiusAsTheSphere() {
        val camera = camera(Scene3DKind.SATURN)
        val front = FloatArray(AodSuperProjection.RING_FLOATS)
        val back = FloatArray(front.size)
        camera.ring(true, front)
        camera.ring(false, back)
        val stride = 2 * (AodSuperProjection.BANDS + 1)
        for (i in 0 until stride) {
            assertEquals(front[i], back[i], 0f)
            assertEquals(front[front.lastIndex - i], back[back.lastIndex - i], 0f)
        }
        val expected = width * .5f * Scene3DKind.SATURN.fitFrac
        assertEquals(width * .5f - expected, front[stride - 2], .01f)
        assertEquals(width * .5f - expected * 1.35f / Scene3DKind.SATURN.fitExtent, front[0], .01f)
        val mid = stride * (AodSuperProjection.ARCS / 2) + 1
        assertTrue(front[mid] < height * .5f && back[mid] > height * .5f)
        assertTrue(height * .5f - front[mid] > back[mid] - height * .5f)
    }

    @Test fun leftPositiveAndUpPositiveMatchTheBodyShader() {
        val camera = AodSuperProjection()
        val p = FloatArray(2)
        assertTrue(camera.set(width, height, floatArrayOf(.2f, .3f, 1f), fov))
        camera.project(0f, 0f, 0f, p, 0)
        assertTrue(p[0] < width * .5f && p[1] < height * .5f)
        assertFalse(camera.set(width, height, floatArrayOf(0f, 0f, -22f), fov))
        assertFalse(camera.set(width, height, FloatArray(2), fov))
        assertFalse(camera.set(width, height, FloatArray(3), Float.NaN))
    }

    @Test fun sceneProgressTakesPriorityOverLensAndFallsBackToTheThreeAnchors() {
        assertEquals(.25f, AodSuperProjection.progress(floatArrayOf(0f, 0f, 1f, .25f), fov), 0f)
        assertEquals(0f, AodSuperProjection.progress(FloatArray(3), MoonSceneCamera.FOV_AOD), 0f)
        assertEquals(.5f, AodSuperProjection.progress(FloatArray(3), MoonSceneCamera.FOV_LOCK), 0f)
        assertEquals(1f, AodSuperProjection.progress(FloatArray(3), MoonSceneCamera.FOV_HOME), 0f)
    }

    @Test fun rotatingTorusAndThreeCubesHaveVisibleFacesAndReverseExactly() {
        val model = AodSuperGeometry()
        val camera = camera(Scene3DKind.GEOMETRY)
        val initial = model.sample(camera, 0f).xy.copyOf()
        val frame = model.sample(camera, 1f)
        checkMesh(frame)
        assertFalse(initial.contentEquals(frame.xy))
        assertTrue(frame.count < frame.indices.size)
        val cubeStart = frame.colors.size - 3 * 24
        for (cube in 0..2) {
            val start = cubeStart + cube * 24
            assertTrue((0 until frame.count).any { frame.indices[it].toInt() in start until start + 24 })
        }
        assertArrayEquals(initial, model.sample(camera, 0f).xy, 0f)
    }

    @Test fun mountainViewChangesContinuouslyAndReturnsToItsAodPosition() {
        val snow = AodSuperSnow()
        val initial = snow.sample(width, height, 0f).xy.copyOf()
        val beforeLock = snow.sample(width, height, .49999f).xy.copyOf()
        for (step in 0..20) {
            val frame = snow.sample(width, height, step / 20f)
            checkMesh(frame)
            if (step == 10) {
                val visible = beforeLock.indices.filter { beforeLock[it] in 0f..width }
                assertTrue(visible.isNotEmpty())
                for (i in visible) assertEquals(beforeLock[i], frame.xy[i], 1f)
                assertFalse(initial.contentEquals(frame.xy))
            }
        }
        assertArrayEquals(initial, snow.sample(width, height, 0f).xy, 0f)
    }

    private fun checkMesh(mesh: AodSuperMesh) {
        assertTrue(mesh.xy.all { it.isFinite() })
        assertTrue(mesh.count > 0 && mesh.count % 3 == 0)
        assertTrue((0 until mesh.count).all { mesh.indices[it].toInt() in mesh.colors.indices })
        assertTrue(mesh.colors.any { (it and 0xffffff) > 0 })
        assertTrue(mesh.colors.indices.any { i ->
            mesh.xy[i * 2] in 0f..width && mesh.xy[i * 2 + 1] in 0f..height
        })
    }
}
