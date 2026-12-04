package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.FlashCardSensorMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 闪卡传感器姿态：首帧建基准、静止归零、角度截断、临界阻尼弹簧收敛与方向符号。
 */
class FlashCardSensorMotionTest {

    private val step = 20_000_000L

    /** 按固定角速度喂 n 条事件，返回最后时间戳。 */
    private fun feed(
        motion: FlashCardSensorMotion,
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
    fun `首帧只建基准不产生姿态`() {
        val motion = FlashCardSensorMotion()
        assertFalse(motion.onGyro(floatArrayOf(5f, 5f, 0f), 1_000_000_000L))
        assertEquals(0f, motion.sensorX, 1e-6f)
        assertEquals(0f, motion.sensorY, 1e-6f)
    }

    @Test
    fun `静止喂帧姿态恒为零`() {
        val motion = FlashCardSensorMotion()
        var ts = 0L
        repeat(4) { ts = feed(motion, ts, 1, 0f) }
        ts = feed(motion, ts, 80, 0f)
        assertEquals(0f, motion.sensorX, 1e-6f)
        assertEquals(0f, motion.sensorY, 1e-6f)
    }

    @Test
    fun `倾斜后弹簧收敛到角度换算值`() {
        val motion = FlashCardSensorMotion()
        var ts = feed(motion, 0L, 4, 0f)
        ts = feed(motion, ts, 3, 1f)
        ts = feed(motion, ts, 150, 0f)
        val expected = (Math.toDegrees(0.06f.toDouble()) / 51.0).toFloat()
        assertEquals(expected, motion.sensorX, 0.004f)
        assertEquals(0f, motion.sensorY, 1e-5f)
    }

    @Test
    fun `持续旋转被截断到一`() {
        val motion = FlashCardSensorMotion()
        var ts = feed(motion, 0L, 4, 0f)
        ts = feed(motion, ts, 20, 100f)
        ts = feed(motion, ts, 120, 0f)
        assertEquals(1f, motion.sensorX, 1e-4f)
    }

    @Test
    fun `反向旋转出负向姿态`() {
        val motion = FlashCardSensorMotion()
        var ts = feed(motion, 0L, 4, 0f)
        ts = feed(motion, ts, 3, -1f)
        ts = feed(motion, ts, 150, 0f)
        assertTrue("反向应为负，实际 ${motion.sensorX}", motion.sensorX < -0.001f)
    }

    @Test
    fun `两轴各自独立`() {
        val motion = FlashCardSensorMotion()
        var ts = feed(motion, 0L, 4, 0f)
        ts = feed(motion, ts, 3, 0f, 1f)
        ts = feed(motion, ts, 150, 0f, 0f)
        assertTrue("Y 轴应有正值，实际 ${motion.sensorY}", motion.sensorY > 0.001f)
        assertEquals(0f, motion.sensorX, 1e-5f)
    }

    @Test
    fun `reset 后姿态归零`() {
        val motion = FlashCardSensorMotion()
        var ts = feed(motion, 0L, 4, 0f)
        ts = feed(motion, ts, 5, 1f)
        motion.reset()
        assertEquals(0f, motion.sensorX, 1e-6f)
        assertFalse(motion.onGyro(floatArrayOf(0f, 0f, 0f), ts + step))
    }

    @Test
    fun `零点三度以内的姿态漂移不更新目标`() {
        val motion = FlashCardSensorMotion()
        var ts = feed(motion, 0L, 4, 0f)
        var changed = false
        repeat(13) {
            ts += step
            changed = changed or motion.onGyro(floatArrayOf(0.02f, 0f, 0f), ts)
        }
        assertFalse("累计 0.298° 未过闸门，不应出帧", changed)
        assertEquals(0f, motion.sensorX, 1e-6f)
    }

    @Test
    fun `越过零点三度才更新目标并出帧`() {
        val motion = FlashCardSensorMotion()
        var ts = feed(motion, 0L, 4, 0f)
        var changedAt = -1
        repeat(20) { i ->
            ts += step
            if (changedAt < 0 && motion.onGyro(floatArrayOf(0.02f, 0f, 0f), ts)) changedAt = i
        }
        assertEquals("第 14 条累计 0.321° 首次过闸门", 13, changedAt)
        assertTrue(motion.sensorX > 0f)
    }
}
