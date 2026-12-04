package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.LunarDate
import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonScenePhrase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 月相真值契约：农历日到相位值、相位到月球/光照欧拉角插值、锁屏落地点下标选择。
 */
class MoonScenePhraseContractTest {

    @Test
    fun lunarDayTableCarriesThirtyVendorValues() {
        val table = MoonScenePhrase.LUNAR_DAY_PHASE
        assertEquals(30, table.size)
        assertEquals(-100f, table[0], 0f)
        assertEquals(-42f, table[9], 0f)
        assertEquals(0f, table[14], 0f)
        assertEquals(33f, table[19], 0f)
        assertEquals(100f, table[29], 0f)
    }

    @Test
    fun lunarDayTableIsMonotonic() {
        val table = MoonScenePhrase.LUNAR_DAY_PHASE
        for (i in 1 until table.size) {
            assertTrue("相位必须随农历日递增: ${table[i - 1]} -> ${table[i]}", table[i] > table[i - 1])
        }
    }

    @Test
    fun phaseOfLunarDayFallsBackToDefault() {
        assertEquals(MoonScenePhrase.DEFAULT_PHASE, MoonScenePhrase.phaseOfLunarDay(null), 0f)
        assertEquals(MoonScenePhrase.DEFAULT_PHASE, MoonScenePhrase.phaseOfLunarDay(0), 0f)
        assertEquals(MoonScenePhrase.DEFAULT_PHASE, MoonScenePhrase.phaseOfLunarDay(31), 0f)
        assertEquals(-100f, MoonScenePhrase.phaseOfLunarDay(1), 0f)
        assertEquals(100f, MoonScenePhrase.phaseOfLunarDay(30), 0f)
    }

    @Test
    fun defaultPhaseSitsInsideTable() {
        val phase = MoonScenePhrase.DEFAULT_PHASE
        val first = MoonSceneCamera.MOON_PHRASES.first().data[0]
        val last = MoonSceneCamera.MOON_PHRASES.last().data[0]
        assertTrue("默认相位 $phase 必须落在相位表 [$first, $last] 内", phase > first && phase < last)
    }

    @Test
    fun aodPoseAtAnchorsReturnsTableRow() {
        val moon = FloatArray(3)
        val light = FloatArray(3)
        var shell = MoonScenePhrase.aodPose(-100f, moon, light)
        val first = MoonSceneCamera.MOON_PHRASES.first()
        assertEquals(first.moonRot[1], moon[1], 1e-4f)
        assertEquals(first.lightRot[1], light[1], 1e-4f)
        assertEquals(first.data[1], shell, 1e-4f)

        shell = MoonScenePhrase.aodPose(0f, moon, light)
        val zero = MoonSceneCamera.MOON_PHRASES[7]
        assertEquals(zero.moonRot[0], moon[0], 1e-4f)
        assertEquals(zero.moonRot[1], moon[1], 1e-4f)
        assertEquals(zero.lightRot[0], light[0], 1e-4f)
        assertEquals(1f, shell, 1e-4f)

        shell = MoonScenePhrase.aodPose(100f, moon, light)
        val last = MoonSceneCamera.MOON_PHRASES.last()
        assertEquals(last.moonRot[1], moon[1], 1e-4f)
        assertEquals(last.lightRot[1], light[1], 1e-4f)
        assertEquals(last.data[1], shell, 1e-4f)
    }

    @Test
    fun aodPoseInterpolatesHalfwayBetweenAnchors() {
        val moon = FloatArray(3)
        val light = FloatArray(3)
        val shell = MoonScenePhrase.aodPose(-95f, moon, light)
        assertEquals(-2.75f, light[0], 1e-4f)
        assertEquals(-161.5f, light[1], 1e-4f)
        assertEquals(90f, light[2], 1e-4f)
        assertEquals(17.24f, moon[0], 1e-4f)
        assertEquals(99.89f, moon[1], 1e-4f)
        assertEquals(0.25f, shell, 1e-4f)
    }

    @Test
    fun aodPoseClampsOutOfRange() {
        val moon = FloatArray(3)
        val light = FloatArray(3)
        val low = MoonScenePhrase.aodPose(-500f, moon, light)
        assertEquals(MoonSceneCamera.MOON_PHRASES.first().data[1], low, 0f)
        assertEquals(MoonSceneCamera.MOON_PHRASES.first().moonRot[2], moon[2], 0f)
        val high = MoonScenePhrase.aodPose(500f, moon, light)
        assertEquals(MoonSceneCamera.MOON_PHRASES.last().data[1], high, 0f)
        assertEquals(MoonSceneCamera.MOON_PHRASES.last().lightRot[0], light[0], 0f)
    }

    @Test
    fun aodPoseCoversEveryGapWithoutLeavingTable() {
        val moon = FloatArray(3)
        val light = FloatArray(3)
        val table = MoonSceneCamera.MOON_PHRASES
        for (i in 0 until table.size - 1) {
            val lo = table[i].data[0]
            val hi = table[i + 1].data[0]
            val mid = (lo + hi) / 2f
            MoonScenePhrase.aodPose(mid, moon, light)
            for (k in 0 until 3) {
                val minMoon = minOf(table[i].moonRot[k], table[i + 1].moonRot[k])
                val maxMoon = maxOf(table[i].moonRot[k], table[i + 1].moonRot[k])
                assertTrue("插值必须落在相邻两行之间", moon[k] in minMoon..maxMoon)
                val minLight = minOf(table[i].lightRot[k], table[i + 1].lightRot[k])
                val maxLight = maxOf(table[i].lightRot[k], table[i + 1].lightRot[k])
                assertTrue("光照插值必须落在相邻两行之间", light[k] in minLight..maxLight)
            }
        }
    }

    @Test
    fun lockLandingReusesIndexWhenPreviousWasStaticLock() {
        val picked = MoonScenePhrase.lockLandingIndex(true, 7, Random(1234))
        assertEquals(7, picked)
    }

    @Test
    fun lockLandingDrawsFreshIndexOtherwise() {
        val expected = Random(42).nextInt(MoonSceneCamera.LOCK_PHRASES.size)
        val picked = MoonScenePhrase.lockLandingIndex(false, 7, Random(42))
        assertEquals(expected, picked)
    }

    @Test
    fun lockLandingFallsBackWhenPreviousIndexOutOfRange() {
        val expected = Random(9).nextInt(MoonSceneCamera.LOCK_PHRASES.size)
        val picked = MoonScenePhrase.lockLandingIndex(true, 99, Random(9))
        assertEquals(expected, picked)
    }

    @Test
    fun lunarDateDayMatchesMonthDayText() {
        assertEquals(20, LunarDate.dayOf(LocalDate.of(2026, 11, 28)))
        assertEquals(1, LunarDate.dayOf(LocalDate.of(1900, 1, 31)))
        assertEquals(1, LunarDate.dayOf(LocalDate.of(2025, 7, 25)))
        assertNull(LunarDate.dayOf(LocalDate.of(1900, 1, 30)))
        assertNull(LunarDate.dayOf(LocalDate.of(2101, 2, 1)))
    }

    @Test
    fun lunarDaySequenceOnlyIncrementsOrResets() {
        var date = LocalDate.of(1900, 1, 31)
        val end = LocalDate.of(2100, 12, 31)
        var prev = LunarDate.dayOf(date)
        assertEquals(1, prev)
        date = date.plusDays(1)
        while (!date.isAfter(end)) {
            val day = LunarDate.dayOf(date)
            assertTrue("农历日必须在 1..30: $date -> $day", day != null && day in 1..30)
            assertTrue(
                "相邻两天只能 +1 或回到初一: $date $prev -> $day",
                day == prev!! + 1 || day == 1,
            )
            prev = day
            date = date.plusDays(1)
        }
    }

    @Test
    fun phaseOfDateUsesLunarDay() {
        assertEquals(33f, MoonScenePhrase.phaseOf(LocalDate.of(2026, 11, 28)), 0f)
        assertEquals(MoonScenePhrase.DEFAULT_PHASE, MoonScenePhrase.phaseOf(LocalDate.of(2101, 2, 1)), 0f)
    }

    @Test
    fun phraseTableIsFifteenRows() {
        assertEquals(15, MoonSceneCamera.MOON_PHRASES.size)
        assertEquals(15, MoonSceneCamera.LOCK_PHRASES.size)
        assertEquals(5, MoonSceneCamera.HOME_PHRASES.size)
    }

    @Test
    fun illuminatedFractionPeaksAtFullMoon() {
        assertEquals(1f, MoonScenePhrase.illuminatedFraction(15), 1e-3f)
        assertEquals(0f, MoonScenePhrase.illuminatedFraction(30), 1e-3f)
        assertTrue("初一必须几乎全暗", MoonScenePhrase.illuminatedFraction(1) < 0.05f)
        assertEquals(0.75f, MoonScenePhrase.illuminatedFraction(10), 1e-3f)
        assertEquals(0.75f, MoonScenePhrase.illuminatedFraction(20), 1e-3f)
        assertEquals(0.5f, MoonScenePhrase.illuminatedFraction(null), 0f)
        assertEquals(0f, MoonScenePhrase.illuminatedFraction(99), 1e-3f)
    }

    @Test
    fun phaseLightPointsAtCameraOnFullMoon() {
        val out = FloatArray(3)
        MoonScenePhrase.phaseLightDirection(15, out)
        assertEquals(0f, out[0], 1e-4f)
        assertEquals(0f, out[1], 1e-4f)
        assertEquals(-1f, out[2], 1e-4f)
    }

    @Test
    fun phaseLightKeepsNewMoonUnlit() {
        val out = FloatArray(3)
        MoonScenePhrase.phaseLightDirection(30, out)
        assertTrue("三十光源必须在月球背面: z=${out[2]}", out[2] > 0.99f)
        MoonScenePhrase.phaseLightDirection(1, out)
        assertTrue("初一几乎全暗: z=${out[2]}", out[2] > 0.9f)
    }

    @Test
    fun phaseLightSideFollowsWaxingWaning() {
        val out = FloatArray(3)
        MoonScenePhrase.phaseLightDirection(10, out)
        assertTrue("上弦前后亮面在屏幕右（光源偏 -X）: x=${out[0]}", out[0] < -0.5f)
        MoonScenePhrase.phaseLightDirection(20, out)
        assertTrue("下弦前后亮面在屏幕左（光源偏 +X）: x=${out[0]}", out[0] > 0.5f)
    }

    @Test
    fun phaseLightDirectionIsUnitLength() {
        val out = FloatArray(3)
        for (day in 1..30) {
            MoonScenePhrase.phaseLightDirection(day, out)
            val len = sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2])
            assertEquals("第 $day 天光照方向必须是单位向量", 1f, len, 1e-4f)
        }
    }
}
