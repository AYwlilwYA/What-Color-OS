package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.PortraitSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PortraitSourceContractTest {

    @Test
    fun lockedStateIsZoomedAndLockOnly() {
        val f = PortraitSource.frameAt(0L)
        assertEquals(PortraitSource.LOCK_SCALE, f.scale, 0f)
        assertEquals(1f, f.lockAlpha, 0f)
        assertEquals(0f, f.deskAlpha, 0f)
        assertFalse(f.settled)
    }

    @Test
    fun unlockedStateIsRestAndDeskOnly() {
        val f = PortraitSource.frameAt(PortraitSource.TRANSITION_MS)
        assertEquals(PortraitSource.REST_SCALE, f.scale, 0f)
        assertEquals(0f, f.lockAlpha, 0f)
        assertEquals(1f, f.deskAlpha, 0f)
        assertTrue(f.settled)
        assertTrue(PortraitSource.frameAt(PortraitSource.TRANSITION_MS * 3).settled)
    }

    @Test
    fun negativeElapsedHoldsLockedPose() {
        val f = PortraitSource.frameAt(-120L)
        assertEquals(PortraitSource.LOCK_SCALE, f.scale, 0f)
        assertEquals(1f, f.lockAlpha, 0f)
        assertEquals(0f, f.deskAlpha, 0f)
    }

    @Test
    fun alphasAlwaysComplement() {
        var t = 0L
        while (t <= PortraitSource.TRANSITION_MS) {
            val f = PortraitSource.frameAt(t)
            assertEquals("t=$t", 1f, f.lockAlpha + f.deskAlpha, 1e-4f)
            t += 5L
        }
    }

    @Test
    fun scaleShrinksMonotonicallyWithinBounds() {
        var last = PortraitSource.frameAt(0L).scale
        var t = 0L
        while (t <= PortraitSource.TRANSITION_MS) {
            val cur = PortraitSource.frameAt(t).scale
            assertTrue("t=$t cur=$cur last=$last", cur <= last + 1e-5f)
            assertTrue("t=$t cur=$cur", cur in PortraitSource.REST_SCALE..PortraitSource.LOCK_SCALE)
            last = cur
            t += 5L
        }
    }

    @Test
    fun lockAlphaFadesOutMonotonically() {
        var last = PortraitSource.frameAt(0L).lockAlpha
        var t = 0L
        while (t <= PortraitSource.TRANSITION_MS) {
            val cur = PortraitSource.frameAt(t).lockAlpha
            assertTrue("t=$t cur=$cur last=$last", cur <= last + 1e-5f)
            last = cur
            t += 5L
        }
        assertEquals(0f, last, 0f)
    }

    @Test
    fun easingDoesNotOvershoot() {
        var t = 0f
        while (t <= 1f) {
            val e = PortraitSource.TRANSITION_EASING.map(t)
            assertTrue("t=$t e=$e", e in 0f..1f)
            t += 0.01f
        }
        assertEquals(0f, PortraitSource.TRANSITION_EASING.map(0f), 0f)
        assertEquals(1f, PortraitSource.TRANSITION_EASING.map(1f), 0f)
    }

    @Test
    fun easingIsDecelerating() {
        val mid = PortraitSource.TRANSITION_EASING.map(0.5f)
        assertTrue("mid=$mid", mid > 0.5f)
        assertEquals(1f, PortraitSource.TRANSITION_EASING.map(1f), 0f)
    }

    @Test
    fun transitionDurationMatchesVendorValue() {
        assertEquals(425L, PortraitSource.TRANSITION_MS)
    }

    @Test
    fun landscapeWindowIsMiddleThirdCentered() {
        assertEquals(1f / 3f, PortraitSource.LANDSCAPE_VISIBLE_FROM, 1e-6f)
        assertEquals(2f / 3f, PortraitSource.LANDSCAPE_VISIBLE_TO, 1e-6f)
        val center = (PortraitSource.LANDSCAPE_VISIBLE_FROM + PortraitSource.LANDSCAPE_VISIBLE_TO) / 2f
        assertEquals(0.5f, center, 1e-6f)
        val height = PortraitSource.LANDSCAPE_VISIBLE_TO - PortraitSource.LANDSCAPE_VISIBLE_FROM
        assertEquals("横屏只露中间三分之一", 1f / 3f, height, 1e-6f)
    }

    @Test
    fun clockCenterAddsHalfMeasuredSize() {
        val center = PortraitSource.clockCenterPx(3f, 120f, 40f)
        assertEquals(60f + 60f, center[0], 1e-3f)
        assertEquals(279f + 20f, center[1], 1e-3f)
    }

    @Test
    fun clockIsLeftTopAlignedNotCentered() {
        assertEquals(20f, PortraitSource.CLOCK_PADDING_LEFT_DP, 0f)
        assertEquals(93f, PortraitSource.CLOCK_MARGIN_TOP_DP, 0f)
        val left = PortraitSource.clockLeftPx(3f)
        val top = PortraitSource.clockTopPx(3f)
        assertEquals(60f, left, 1e-3f)
        assertEquals(279f, top, 1e-3f)
        assertTrue("左边距应远小于屏宽", left < PortraitSource.CANVAS_WIDTH * 0.1f)
        assertTrue("上边距应在屏高上四分之一内", top < PortraitSource.CANVAS_HEIGHT * 0.25f)
    }

    @Test
    fun bakeOffsetIsDistinctFromLiveLayoutMargin() {
        assertNotEquals(
            "烘焙用 100dp、实时布局用 93dp，混用会让预览图与真机错位",
            PortraitSource.BAKE_CLOCK_TOP_DP,
            PortraitSource.CLOCK_MARGIN_TOP_DP,
        )
        assertEquals(100f, PortraitSource.bakeTopPx(1f), 1e-3f)
        assertEquals(20f, PortraitSource.bakeLeftPx(1f), 1e-3f)
    }

    @Test
    fun canvasFallbackIsFullScreenPortrait() {
        assertEquals(1080, PortraitSource.CANVAS_WIDTH)
        assertEquals(2376, PortraitSource.CANVAS_HEIGHT)
        assertTrue(PortraitSource.CANVAS_HEIGHT > PortraitSource.CANVAS_WIDTH)
    }

    @Test
    fun timeTextIsHeavierThanUnderText() {
        assertTrue(PortraitSource.TIME_TEXT_WEIGHT > PortraitSource.TIME_UNDER_TEXT_WEIGHT)
        assertEquals(600, PortraitSource.TIME_TEXT_WEIGHT)
        assertEquals(330, PortraitSource.TIME_UNDER_TEXT_WEIGHT)
    }

    @Test
    fun secondGroupAndRowsKeepVendorSpacing() {
        assertEquals(4f, PortraitSource.SECOND_GROUP_MARGIN_TOP_DP, 0f)
        assertEquals(40f, PortraitSource.BATTERY_MARGIN_TOP_DP, 0f)
        assertEquals(10f, PortraitSource.NOTIFICATION_MARGIN_TOP_DP, 0f)
        assertTrue(PortraitSource.BATTERY_MARGIN_TOP_DP > PortraitSource.NOTIFICATION_MARGIN_TOP_DP)
    }

    @Test
    fun weekIsLargerThanTimeInLayout() {
        assertEquals(48f, PortraitSource.WEEK_TEXT_SIZE_DP, 0f)
        assertEquals(54f, PortraitSource.TIME_TEXT_SIZE_DP, 0f)
        assertTrue(PortraitSource.TIME_TEXT_SIZE_DP > PortraitSource.MONTH_DAY_TEXT_SIZE_DP)
        assertEquals(PortraitSource.MONTH_DAY_TEXT_SIZE_DP, PortraitSource.LUNAR_TEXT_SIZE_DP, 0f)
    }
}
