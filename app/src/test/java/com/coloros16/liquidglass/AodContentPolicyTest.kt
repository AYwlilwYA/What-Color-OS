package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodContentPolicy
import com.coloros16.liquidglass.engine.AodContentPolicy.Mode
import com.coloros16.liquidglass.engine.LockHeaderLayout
import com.coloros16.liquidglass.engine.PaintOccupancy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AodContentPolicyTest {
    @Test fun processFamiliesAreDistinct() {
        for (i in listOf(0, 1, 1001, 1002)) assertEquals(Mode.CLASSIC, AodContentPolicy.mode(i))
        for (i in listOf(2, 3, 2001, 2002, 2003)) assertEquals(Mode.WORKSHOP, AodContentPolicy.mode(i))
        for (i in listOf(4001, 4002, 5001, 5002, 5003)) assertEquals(Mode.PANORAMIC, AodContentPolicy.mode(i))
        for (i in listOf(null, -1, 6, 3001, 4003, 5004)) assertEquals(Mode.UNKNOWN, AodContentPolicy.mode(i))
    }

    @Test fun classicNeverUsesLockStackOrPlugin() {
        for (mode in listOf(Mode.CLASSIC, Mode.WORKSHOP, Mode.UNKNOWN)) {
            val empty = AodContentPolicy.resolve(mode, 2000f, 12f, 0f, 400f, 600f)
            assertFalse(empty.nativeNotifications)
            assertEquals(0f, empty.safeTop, 0f)
            val row = AodContentPolicy.resolve(mode, 2000f, 12f, 900f, 400f, 600f)
            assertTrue(row.nativeNotifications)
            assertEquals(888f, row.safeTop, 0f)
        }
    }

    @Test fun panoramaKeepsFirstVisibleBoundaryAndSeparatesWidgetFromNotification() {
        val widget = AodContentPolicy.resolve(Mode.PANORAMIC, 2000f, 12f, 0f, 0f, 600f)
        assertFalse(widget.nativeNotifications)
        assertEquals(588f, widget.safeTop, 0f)
        val stack = AodContentPolicy.resolve(Mode.PANORAMIC, 2000f, 12f, 900f, 500f, 600f)
        assertTrue(stack.nativeNotifications)
        assertTrue(stack.panoramic)
        assertEquals(488f, stack.safeTop, 0f)
    }

    @Test fun offscreenAndInvalidCandidatesDoNotStealSlots() {
        val empty = AodContentPolicy.resolve(Mode.PANORAMIC, 2000f, 12f, Float.NaN, -1f, 2100f)
        assertFalse(empty.nativeNotifications)
        assertEquals(0f, empty.safeTop, 0f)
    }

    @Test fun widgetReturnsWhenNotificationReleasesSpace() {
        val boxes = listOf(PaintOccupancy.Box(100f, 200f, 180f, 140f))
        fun place(top: Float): LockHeaderLayout.Layout {
            val snapshot = AodContentPolicy.resolve(Mode.PANORAMIC, 2000f, 16f, 0f, top, 0f)
            return LockHeaderLayout.solve(boxes, 1000f, 2000f, 440f, snapshot.safeTop)
        }
        val before = place(0f).slots.single()
        assertTrue(before.box.top > 440f)
        assertTrue(place(480f).slots.isEmpty())
        assertTrue(place(610f).slots.single().box.bottom <= 594f)
        assertEquals(before.box.top, place(0f).slots.single().box.top, 0f)
    }
}
