package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodMotionWindow
import com.coloros16.liquidglass.engine.AodSpinGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 息屏起播窗口：速度线性递减到零，窗口结束后自转不再推进，混色与倾斜不受影响。 */
class AodMotionWindowContractTest {

    private val rate = 40f

    @Test
    fun speedDecaysLinearlyToZero() {
        assertEquals(1f, AodMotionWindow.speed(0L), 1e-6f)
        assertEquals(0.75f, AodMotionWindow.speed(750L), 1e-6f)
        assertEquals(0.5f, AodMotionWindow.speed(1500L), 1e-6f)
        assertEquals(0.25f, AodMotionWindow.speed(2250L), 1e-6f)
        assertEquals(0f, AodMotionWindow.speed(3000L), 1e-6f)
        assertEquals(0f, AodMotionWindow.speed(6000L), 1e-6f)
        assertEquals("未进入息屏按满速", 1f, AodMotionWindow.speed(-100L), 1e-6f)
    }

    @Test
    fun speedIsMonotonicInsideWindow() {
        var last = 1.01f
        for (i in 0..30) {
            val s = AodMotionWindow.speed(i * 100L)
            assertTrue("i=$i speed=$s 不得回升", s <= last + 1e-6f)
            last = s
        }
        assertEquals(0f, last, 1e-6f)
    }

    @Test
    fun runningCoversWindowOnly() {
        assertTrue(AodMotionWindow.running(-1L))
        assertTrue(AodMotionWindow.running(0L))
        assertTrue(AodMotionWindow.running(2999L))
        assertFalse(AodMotionWindow.running(3000L))
        assertFalse(AodMotionWindow.running(10_000L))
    }

    /** 逐帧累加与「每帧按当时速度乘帧间隔」的参考推进逐位一致。 */
    @Test
    fun perFrameAccumulationMatchesReferenceAdvance() {
        val dtMs = 16L
        var mine = 0f
        var reference = 0f
        var elapsedMs = 0L
        while (elapsedMs < 4000L) {
            mine += rate * (dtMs / 1000f) * AodMotionWindow.speed(elapsedMs)
            reference += rate * (dtMs / 1000f) * (1f - elapsedMs / 3000f).coerceIn(0f, 1f)
            elapsedMs += dtMs
        }
        assertEquals(reference, mine, 1e-4f)
    }

    /** 窗口内总转角等于速度曲线积分：40°/s × 1.5s = 60°。 */
    @Test
    fun totalRotationEqualsIntegralOfSpeed() {
        var angle = 0f
        for (ms in 0 until 3000) {
            angle += rate * 0.001f * AodMotionWindow.speed(ms.toLong())
        }
        assertEquals(60f, angle, 0.05f)
    }

    @Test
    fun windowEndStopsSpinButNotOtherMotion() {
        assertTrue(AodSpinGate.stillAnimating(true, true, 12f, 0f, 0f, spinWindowRunning = true))
        assertFalse(AodSpinGate.stillAnimating(true, true, 12f, 0f, 0f, spinWindowRunning = false))
        assertTrue("混色不受窗口约束", AodSpinGate.stillAnimating(true, true, 12f, 40f, 0f, spinWindowRunning = false))
        assertTrue(
            "照片倾斜不受窗口约束",
            AodSpinGate.stillAnimating(true, false, 0f, 0f, 8f, tiltEnabled = true, spinWindowRunning = false),
        )
        assertFalse("总闸关仍然全停", AodSpinGate.stillAnimating(false, true, 12f, 40f, 8f, true, false))
    }
}
