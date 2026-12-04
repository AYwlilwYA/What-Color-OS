package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodInfoRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 息屏附加信息行：电量在前、附加信息在后，越界裁剪，空白当没有。 */
class AodInfoRowEngineContractTest {

    @Test
    fun bothMissingGivesNothing() {
        assertNull(AodInfoRow.text(null, null))
    }

    @Test
    fun batteryOnly() {
        assertEquals("100%", AodInfoRow.text(100, null))
        assertEquals("37%", AodInfoRow.text(37, null))
    }

    @Test
    fun extraOnly() {
        assertEquals("农历 十月初五", AodInfoRow.text(null, "农历 十月初五"))
    }

    @Test
    fun batteryThenExtra() {
        assertEquals("100% · 农历 十月初五", AodInfoRow.text(100, "农历 十月初五"))
    }

    @Test
    fun batteryClamped() {
        assertEquals("100%", AodInfoRow.text(150, null))
        assertEquals("0%", AodInfoRow.text(-5, null))
    }

    @Test
    fun blankExtraTreatedAsMissing() {
        assertEquals("88%", AodInfoRow.text(88, ""))
        assertEquals("88%", AodInfoRow.text(88, "   "))
        assertNull(AodInfoRow.text(null, "  "))
    }

    @Test
    fun separatorIsStable() {
        assertEquals(" · ", AodInfoRow.SEPARATOR)
    }
}
