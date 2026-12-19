package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.IosNotificationMotion as Motion
import org.junit.Assert.*
import org.junit.Test

class IosNotificationMotionTest {
    @Test fun fingerControlsStraightEdgeAndHandsBackWithoutJump() {
        val drag = Motion.Drag()
        val input = Motion.frame(.9f, 0, 0f, false)
        assertEquals(-.5f, drag.follow(input, .5f, true, 0).offset, .001f)
        assertEquals(-.5f, drag.follow(input, null, false, 1).offset, .001f)
        assertTrue(drag.settling)
        assertEquals(input.offset, drag.follow(input, null, false, 107).offset, .001f)
        assertFalse(drag.settling)
    }

    @Test fun notificationScaleChangesEvenForWidthLimitedClock() {
        val values = (50..400 step 5).map { Motion.clockSize(500f, 300f, it) }
        assertTrue(values.zipWithNext().all { (a,b) -> b > a })
        assertEquals(300f, values.last(), .001f)
        assertEquals(0f, Motion.clockSize(500f, -1f, 150), .001f)
    }

    @Test fun lockedControlsAndCollapsedNeverDecorate() {
        for (state in listOf(1, 2, -1)) assertFalse(Motion.frame(1f, state, 0f, false).visible)
        for (t in listOf(0f, -1f, Float.NaN)) assertFalse(Motion.frame(t, 0, 0f, false).visible)
        assertFalse(Motion.frame(1f, 0, 0.1f, false).visible)
        assertFalse(Motion.frame(1f, 0, 0f, true).visible)
    }

    @Test fun buttonsThenCardsThenClockBeforeWallpaper() {
        fun frame(t: Float) = Motion.frame(t, 0, 0f, false)
        assertTrue(frame(0.1f).buttons > frame(0.1f).notifications)
        assertEquals(0f, frame(0.45f).wallpaper, 0f)
        assertEquals(1f, frame(0.45f).notifications, 0f)
        assertTrue(frame(0.9f).clock > frame(0.9f).wallpaper)
        assertFalse(frame(0.95f).interactive)
        val full = frame(1f)
        assertFalse(full.interactive)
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
                assertEquals(1f, f.glass, 0f)
                assertEquals(1f, f.buttons, 0f)
            }
        }
        assertEquals(1f, Motion.frame(1f, 0, 0f, false).glass, 0f)
    }

    @Test fun heldAtBottomKeepsTheGlassUntilRelease() {
        val settle = Motion.Settle()
        val bottom = Motion.frame(1f, 0, 0f, false)
        for (ms in 0L..3000L step 20L) {
            val held = settle.resolve(bottom, true, false, ms)
            assertEquals(0f, held.wallpaper, 0f)
            assertEquals(1f, held.glass, 0f)
            assertFalse(held.interactive)
            assertFalse(settle.animating)
        }
        val released = settle.resolve(bottom, false, false, 3100L)
        assertEquals(0f, released.wallpaper, 0f)
        assertTrue(settle.animating)
        assertEquals(.5f, settle.resolve(bottom, false, false, 3212L).wallpaper, .005f)
        val full = settle.resolve(bottom, false, false, 3325L)
        assertEquals(1f, full.wallpaper, 0f)
        assertEquals(0f, full.glass, 0f)
        assertTrue(full.interactive)
        assertFalse(settle.animating)
    }

    @Test fun flingAndCancellationNeverShowWallpaperOnTheWayDown() {
        val settle = Motion.Settle()
        for (i in 1..99) {
            val f = Motion.frame(i / 100f, 0, 0f, false)
            assertEquals(0f, settle.resolve(f, false, false, i * 20L).wallpaper, 0f)
        }
        val end = Motion.frame(1f, 0, 0f, false)
        for (i in 100..120) assertEquals(0f, settle.resolve(end, false, true, i * 20L).wallpaper, 0f)
        assertFalse(settle.animating)
    }

    @Test fun touchingTheClockCannotRestartOpening() {
        val settle = Motion.Settle()
        val end = Motion.frame(1f, 0, 0f, false)
        val drag = Motion.Drag()
        settle.resolve(end, false, false, 0L)
        val touch = Motion.frame(.94f, 0, 0f, false)
        assertTrue(settle.landed)
        assertTrue(settle.resolve(touch, true, false, 120L).wallpaper > .5f)
        for (i in 0..30) {
            val held = drag.follow(touch, .1f + i * .01f, true, 300L + i, settle.landed)
            val frame = settle.resolve(held, true, false, 300L + i)
            assertEquals(-.06f, frame.offset, .001f)
            assertEquals(1f, frame.wallpaper, 0f)
            assertEquals(0f, frame.glass, 0f)
        }
        assertTrue(settle.resolve(end, false, false, 380L).interactive)
    }

    @Test fun wallpaperFadesContinuouslyAndReversesAtTheSamePosition() {
        val settle = Motion.Settle()
        val end = Motion.frame(1f, 0, 0f, false)
        val fade = (0L..240L step 8).map { settle.resolve(end, false, false, it).wallpaper }
        assertTrue(fade.zipWithNext().all { (a, b) -> b >= a && b - a < .06f })
        fun at(i: Int) = settle.resolve(Motion.frame(i / 100f, 0, 0f, false), true, false, 300).wallpaper
        val values = (1..100).map(::at)
        assertTrue(values.zipWithNext().all { (a, b) -> b >= a && b - a < .03f })
        assertEquals(values.reversed(), (100 downTo 1).map(::at))
        assertEquals(0f, at(20), 0f)
        assertEquals(1f, at(94), 0f)
        settle.resolve(Motion.frame(0f, 0, 0f, false), false, true, 500L)
        assertFalse(settle.landed)
    }

    @Test fun underlayIsOnlyUsedDuringTheFade() {
        assertEquals(0f, Motion.underlay(0f), 0f)
        assertEquals(1f, Motion.underlay(.5f), 0f)
        assertEquals(0f, Motion.underlay(1f), 0f)
        assertTrue((0..100).all { Motion.underlay(it / 100f) in 0f..1f })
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
