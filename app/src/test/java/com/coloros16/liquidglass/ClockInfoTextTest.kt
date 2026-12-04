package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.edit.ClockInfo
import com.coloros16.liquidglass.engine.edit.ClockInfoText
import com.coloros16.liquidglass.engine.edit.WeatherText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ClockInfoTextTest {

    private val date = LocalDate.of(2026, 11, 28)

    @Test
    fun noneHasNoLine() {
        assertNull(ClockInfoText.text(ClockInfo.NONE, date, "12° 阴"))
    }

    @Test
    fun lunarComesFromDate() {
        assertEquals("农历 十月二十", ClockInfoText.text(ClockInfo.LUNAR, date, null))
    }

    @Test
    fun weatherComesFromCaller() {
        assertEquals("12° 阴", ClockInfoText.text(ClockInfo.WEATHER, date, " 12° 阴 "))
    }

    @Test
    fun weatherWithoutReadingHasNoLine() {
        assertNull(ClockInfoText.text(ClockInfo.WEATHER, date, null))
        assertNull(ClockInfoText.text(ClockInfo.WEATHER, date, "   "))
    }

    @Test
    fun weatherTextJoinsAvailableParts() {
        assertEquals("12° 阴", WeatherText.of(12, "阴"))
        assertEquals("12°", WeatherText.of(12, null))
        assertEquals("12°", WeatherText.of(12, "  "))
        assertEquals("阴", WeatherText.of(null, "阴"))
        assertEquals("-3° 雪", WeatherText.of(-3, " 雪 "))
        assertNull(WeatherText.of(null, null))
    }
}
