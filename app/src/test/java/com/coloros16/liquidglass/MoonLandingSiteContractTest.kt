package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonSceneLanding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * 桌面落地点朝向契约：每一页正对相机的月面方向，必须落在该页对应的落地点上。
 */
class MoonLandingSiteContractTest {

    /** 五个落地点的月面朝向（模型空间单位向量）。 */
    private val siteDirs = arrayOf(
        floatArrayOf(-0.905f, 0.420f, -0.061f),
        floatArrayOf(-0.625f, 0.743f, -0.241f),
        floatArrayOf(-0.270f, 0.836f, -0.478f),
        floatArrayOf(-0.774f, -0.083f, 0.627f),
        floatArrayOf(0.704f, -0.315f, 0.637f),
    )

    /** 桌面页下标 → 落地点下标。 */
    private val pageToSite = intArrayOf(0, 1, 4, 2, 3)

    private fun facingLocal(phrase: MoonSceneCamera.Phrase): FloatArray {
        val rot = FloatArray(9)
        MoonSceneLanding.moonRotation(phrase.moonRot, rot)
        val wx = -phrase.data[0]
        val wy = -phrase.data[1]
        val wz = MoonSceneCamera.CAMERA_Z - phrase.data[2]
        val len = sqrt(wx * wx + wy * wy + wz * wz)
        val nx = wx / len
        val ny = wy / len
        val nz = wz / len
        val lx = rot[0] * nx + rot[3] * ny + rot[6] * nz
        val ly = rot[1] * nx + rot[4] * ny + rot[7] * nz
        val lz = rot[2] * nx + rot[5] * ny + rot[8] * nz
        val l = sqrt(lx * lx + ly * ly + lz * lz)
        return floatArrayOf(lx / l, ly / l, lz / l)
    }

    private fun angleDeg(a: FloatArray, b: FloatArray): Float {
        val dot = (a[0] * b[0] + a[1] * b[1] + a[2] * b[2]).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(dot).toDouble()).toFloat()
    }

    @Test
    fun siteDirectionsAreUnitVectors() {
        for ((i, d) in siteDirs.withIndex()) {
            val len = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])
            assertEquals("落地点${i + 1}朝向必须是单位向量", 1f, len, 0.002f)
        }
    }

    @Test
    fun homePagesFaceTheirOwnSite() {
        assertEquals(MoonSceneCamera.HOME_PHRASES.size, pageToSite.size)
        for (i in MoonSceneCamera.HOME_PHRASES.indices) {
            val facing = facingLocal(MoonSceneCamera.HOME_PHRASES[i])
            val best = siteDirs.indices.minByOrNull { angleDeg(facing, siteDirs[it]) }!!
            assertEquals("第${i}页应正对落地点${pageToSite[i] + 1}", pageToSite[i], best)
            assertTrue(
                "第${i}页与落地点${pageToSite[i] + 1}夹角应在 15 度内",
                angleDeg(facing, siteDirs[pageToSite[i]]) <= 15f,
            )
        }
    }

    @Test
    fun pagesCoverAllFiveSites() {
        assertEquals("五页必须覆盖五个不同落地点", siteDirs.size, pageToSite.toSet().size)
    }
}
