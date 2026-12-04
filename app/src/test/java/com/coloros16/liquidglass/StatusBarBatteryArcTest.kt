package com.coloros16.liquidglass

import com.coloros16.liquidglass.hook.statusbar.batteryArcSweepDeg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 电量弧长按电量线性映射：低电量区必须仍随电量变化。 */
class StatusBarBatteryArcTest {

    private val span = 240f

    @Test
    fun fullBatteryCoversWholeTrack() {
        assertEquals(span, batteryArcSweepDeg(100, span), 0.001f)
    }

    @Test
    fun halfBatteryIsHalfSpan() {
        assertEquals(120f, batteryArcSweepDeg(50, span), 0.001f)
    }

    @Test
    fun quarterBatteryIsQuarterSpan() {
        assertEquals(60f, batteryArcSweepDeg(25, span), 0.001f)
    }

    @Test
    fun twentyPercentIsFortyEightDegrees() {
        assertEquals(48f, batteryArcSweepDeg(20, span), 0.001f)
    }

    @Test
    fun onePercentIsTwoPointFourDegrees() {
        assertEquals(2.4f, batteryArcSweepDeg(1, span), 0.001f)
    }

    @Test
    fun zeroBatteryIsZeroSweep() {
        assertEquals(0f, batteryArcSweepDeg(0, span), 0.001f)
    }

    /** 用户报的缺陷本身：20% 与 1% 曾因角度下限完全同形。 */
    @Test
    fun lowLevelsStayDistinguishable() {
        assertTrue(batteryArcSweepDeg(20, span) - batteryArcSweepDeg(1, span) > 40f)
    }

    @Test
    fun strictlyDecreasingAcrossLowRange() {
        var prev = Float.MAX_VALUE
        for (level in 25 downTo 1) {
            val s = batteryArcSweepDeg(level, span)
            assertTrue("level=$level sweep=$s should be < $prev", s < prev)
            prev = s
        }
    }

    @Test
    fun outOfRangeLevelsClampToTrack() {
        assertEquals(span, batteryArcSweepDeg(200, span), 0.001f)
        assertEquals(0f, batteryArcSweepDeg(-5, span), 0.001f)
    }
}
