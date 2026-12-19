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

    @Test fun glassTracksTheFingerBeforeWallpaperAppears() {
        val layout = Motion.layout(2376, 3f, true)
        var last = -3000f
        for (i in 1..100) {
            val f = Motion.frame(i / 100f, 0, 0f, false)
            val y = layout.mediaTop + f.offset * 2376
            assertTrue(y > last)
            last = y
            if (i in 20..65) {
                assertEquals(0f, f.wallpaper, 0f)
                assertEquals(1f, f.rim, 0f)
                assertEquals(1f, f.buttons, 0f)
            }
        }
        assertEquals(0f, Motion.frame(1f, 0, 0f, false).rim, 0f)
    }

    @Test fun reservesSeparateRowsForControlsAndMedia() {
        for (height in listOf(1530, 1800, 2376, 3168)) {
            val active = Motion.layout(height, 3f, true)
            val empty = Motion.layout(height, 3f, false)
            assertEquals(0, empty.mediaHeight)
            assertEquals(if (height < 1710) 0 else 402, active.mediaHeight)
            assertTrue(active.mediaTop >= active.listEnd)
            assertTrue(active.mediaTop + active.mediaHeight < active.buttonTop)
            assertTrue(active.listEnd <= empty.listEnd)
            assertTrue(active.listEnd > height * .50f)
        }
    }

    @Test fun clockFitsAboveFirstVisibleNotification() {
        assertEquals(525f, Motion.clockLimit(2376, 525f), 0f)
        assertEquals(450f, Motion.clockLimit(1000, 825f), .01f)
        assertEquals(0f, Motion.clockLimit(2376, Float.NaN), 0f)
        assertEquals(0f, Motion.clockLimit(2376, -120f), 0f)
    }

    @Test fun longOrEmptyStackAlwaysTravelsWithTheDrag() {
        assertEquals(430f, Motion.notificationOffset(1000, 200f, 400f, 0f, 850), .01f)
        assertEquals(200f, Motion.notificationOffset(1000, 200f, 400f, 0f, 600), .01f)
        assertEquals(0f, Motion.notificationOffset(1000, 200f, 990f, 0f, 850), 0f)
        for (top in listOf(200f, -1f, Float.MAX_VALUE, Float.NaN)) {
            assertEquals(-500f, Motion.notificationOffset(1000, top, 990f, -.5f, 850), 0f)
        }
    }
}
