package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ListFoldMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ListFoldMotionTest {
    @Test
    fun idleRowsStayFullAndSlowScrollOpensNewRowsOnly() {
        val m = ListFoldMotion()
        m.scroll(100, 3, 100, 16)
        assertFalse(m.folding(100))
        assertEquals(1f, m.scaleX(100, -1, 1, 9), 0f)
        assertEquals(ListFoldMotion.MIN_SCALE, m.scaleX(100, 100, 8, 9), 0f)
        assertEquals(0.506f, m.scaleX(245, 100, 8, 9), 0.001f)
        assertEquals(1f, m.scaleX(390, 100, 8, 9), 0f)
    }

    @Test
    fun fastScrollContractsInPlaceThenUnfoldsInOrder() {
        val m = ListFoldMotion()
        m.scroll(100, 45, 100, 16)
        assertTrue(m.folding(100))
        assertEquals(1f, m.scaleX(100, -1, 0, 12), 0.001f)
        assertEquals(ListFoldMotion.MIN_SCALE, m.scaleX(196, -1, 5, 12), 0.001f)
        val first = m.scaleX(320, -1, 0, 12)
        val last = m.scaleX(320, -1, 11, 12)
        assertTrue(first > last)
        assertEquals(1f, m.scaleX(630, -1, 11, 12), 0f)
        assertFalse(m.folding(630))
    }

    @Test
    fun longFlingDoesNotKeepVisibleRowsCollapsed() {
        val m = ListFoldMotion()
        for (ms in 0L..1600L step 16L) m.scroll(ms, 65, 100, 16)
        assertFalse(m.folding(1600L))
        assertEquals(1f, m.scaleX(1600L, -1L, 12, 13), 0f)
        m.scroll(2200L, 50, 100, 16)
        assertTrue(m.folding(2200L))
    }

    @Test
    fun reverseScrollInvertsStaggerAndDiscardsPriorEntry() {
        val m = ListFoldMotion()
        m.scroll(100, 80, 100, 16)
        m.scroll(170, -2, 100, 16)
        assertEquals(1f, m.scaleX(170, 100, 0, 9), 0f)
        m.scroll(200, -80, 100, 16)
        assertTrue(m.scaleX(395, -1, 0, 9) < m.scaleX(395, -1, 8, 9))
    }

    @Test
    fun speedIsFrameRateIndependentAndStopsAtFullWidth() {
        for (frame in listOf(8L, 16L, 32L)) {
            val m = ListFoldMotion()
            m.scroll(0, (frame * 3).toInt(), 100, frame)
            assertTrue(m.folding(0))
            for (now in 0L..650L) assertTrue(m.scaleX(now, -1, 2, 3) in 0.0119f..1f)
            assertFalse(m.folding(650))
            assertEquals(1f, m.scaleX(650, -1, 2, 3), 0f)
        }
    }

    @Test
    fun ignoresOversizePagesAndNarrowGridCells() {
        assertFalse(ListFoldMotion.rowEligible(0, 0, 0, 0))
        assertFalse(ListFoldMotion.rowEligible(500, 120, 1080, 2100))
        assertFalse(ListFoldMotion.rowEligible(1080, 1900, 1080, 2100))
        assertTrue(ListFoldMotion.rowEligible(960, 140, 1080, 2100))
    }

    @Test
    fun canvasIsRestoredWithoutChangingRecycledViews() {
        val code = File("src/main/kotlin/com/coloros16/liquidglass/hook/ListFoldHook.kt").readText()
        assertTrue(code.contains("canvas.scale(scale, 1f, child.left + child.width * 0.5f"))
        assertTrue(code.contains("finally {") && code.contains("canvas.restoreToCount(save)"))
        assertFalse(code.contains("RenderNode"))
        assertFalse(code.contains("child.scaleX ="))
        assertTrue(code.contains("handle.unhook()"))
        assertTrue(code.contains("removeOnScrollChangedListener(this)"))
        assertTrue(code.contains("if (animate) parent.postInvalidateOnAnimation()"))
    }
}
