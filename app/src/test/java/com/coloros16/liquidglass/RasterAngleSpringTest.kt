package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.RasterAngleSpring
import com.coloros16.liquidglass.engine.effect.RasterRotationMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 光栅角度弹簧契约：参数同原版 RasterAnimator、临界阻尼无过冲、收敛即停。 */
class RasterAngleSpringTest {

    private fun run(target: Float, seconds: Float, dt: Float = 1f / 60f, spring: RasterAngleSpring = RasterAngleSpring()): RasterAngleSpring {
        spring.reset(0f)
        spring.setTarget(target)
        val steps = Math.round(seconds / dt)
        repeat(steps) { spring.step(dt) }
        return spring
    }

    @Test
    fun `缺省参数同原版配置`() {
        val spring = RasterAngleSpring()
        assertEquals(1f, spring.durationFor(10f), 1e-6f)
        assertEquals(3f, spring.durationFor(30f), 1e-6f)
        assertEquals(3f, spring.durationFor(-48f), 1e-6f)
        assertEquals(1f, spring.dampingRatio(), 1e-6f)
    }

    @Test
    fun `临界阻尼自然频率取原版公式`() {
        val w = RasterAngleSpring.naturalFrequency(1f, 1f)
        assertEquals((2.0 * Math.PI / (Math.log(2.0) * 1.0)).toFloat(), w, 1e-4f)
        val w3 = RasterAngleSpring.naturalFrequency(3f, 1f)
        assertEquals(w / 3f, w3, 1e-4f)
    }

    @Test
    fun `临界阻尼单调无过冲`() {
        val spring = RasterAngleSpring()
        spring.reset(0f)
        spring.setTarget(48f)
        var last = 0f
        repeat(300) {
            val p = spring.step(1f / 60f)
            assertTrue("角度应单调不减，当前 $p", p >= last - 1e-3f)
            assertTrue("不得越过目标，当前 $p", p <= 48f + 1e-3f)
            last = p
        }
        assertEquals(48f, last, 0.05f)
    }

    @Test
    fun `一秒档半程前到位九成以上`() {
        val at300 = run(20f, 0.3f).current / 20f
        val at700 = run(20f, 0.7f).current / 20f
        assertTrue("0.3s 应过半，实际 $at300", at300 in 0.6f..0.9f)
        assertTrue("0.7s 应过九成五，实际 $at700", at700 >= 0.95f)
    }

    @Test
    fun `大跳变走三秒档明显更慢`() {
        val small = run(10f, 0.5f).current / 10f
        val large = run(48f, 0.5f).current / 48f
        assertTrue("小跳变 0.5s 应过九成，实际 $small", small >= 0.9f)
        assertTrue("大跳变 0.5s 应不足半数，实际 $large", large < 0.55f)
    }

    @Test
    fun `欠阻尼有回弹`() {
        val spring = RasterAngleSpring(bounce = 0.5f)
        spring.reset(0f)
        spring.setTarget(48f)
        var peak = 0f
        repeat(120) {
            peak = maxOf(peak, spring.step(1f / 60f))
        }
        assertTrue("回弹峰值应高于目标，实际 $peak", peak > 48f * 1.03f)
    }

    @Test
    fun `收敛后停不再推进`() {
        val spring = run(48f, 6f)
        assertTrue("应已收敛", spring.settled)
        assertFalse(spring.isRunning)
        assertEquals(48f, spring.current, 1e-3f)
        assertEquals(48f, spring.step(1f / 60f), 1e-6f)
    }

    @Test
    fun `解析解与帧率无关`() {
        val a = run(20f, 0.4f, 1f / 60f).current
        val b = run(20f, 0.4f, 1f / 120f).current
        assertEquals(a, b, 0.01f)
    }

    @Test
    fun `同目标不重启`() {
        val spring = RasterAngleSpring()
        spring.reset(0f)
        assertTrue(spring.setTarget(20f))
        assertFalse(spring.setTarget(20f))
    }

    @Test
    fun `复位回到起点`() {
        val spring = run(48f, 0.5f)
        spring.reset(0f)
        assertEquals(0f, spring.current, 1e-6f)
        assertTrue(spring.settled)
    }

    @Test
    fun `映射器分段与原口径等价`() {
        val m = RasterRotationMotion.AngleMapper()
        m.progress(0f)
        m.progress(0f)
        for (angle in floatArrayOf(0f, 2.9f, 3.6f, 25f, 51f, 80f, -51f, -10f)) {
            assertEquals(
                "角度 $angle",
                m.progress(angle),
                m.progressOfFixed(m.fixedAngle(angle)),
                1e-6f,
            )
        }
    }

    @Test
    fun `弹簧中间角度连续换进度`() {
        val m = RasterRotationMotion.AngleMapper()
        m.progress(0f)
        m.progress(0f)
        val a = m.progressOfFixed(m.fixedAngle(10f))
        val b = m.progressOfFixed(m.fixedAngle(10f) + 0.5f)
        assertTrue("半度中间态应比整数态略大", b > a)
        // 2 张图端角 23：每图 (23-3)/1=20
        assertEquals(0.5f / 20f, b - a, 1e-6f)
    }

    @Test
    fun `档位随图集帧数切换长档`() {
        val spring = RasterAngleSpring()
        spring.setRange(RasterRotationMotion.maxAngleFor(3), RasterRotationMotion.maxAngleDurationFor(3))
        assertEquals(2f, spring.durationFor(20f), 1e-6f)
        assertEquals(1f, spring.durationFor(19.9f), 1e-6f)
        spring.setRange(RasterRotationMotion.maxAngleFor(4), RasterRotationMotion.maxAngleDurationFor(4))
        assertEquals(3f, spring.durationFor(30f), 1e-6f)
        assertEquals(1f, spring.durationFor(29.9f), 1e-6f)
    }
}
