package com.coloros16.liquidglass

import android.view.Gravity
import com.coloros16.liquidglass.hook.SidebarWindowLayout
import com.coloros16.liquidglass.hook.SidebarPreviewSlot
import org.junit.Assert.*
import org.junit.Test

class RightBackSidebarSurfaceTest {
    @Test fun keepsGestureSideWhenOnlyTheCurrentApplicationIsAvailable() {
        val left = requireNotNull(SidebarWindowLayout.place(true, 380f, 1, 20, 700, 1f))
        val right = requireNotNull(SidebarWindowLayout.place(false, 380f, 1, 20, 700, 1f))
        assertEquals(Gravity.TOP or Gravity.LEFT, left.gravity)
        assertEquals(Gravity.TOP or Gravity.RIGHT, right.gravity)
        assertEquals(1, left.count)
        assertEquals(72, left.height)
        assertEquals(left.copy(gravity = right.gravity), right)
        assertEquals(324, left.top)
    }

    @Test fun keepsOneUsableSlotWhenAnotherTaskDoesNotFit() {
        val result = requireNotNull(SidebarWindowLayout.place(true, 500f, 2, 20, 88, 1f))
        assertEquals(1, result.count)
        assertEquals(8, result.top)
        assertNull(SidebarWindowLayout.place(false, 500f, 2, 20, 87, 1f))
    }

    @Test fun clampsToInsetsAndCapsTheNumberOfTasks() {
        val start = requireNotNull(SidebarWindowLayout.place(true, 0f, 20, 75, 1600, 3f))
        val end = requireNotNull(SidebarWindowLayout.place(false, 2100f, 20, 75, 1600, 3f))
        assertEquals(6, start.count)
        assertEquals(24, start.top)
        assertEquals(1576, end.top + end.height)
        assertNull(SidebarWindowLayout.place(true, Float.NaN, 2, 75, 1600, 3f))
        assertNull(SidebarWindowLayout.place(false, 0f, 0, 75, 1600, 3f))
    }

    @Test fun equalButDistinctTokensCannotConsumeThePreview() {
        data class Gesture(val number: Int)
        val slot = SidebarPreviewSlot<String>()
        val first = Gesture(1)
        val second = Gesture(1)
        slot.store(first, "first")
        assertNull(slot.take(second))
        assertEquals("first", slot.take(first))
        assertNull(slot.take(first))
        slot.store(first, "stale")
        slot.store(second, "next")
        assertNull(slot.take(first))
        assertEquals("next", slot.take(second))
        slot.store(second, "cleared")
        slot.clear()
        assertNull(slot.take(second))
    }

    @Test fun previewOnlyAuthorizesGridAndDefersTaskArtworkToThePanel() {
        val source = java.io.File("src/main/kotlin/com/coloros16/liquidglass/hook/RightBackSidebarSurface.kt").readText()
        val preflight = source.substringBefore("    fun expand(token: Any)")
        assertTrue(preflight.contains("left: Boolean): Boolean"))
        assertTrue(preflight.contains("Tasks(context).current()"))
        assertTrue(preflight.contains("pending.store(token,"))
        assertFalse(preflight.contains("loadIcon("))
        assertFalse(preflight.contains("loadLabel("))
        assertFalse(preflight.contains("Bitmap"))
        assertFalse(preflight.contains("wm.addView("))
        assertTrue(source.substringAfter("private class Panel(").contains("loadIcon("))
    }

    @Test fun releasedPanelExpandsAwayFromTheNearestScreenEdge() {
        val upper = requireNotNull(SidebarWindowLayout.expandFrom(true, 120f, 5, 20, 800, 1f))
        assertFalse(upper.reverse)
        assertEquals(120, 20 + upper.top + 36)
        val lower = requireNotNull(SidebarWindowLayout.expandFrom(false, 735f, 5, 20, 800, 1f))
        assertTrue(lower.reverse)
        assertEquals(735, 20 + lower.top + lower.height - 36)
        assertEquals(Gravity.TOP or Gravity.RIGHT, lower.gravity)
        assertTrue(lower.top >= 8 && lower.top + lower.height <= 792)
    }
}
