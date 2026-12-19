package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.IosShadeGesture
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IosShadeGestureTest {
    @Test fun areaUsesTranslatedRowsAndTheirInternalGaps() {
        val area = IosShadeGesture.Area()
        area.add(24f, 900f, 1040f, 1070f, 1080, 1750)
        area.add(24f, 1090f, 1040f, 1210f, 1080, 1750)
        assertTrue(area.hit(400f, 900f))
        assertTrue(area.hit(400f, 1080f))
        assertFalse(area.hit(400f, 899f))
        assertFalse(area.hit(400f, 1210f))
        assertFalse(area.hit(12f, 1000f))
    }

    @Test fun longListCannotCoverMediaOrBottomControls() {
        val area = IosShadeGesture.Area()
        area.add(-25f, -60f, 1150f, 1950f, 1080, 1380)
        assertTrue(area.hit(20f, 1379f))
        assertFalse(area.hit(20f, 1380f))
        assertFalse(area.hit(20f, 1870f))
        assertFalse(area.hit(-1f, 70f))
        assertFalse(area.hit(1080f, 70f))
    }

    @Test fun emptyHiddenOrInvalidRowsLeavePanelInteractive() {
        val area = IosShadeGesture.Area()
        area.add(10f, Float.NaN, 400f, 700f, 450, 1000)
        area.add(10f, 450f, 400f, 450f, 450, 1000)
        area.add(0f, 1100f, 450f, 1400f, 450, 1000)
        assertFalse(area.hit(100f, 500f))
    }

    @Test fun shortListAndLastRowKeepGestureToTerminalEvent() {
        val owner = IosShadeGesture()
        assertTrue(owner.begin(103L, interactive = true, hit = true))
        assertTrue(owner.owns(103L))
        assertFalse(owner.owns(104L))
        owner.reset()
        assertFalse(owner.owns(103L))
    }

    @Test fun outsideDownAndOpeningDragNeverMoveIntoListOwnership() {
        val owner = IosShadeGesture()
        assertTrue(owner.begin(1L, true, true))
        assertFalse(owner.begin(2L, true, false))
        assertFalse(owner.owns(1L))
        assertFalse(owner.owns(2L))
        assertFalse(owner.begin(3L, false, true))
        assertFalse(owner.owns(3L))
        assertTrue(owner.begin(4L, true, true))
        owner.reset()
        assertFalse(owner.owns(4L))
    }

    @Test fun nativeStackStillReceivesItsOriginalEvents() {
        val source = File("src/main/kotlin/com/coloros16/liquidglass/hook/IosShadeScroll.kt").readText()
        assertTrue(source.contains("stack.transformMatrixToGlobal"))
        assertTrue(source.contains("host.transformMatrixToLocal"))
        assertTrue(source.contains("row.getDrawingRect"))
        assertTrue(source.contains("action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL"))
        assertTrue(source.contains("host.parent?.requestDisallowInterceptTouchEvent(false)"))
        assertFalse(source.contains("stack.requestDisallowInterceptTouchEvent"))
        assertFalse(source.contains("stack.dispatchTouchEvent"))
        assertFalse(source.contains("MotionEvent.obtain"))
    }
}
