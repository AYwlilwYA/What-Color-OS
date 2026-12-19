package com.coloros16.liquidglass.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QsProgressSolidFillTest {
    @Test fun exactAffectedRomOnly() {
        assertTrue(QsProgressSolidFill.accepts("17.99.02.1020"))
        assertFalse(QsProgressSolidFill.accepts("17.99.02"))
        assertFalse(QsProgressSolidFill.accepts("17.99.02.1021"))
        assertFalse(QsProgressSolidFill.accepts("17.99.02.10200"))
        assertFalse(QsProgressSolidFill.accepts(null))
    }

    @Test fun idleOpenDragReleaseAndReopenUseSameWhite() {
        var nativeColor = 0x11223344
        val painted = mutableListOf<Int>()
        fun idle() = QsProgressSolidFill.withProgressColor({ nativeColor }, { nativeColor = it }) {
            painted.add(nativeColor)
        }
        idle()
        painted.add(QsProgressSolidFill.WHITE_FILL)
        nativeColor = 0x22334455 // ROM's next color update after release
        idle()
        assertEquals(0x22334455, nativeColor)
        idle()
        assertEquals(listOf(0x66FFFFFF, 0x66FFFFFF, 0x66FFFFFF, 0x66FFFFFF), painted)
        assertEquals(0x22334455, nativeColor)
    }

    @Test fun restoresNativeColorWhenDrawingThrows() {
        var color = 0x11223344
        val expected = IllegalStateException("native draw")
        val actual = runCatching {
            QsProgressSolidFill.withProgressColor({ color }, { color = it }) { throw expected }
        }
        assertEquals(expected, actual.exceptionOrNull())
        assertEquals(0x11223344, color)
    }
}
