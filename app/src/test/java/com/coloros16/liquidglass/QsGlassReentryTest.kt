package com.coloros16.liquidglass

import com.coloros16.liquidglass.hook.QsGlassReentry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QsGlassReentryTest {
    @Test fun pageEdgesReturnAsSoonAsOnePixelEnters() {
        fun outside(x: Int) = QsGlassReentry.outside(x, 248, 0f, 1440f)
        for (x in listOf(1494, 1580, 1440, -248, -300)) assertTrue(outside(x))
        for (x in listOf(-247, 0, 1192, 1439)) assertFalse(outside(x))
    }

    @Test fun verticalPagesCanReenterFromBothEnds() {
        assertTrue(QsGlassReentry.outside(-248, 248, 0f, 3168f))
        assertTrue(QsGlassReentry.outside(3168, 248, 0f, 3168f))
        assertFalse(QsGlassReentry.outside(3167, 248, 0f, 3168f))
        assertFalse(QsGlassReentry.outside(-247, 248, 0f, 3168f))
    }

    @Test fun invalidGeometryDoesNotBlockNormalRetries() {
        assertFalse(QsGlassReentry.outside(1580, 0, 0f, 1440f))
        assertFalse(QsGlassReentry.outside(1580, 248, 0f, 0f))
    }
}
