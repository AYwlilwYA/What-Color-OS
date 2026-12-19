package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonSceneDriver
import com.coloros16.liquidglass.engine.MoonSceneLanding
import com.coloros16.liquidglass.engine.Scene3DKind
import com.coloros16.liquidglass.engine.SceneState
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoonHomeLightTest {
    private val pages = MoonSceneCamera.HOME_PHRASES
    private val defaultLight = FloatArray(3).also {
        MoonSceneLanding.lightDirection(pages[MoonSceneLanding.HOME_DEFAULT_INDEX].lightRot, it)
    }

    // 固定反照率，单独比较球面漫反射系数。
    private fun diffuse(light: FloatArray, x: Double, y: Double, z: Double, ambient: Float): Double {
        val cosine = (light[0] * x + light[1] * y + light[2] * z).coerceAtLeast(0.0)
        return ambient + (1.0 - ambient) * cosine
    }

    @Test fun allPagePairsPreserveLightingWhileRotatingTheSelectedBody() {
        for (from in pages.indices) for (to in pages.indices) {
            if (from == to) continue
            val driver = MoonSceneDriver(random = Random(2))
            driver.setHomeLanding(from)
            driver.reset(SceneState.HOME)
            assertTrue(driver.setHomeLanding(to))
            repeat(50) {
                driver.advance(MoonSceneCamera.LAND_SWITCH_MS / 50)
                val light = driver.moonPose().light
                for (kind in Scene3DKind.values().filter { it.isTextured }) {
                    for (x in listOf(-0.6, 0.0, 0.6)) {
                        val z = -sqrt(1.0 - x * x)
                        val base = diffuse(defaultLight, x, 0.0, z, kind.ambient)
                        val current = diffuse(light, x, 0.0, z, kind.ambient)
                        assertTrue("$kind $from->$to $x $base/$current", abs(base - current) < 1e-5)
                    }
                }
            }
            assertArrayEquals(pages[to].moonRot, driver.moonPose().euler, 0f)
            assertArrayEquals(pages[to].data, driver.moonPose().pos, 0f)
        }
    }

    @Test fun interruptedSwipesKeepTheSameLightAndLeaveOtherStatesAlone() {
        val driver = MoonSceneDriver(random = Random(4))
        driver.reset(SceneState.HOME)
        for (page in listOf(3, 4, 2, 1, 0, 4)) {
            driver.setHomeLanding(page)
            driver.advance(97L)
            assertArrayEquals(defaultLight, driver.moonPose().light, 1e-6f)
        }
        val phase = floatArrayOf(0.6f, 0f, -0.8f)
        val pose = MoonSceneLanding.Pose()
        MoonSceneLanding.target(SceneState.AOD, -1, phase, pose)
        assertArrayEquals(phase, pose.light, 0f)
        for ((index, entry) in MoonSceneCamera.LOCK_PHRASES.withIndex()) {
            val expected = FloatArray(3)
            MoonSceneLanding.lightDirection(entry.lightRot, expected)
            MoonSceneLanding.target(SceneState.LOCK, index, phase, pose)
            assertArrayEquals(expected, pose.light, 0f)
        }
    }

    // 每个采样点沿相机射线求最近球面交点，允许机位偏移引起的小幅变化。
    private fun projectedMean(pose: MoonSceneLanding.Pose, offset: Float): Double {
        val halfTan = tan(Math.toRadians(MoonSceneCamera.FOV_HOME * 0.5))
        val shift = MoonSceneCamera.projectionShiftX(offset)
        val cx = pose.pos[0].toDouble()
        val cy = pose.pos[1].toDouble()
        val cz = pose.pos[2].toDouble() - MoonSceneCamera.CAMERA_Z
        val radius = MoonSceneCamera.MOON_RADIUS.toDouble()
        var sum = 0.0
        for (row in 0..10) for (column in 0..4) {
            val x = -(column / 2.0 - 1.0 - shift) * halfTan * 5 / 11
            val y = (row / 5.0 - 1.0) * halfTan
            val a = x * x + y * y + 1
            val b = cx * x + cy * y + cz
            val c = cx * cx + cy * cy + cz * cz - radius * radius
            val depth = (b - sqrt(b * b - a * c)) / a
            sum += diffuse(pose.light, (depth * x - cx) / radius, (depth * y - cy) / radius,
                (depth - cz) / radius, Scene3DKind.MOON.ambient)
        }
        return sum / 55
    }

    @Test fun projectedLightingStaysReadableAcrossFivePages() {
        val driver = MoonSceneDriver(random = Random(4))
        driver.reset(SceneState.HOME)
        var previous = projectedMean(driver.moonPose(), 0f)
        var low = previous
        var high = previous
        for (page in 1..pages.lastIndex) {
            driver.setHomeLanding(page)
            var elapsed = 0L
            for (step in 1..30) {
                val now = MoonSceneCamera.LAND_SWITCH_MS * step / 30
                driver.advance(now - elapsed)
                elapsed = now
                val remaining = 1f - now.toFloat() / MoonSceneCamera.LAND_SWITCH_MS
                val mean = projectedMean(driver.moonPose(), (page - remaining * remaining) / pages.lastIndex)
                assertTrue("page=$page step=$step $previous->$mean", abs(mean - previous) < 0.012)
                low = minOf(low, mean)
                high = maxOf(high, mean)
                previous = mean
            }
        }
        assertTrue("mean range $low..$high", low > 0.5 && high - low < 0.17)
    }
}
