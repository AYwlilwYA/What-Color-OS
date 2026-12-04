package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.LunarDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LunarDateTest {

    private fun lunar(year: Int, month: Int, day: Int): String? =
        LunarDate.text(LocalDate.of(year, month, day))

    @Test
    fun tenthMonthTwentieth() {
        assertEquals("十月二十", lunar(2026, 11, 28))
    }

    @Test
    fun firstDayCarriesMonthName() {
        assertEquals("正月初一", lunar(2026, 2, 17))
        assertEquals("十月初一", lunar(2026, 11, 9))
    }

    @Test
    fun festivals() {
        assertEquals("八月十五", lunar(2026, 9, 25))
        assertEquals("五月初五", lunar(2026, 6, 19))
    }

    @Test
    fun newYearVectors() {
        assertEquals("正月初一", lunar(2020, 1, 25))
        assertEquals("正月初一", lunar(2021, 2, 12))
        assertEquals("正月初一", lunar(2022, 2, 1))
        assertEquals("正月初一", lunar(2023, 1, 22))
        assertEquals("正月初一", lunar(2024, 2, 10))
        assertEquals("正月初一", lunar(2025, 1, 29))
        assertEquals("正月初一", lunar(2027, 2, 6))
        assertEquals("正月初一", lunar(2028, 1, 26))
        assertEquals("正月初一", lunar(2033, 1, 31))
        assertEquals("正月初一", lunar(2034, 2, 19))
    }

    @Test
    fun leapMonthIsPrefixed() {
        assertEquals("闰六月初一", lunar(2025, 7, 25))
        assertEquals("七月初一", lunar(2025, 8, 23))
    }

    @Test
    fun lateMonthsUseSeasonalNames() {
        assertEquals("冬月初一", lunar(2026, 12, 9))
        assertEquals("腊月初一", lunar(2027, 1, 8))
    }

    @Test
    fun tableEdges() {
        assertEquals("正月初一", lunar(1900, 1, 31))
        assertNull(lunar(1900, 1, 30))
        assertNull(LunarDate.text(LocalDate.of(2101, 2, 1)))
    }

    @Test
    fun everyDateInRangeHasText() {
        var date = LocalDate.of(1900, 1, 31)
        val end = LocalDate.of(2100, 12, 31)
        while (!date.isAfter(end)) {
            assertNotNull(date.toString(), LunarDate.text(date))
            date = date.plusDays(1)
        }
    }

    @Test
    fun oneNewYearPerGregorianYearInKnownWindow() {
        val years = ArrayList<Int>()
        var date = LocalDate.of(1900, 1, 31)
        val end = LocalDate.of(2100, 12, 31)
        while (!date.isAfter(end)) {
            if (LunarDate.text(date) == "正月初一") {
                val inWindow = (date.monthValue == 1 && date.dayOfMonth >= 21) ||
                    (date.monthValue == 2 && date.dayOfMonth <= 21)
                assertTrue("new year out of window: $date", inWindow)
                years.add(date.year)
            }
            date = date.plusDays(1)
        }
        assertEquals(201, years.size)
        assertEquals(1900, years.first())
        assertEquals(2100, years.last())
        for (i in 1 until years.size) {
            assertEquals("year gap at $i: ${years[i - 1]} -> ${years[i]}", years[i - 1] + 1, years[i])
        }
    }
}
