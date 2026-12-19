package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.IosNotificationMotion as Motion
import org.junit.Assert.*
import org.junit.Test

class IosNotificationMotionTest {
    @Test fun lockedControlsAndCollapsedNeverDecorate() {
        for (state in listOf(1, 2, -1)) assertFalse(Motion.frame(1f, state, 0f, false).visible)
        for (t in listOf(0f, -1f, Float.NaN)) assertFalse(Motion.frame(t, 0, 0f, false).visible)
        assertFalse(Motion.frame(1f, 0, 0.1f, false).visible)
        assertFalse(Motion.frame(1f, 0, 0f, true).visible)
    }

    @Test fun buttonsThenCardsThenWallpaperAndClock() {
        fun frame(t: Float) = Motion.frame(t, 0, 0f, false)
        assertTrue(frame(0.1f).buttons > frame(0.1f).notifications)
        assertEquals(0f, frame(0.45f).wallpaper, 0f)
        assertEquals(1f, frame(0.45f).notifications, 0f)
        assertTrue(frame(0.72f).wallpaper > frame(0.72f).clock)
        assertFalse(frame(0.95f).interactive)
        val full = frame(1f)
        assertTrue(full.interactive)
        assertEquals(0f, full.offset, 0f)
        assertEquals(1f, full.clock, 0f)
        assertEquals(full, frame(1.4f))
        val forward = (0..100).map { frame(it / 100f) }
        assertEquals(forward.reversed(), (100 downTo 0).map { frame(it / 100f) })
        assertTrue(forward.zipWithNext().all { (a,b) -> a.offset <= b.offset && a.clock <= b.clock })
    }

    @Test fun crowdedPanelRetainsOnlyTheNativeClock() {
        assertTrue(Motion.buttonAlpha(Motion.frame(.14f, 0, 0f, false), false) > .8f)
        assertEquals(0f, Motion.buttonAlpha(Motion.frame(1f, 0, 0f, false), false), 0f)
        assertEquals(1f, Motion.buttonAlpha(Motion.frame(1f, 0, 0f, false), true), 0f)
        assertFalse(Motion.largeClock(2376, 368f, 5))
        assertFalse(Motion.largeClock(2376, 525f, 1))
        assertFalse(Motion.largeClock(2376, 795f, 4))
        assertTrue(Motion.largeClock(2376, 800f, 2))
        assertTrue(Motion.largeClock(2376, 1140f, 0))
        assertFalse(Motion.largeClock(2376, Float.NaN, 0))
    }

    @Test fun bottomAnchorLeavesLongListsAndInvalidSizesAlone() {
        assertEquals(430f, Motion.notificationOffset(1000, 200f, 400f, 0f), 0.01f)
        assertEquals(0f, Motion.notificationOffset(1000, 200f, 990f, 0f), 0f)
        assertEquals(-500f, Motion.notificationOffset(1000, 200f, 990f, -0.5f), 0f)
        assertEquals(0f, Motion.notificationOffset(1000, 200f, 199f, 0f), 0f)
    }
}
