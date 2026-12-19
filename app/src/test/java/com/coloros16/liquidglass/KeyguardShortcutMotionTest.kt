package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.KeyguardShortcutMotion as Motion
import org.junit.Assert.*
import org.junit.Test

class KeyguardShortcutMotionTest {
    @Test fun visibleCircleIsIndependentFromTouchPadding() {
        assertEquals(1.05f, Motion.scale(151.2f, 144f, 240f, 3f), .0001f)
        assertEquals(1.05f, Motion.scale(201.6f, 192f, 192f, 4f), .0001f)
    }

    @Test fun touchAreaHasMinimumAndInvalidSizingKeepsOriginal() {
        assertEquals(.6f, Motion.scale(10f, 144f, 240f, 3f), .0001f)
        assertEquals(1f, Motion.scale(Float.NaN, 144f, 240f, 3f), 0f)
        assertEquals(1f, Motion.scale(200f, 144f, 0f, 3f), 0f)
        assertEquals(1.85f, Motion.scale(900f, 144f, 240f, 3f), 0f)
    }

    @Test fun releaseStartsAtCurrentPressure() {
        val mid = Motion.pressure(0f, true, 35)
        assertTrue(mid in .01f.. .99f)
        assertEquals(mid, Motion.pressure(mid, false, 0), .0001f)
        assertEquals(0f, Motion.pressure(mid, false, Motion.RELEASE_MS), 0f)
        assertEquals(1f, Motion.pressure(0f, true, Motion.PRESS_MS), 0f)
    }

    @Test fun nativeLaunchKeepsControl() {
        assertTrue(Motion.canCompose(1f, 0f, 192, 192))
        assertFalse(Motion.canCompose(.82f, 0f, 192, 192))
        assertFalse(Motion.canCompose(1f, 400f, 192, 192))
        assertFalse(Motion.canCompose(1f, 0f, 0, 0))
    }

    @Test fun restoreDoesNotOverwriteSystemMotion() {
        assertTrue(Motion.owns(1f, 1.00001f))
        assertFalse(Motion.owns(1.12f, 1f))
        assertFalse(Motion.owns(Float.NaN, 0f))
    }
}
