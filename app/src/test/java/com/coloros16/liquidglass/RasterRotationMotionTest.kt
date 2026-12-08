package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.RasterRotationMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 光栅旋转契约：首帧基准、死区、最大角、反向、角速度积分。 */
class RasterRotationMotionTest {

    @Test
    fun `积分器首帧只记时间`() {
        val it = RasterRotationMotion.Integrator()
        assertTrue(!it.onGyro(floatArrayOf(0.1f, 0.2f, 0.3f), 1_000_000_000L))
        assertEquals(0f, it.pitchDegrees(), 1e-6f)
    }

    @Test
    fun `俯仰角随角速度与时间增长`() {
        val it = RasterRotationMotion.Integrator()
        it.onGyro(floatArrayOf(0f, 0f, 0f), 0L)
        it.onGyro(floatArrayOf(0f, Math.PI.toFloat(), 0f), 500_000_000L)
        assertEquals(90f, it.pitchDegrees(), 0.5f)
    }

    @Test
    fun `死区内进度为零`() {
        val m = RasterRotationMotion.AngleMapper()
        m.progress(10f)
        m.progress(10f)
        assertEquals(0f, m.progress(12.9f), 1e-6f)
    }

    @Test
    fun `正角满量程到一`() {
        val m = RasterRotationMotion.AngleMapper()
        m.progress(0f)
        m.progress(0f)
        assertEquals(1f, m.progress(51f), 1e-4f)
        assertEquals(1f, m.progress(80f), 1e-4f)
    }

    @Test
    fun `负角反向`() {
        val m = RasterRotationMotion.AngleMapper()
        m.progress(0f)
        m.progress(0f)
        assertEquals(-1f, m.progress(-51f), 1e-4f)
    }

    @Test
    fun `偏移按第二帧校准`() {
        val m = RasterRotationMotion.AngleMapper()
        m.progress(100f)
        m.progress(100f)
        assertEquals(0f, m.progress(100f), 1e-6f)
        assertEquals(1f, m.progress(151f), 1e-4f)
    }

    @Test
    fun `角度取整`() {
        val m = RasterRotationMotion.AngleMapper()
        m.progress(0f)
        m.progress(0f)
        assertEquals(0f, m.progress(2.9f), 1e-6f)
        assertTrue(m.progress(3.6f) > 0f)
    }

    @Test
    fun `shader 入参中点与方向`() {
        val mid = RasterRotationMotion.shaderProgress(0.5f)
        assertEquals(0.5f, mid.mix, 1e-6f)
        assertEquals(0.5f, mid.alpha, 1e-6f)
        assertEquals(0f, mid.direction, 1e-6f)

        val back = RasterRotationMotion.shaderProgress(-0.25f)
        assertEquals(0.75f, back.mix, 1e-6f)
        assertEquals(0.25f, back.alpha, 1e-6f)
        assertEquals(1f, back.direction, 1e-6f)
    }

    @Test
    fun `三帧图集按三十八度端角跨度到二`() {
        val m = RasterRotationMotion.AngleMapper()
        m.progress(0f, 3)
        m.progress(0f, 3)
        // 3 张图：endAngle=38、每图 (38-3)/2=17.5；21° 去死区后 18°
        assertEquals(18f / 17.5f, m.progress(21f, 3), 1e-4f)
        assertEquals(2f, m.progress(38f, 3), 1e-4f)
        assertEquals(-2f, m.progress(-38f, 3), 1e-4f)
    }

    @Test
    fun `端角与弹簧档位随图集帧数分档`() {
        assertEquals(23f, RasterRotationMotion.endAngleFor(2), 1e-6f)
        assertEquals(38f, RasterRotationMotion.endAngleFor(3), 1e-6f)
        assertEquals(51f, RasterRotationMotion.endAngleFor(4), 1e-6f)
        assertEquals(51f, RasterRotationMotion.endAngleFor(9), 1e-6f)
        assertEquals(15f, RasterRotationMotion.maxAngleFor(2), 1e-6f)
        assertEquals(20f, RasterRotationMotion.maxAngleFor(3), 1e-6f)
        assertEquals(30f, RasterRotationMotion.maxAngleFor(4), 1e-6f)
        assertEquals(1.5f, RasterRotationMotion.maxAngleDurationFor(2), 1e-6f)
        assertEquals(2f, RasterRotationMotion.maxAngleDurationFor(3), 1e-6f)
        assertEquals(3f, RasterRotationMotion.maxAngleDurationFor(4), 1e-6f)
    }

    @Test
    fun `三帧 shader 入参取中间帧`() {
        val f = RasterRotationMotion.shaderProgress(1.25f, 3)
        assertEquals(0.25f, f.mix, 1e-5f)
        assertEquals(0.25f, f.alpha, 1e-5f)
        assertEquals(0f, f.direction, 1e-6f)
    }

    @Test
    fun `灵敏度倍率放大进度`() {
        val m = RasterRotationMotion.AngleMapper()
        m.progress(0f)
        m.progress(0f)
        val base = m.progress(10f)
        m.gain = 2f
        val doubled = m.progress(10f)
        assertEquals(base * 2f, doubled, 1e-4f)
        assertEquals(1f, m.progress(40f), 1e-4f)
    }

    @Test
    fun `灵敏度为零时进度恒零`() {
        val m = RasterRotationMotion.AngleMapper()
        m.progress(0f)
        m.progress(0f)
        m.gain = 0f
        assertEquals(0f, m.progress(30f), 1e-6f)
    }
}
