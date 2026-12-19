package com.coloros16.liquidglass

import android.view.Gravity
import com.coloros16.liquidglass.hook.SidebarWindowLayout
import com.coloros16.liquidglass.hook.SidebarPreviewSlot
import org.junit.Assert.*
import org.junit.Test

class RightBackSidebarSurfaceTest {
    @Test fun keepsGestureSideAndLeavesRoomForAnAppGrid() {
        val left = requireNotNull(SidebarWindowLayout.place(true, 380f, 20, 360, 800, 1f))
        val right = requireNotNull(SidebarWindowLayout.place(false, 380f, 20, 360, 800, 1f))
        assertEquals(Gravity.TOP or Gravity.LEFT, left.gravity)
        assertEquals(Gravity.TOP or Gravity.RIGHT, right.gravity)
        assertEquals(left.copy(gravity = right.gravity), right)
        assertEquals(72, left.rail)
        assertEquals(342, left.full)
        assertEquals(186, left.top)
        assertEquals(380, left.top + left.height / 2)
        assertEquals(2, left.recentSlots)
    }

    @Test fun bothEdgesFollowReleaseHeightUntilTheyReachTheSafeArea() {
        for (left in listOf(true, false)) {
            for (finger in listOf(780, 1025, 1370, 1550)) {
                val pos = requireNotNull(SidebarWindowLayout.place(left, finger.toFloat(), 144, 1080, 2100, 3f))
                assertEquals(finger, pos.top + pos.height / 2)
            }
        }
    }

    @Test fun smallLandscapeKeepsThePinAreaAndAppGridButton() {
        val result = requireNotNull(SidebarWindowLayout.place(true, 500f, 20, 480, 220, 1f))
        assertEquals(1, result.recentSlots)
        assertEquals(29, result.top)
        assertTrue(result.height - 14 - 18 - 54 - 54 >= 54)
        assertNull(SidebarWindowLayout.place(false, 500f, 20, 480, 219, 1f))
    }

    @Test fun clampsToSafeInsetsAndRejectsInvalidBounds() {
        val start = requireNotNull(SidebarWindowLayout.place(true, 0f, 75, 1080, 1600, 3f))
        val end = requireNotNull(SidebarWindowLayout.place(false, 2100f, 75, 1080, 1600, 3f))
        assertEquals(102, start.top)
        assertEquals(1648, end.top + end.height)
        assertNull(SidebarWindowLayout.place(true, Float.NaN, 75, 1080, 1600, 3f))
        assertNull(SidebarWindowLayout.place(false, 0f, 75, 0, 1600, 3f))
    }

    @Test fun releaseAndWindowUseTheSameScreenCoordinates() {
        for (top in listOf(0, 93, 144)) {
            for (left in listOf(true, false)) {
                val pos = requireNotNull(SidebarWindowLayout.place(left, 989.25f, top, 1080, 2100, 3f))
                assertEquals(989, pos.top + pos.height / 2)
            }
        }
        val panel = java.io.File("src/main/kotlin/com/coloros16/liquidglass/hook/SidebarPanel.kt").readText()
        assertTrue(panel.contains("setFitInsetsTypes(0)"))
        assertTrue(panel.contains("this.y = geometry.top"))
        assertTrue(panel.contains("content.getLocationOnScreen(origin)"))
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
        val preflight = source.substringBefore("    fun expand(token: Any,")
        assertTrue(preflight.contains("left: Boolean): Boolean"))
        assertTrue(preflight.contains("SidebarApps(context).current()"))
        assertTrue(preflight.contains("pending.store(token,"))
        assertFalse(preflight.contains("loadIcon("))
        assertFalse(preflight.contains("loadLabel("))
        assertFalse(preflight.contains("Bitmap"))
        assertFalse(preflight.contains("wm.addView("))
        assertFalse(preflight.contains("apps.all()"))
        assertFalse(preflight.contains("dialog.show()"))
        val panel = java.io.File("src/main/kotlin/com/coloros16/liquidglass/hook/SidebarPanel.kt").readText()
        assertTrue(panel.contains("apps.icon(app)"))
        assertTrue(panel.contains("apps.launch(app)"))
    }

    @Test fun thumbnailRasterRunsOnWorkerAndLabelsUseDisplayDensity() {
        val panel = java.io.File("src/main/kotlin/com/coloros16/liquidglass/hook/SidebarPanel.kt").readText()
        assertTrue(panel.contains("work({ prepareIcon(app) })"))
        val prepare = panel.substringAfter("private fun prepareIcon(").substringBefore("private val labelPaint")
        assertTrue(prepare.contains("source.draw(Canvas(bitmap))"))
        assertTrue(prepare.contains("source.bounds = bounds"))
        assertTrue(panel.contains("density = this@SidebarPanel.density"))
    }

    @Test fun animationFramesDoNotResizeSurfacesOrReconfigureBlur() {
        val panel = java.io.File("src/main/kotlin/com/coloros16/liquidglass/hook/SidebarPanel.kt").readText()
        val frame = panel.substringAfter("private fun present(").substringBefore("private fun stopMotion(")
        assertTrue(frame.contains("content.reveal(state.width)"))
        assertTrue(frame.contains("content.alpha = state.alpha"))
        assertFalse(frame.contains("window."))
        assertFalse(frame.contains("requestLayout("))
        assertFalse(frame.contains("blur("))
        assertTrue(panel.contains("plate.bounds.contains("))
        val toggle = panel.substringAfter("private fun toggleDrawer(").substringBefore("private fun bindLibraryIfIdle(")
        assertFalse(toggle.contains("apps.all()"))
        assertTrue(panel.contains("if (closed || exiting || motion != null) return"))
    }

    @Test fun blurAndTintAreConfinedToTheSmallPanel() {
        val panel = java.io.File("src/main/kotlin/com/coloros16/liquidglass/hook/SidebarPanel.kt").readText()
        assertTrue(panel.contains("window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND)"))
        assertTrue(panel.contains("window.setBackgroundBlurRadius("))
        assertFalse(panel.contains("setBlurBehindRadius("))
        assertTrue(panel.contains("window.decorView.clipToOutline = true"))
        assertTrue(panel.contains("io.shutdownNow()"))
    }
}
