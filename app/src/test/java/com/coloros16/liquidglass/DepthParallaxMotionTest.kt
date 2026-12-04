package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.DepthParallaxMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 景深视差：首帧建基准、静止不动、角度换算方向与截断、拖动跟手与回中、缩放只放大。
 */
class DepthParallaxMotionTest {

    private val step = 20_000_000L

    private fun feed(
        motion: DepthParallaxMotion,
        startNs: Long,
        count: Int,
        gx: Float,
        gy: Float = 0f,
    ): Long {
        var ts = startNs
        repeat(count) {
            ts += step
            motion.onGyro(floatArrayOf(gx, gy, 0f), ts)
        }
        return ts
    }

    @Test
    fun `首帧只建基准不产生视差`() {
        val motion = DepthParallaxMotion()
        assertFalse(motion.onGyro(floatArrayOf(5f, 5f, 0f), 1_000_000_000L))
        assertEquals(0f, motion.pose().dx, 1e-6f)
        assertEquals(0f, motion.pose().dy, 1e-6f)
        assertEquals(1f, motion.pose().scale, 1e-6f)
    }

    @Test
    fun `静止喂帧视差恒为零`() {
        val motion = DepthParallaxMotion()
        var ts = feed(motion, 0L, 4, 0f)
        ts = feed(motion, ts, 80, 0f)
        assertFalse(motion.moving)
        assertEquals(0f, motion.pose().dx, 1e-6f)
        assertEquals(0f, motion.pose().dy, 1e-6f)
    }

    @Test
    fun `Y 轴转角给横向位移且方向相反`() {
        val motion = DepthParallaxMotion()
        var ts = feed(motion, 0L, 4, 0f)
        ts = feed(motion, ts, 5, 0f, 1f)
        ts = feed(motion, ts, 150, 0f, 0f)
        val degrees = Math.toDegrees((5 * 0.02f).toDouble())
        val expected = (-degrees / 18.0 * 0.045).toFloat()
        assertEquals(expected, motion.pose().dx, 0.001f)
        assertEquals(0f, motion.pose().dy, 1e-5f)
    }

    @Test
    fun `X 轴转角给纵向位移`() {
        val motion = DepthParallaxMotion()
        var ts = feed(motion, 0L, 4, 0f)
        ts = feed(motion, ts, 5, 1f, 0f)
        ts = feed(motion, ts, 150, 0f, 0f)
        assertTrue("纵向位移应为正，实际 ${motion.pose().dy}", motion.pose().dy > 0.001f)
        assertEquals(0f, motion.pose().dx, 1e-5f)
    }

    @Test
    fun `持续旋转截断到最大位移`() {
        val motion = DepthParallaxMotion()
        var ts = feed(motion, 0L, 4, 0f)
        ts = feed(motion, ts, 40, 0f, 100f)
        ts = feed(motion, ts, 150, 0f, 0f)
        assertEquals(-0.045f, motion.pose().dx, 1e-3f)
    }

    @Test
    fun `拖动跟手且抬手回中`() {
        val motion = DepthParallaxMotion()
        motion.dragBy(0.5f, -0.25f)
        assertEquals(0.5f * 0.045f, motion.pose().dx, 1e-6f)
        assertEquals(-0.25f * 0.045f, motion.pose().dy, 1e-6f)
        motion.endDrag()
        repeat(400) { motion.step(0.02f) }
        assertFalse("回中后弹簧应停住", motion.moving)
        assertEquals(0f, motion.pose().dx, 1e-3f)
        assertEquals(0f, motion.pose().dy, 1e-3f)
    }

    @Test
    fun `拖动越界被截断`() {
        val motion = DepthParallaxMotion()
        motion.dragBy(5f, -5f)
        assertEquals(0.045f, motion.pose().dx, 1e-6f)
        assertEquals(-0.045f, motion.pose().dy, 1e-6f)
    }

    @Test
    fun `缩放随姿态增大且不小于一`() {
        val motion = DepthParallaxMotion()
        assertEquals(1f, motion.pose().scale, 1e-6f)
        motion.dragBy(0.5f, 0f)
        val half = motion.pose().scale
        assertTrue("应为放大，实际 $half", half > 1f)
        motion.dragBy(0.5f, 0f)
        assertTrue("位移越大缩放越大", motion.pose().scale > half)
    }

    @Test
    fun `拖动期间不接受陀螺仪目标`() {
        val motion = DepthParallaxMotion()
        motion.dragBy(0.4f, 0f)
        motion.onGyro(floatArrayOf(0f, 30f, 0f), 1_000_000L)
        motion.onGyro(floatArrayOf(0f, 30f, 0f), 21_000_000L)
        motion.onGyro(floatArrayOf(0f, 30f, 0f), 41_000_000L)
        assertEquals(0.4f * 0.045f, motion.pose().dx, 1e-4f)
    }

    @Test
    fun `reset 后归零并重建基准`() {
        val motion = DepthParallaxMotion()
        var ts = feed(motion, 0L, 4, 0f)
        ts = feed(motion, ts, 5, 0f, 1f)
        motion.reset()
        assertEquals(0f, motion.pose().dx, 1e-6f)
        assertEquals(1f, motion.pose().scale, 1e-6f)
        assertFalse(motion.onGyro(floatArrayOf(0f, 0f, 0f), ts + step))
    }
}
