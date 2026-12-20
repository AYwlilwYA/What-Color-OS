package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.LauncherFolderStyle
import com.coloros16.liquidglass.engine.LauncherFolderStyle.DragAxis
import com.coloros16.liquidglass.engine.LauncherFolderStyle.Frame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherFolderStyleTest {
    @Test fun largeClosedGridIsIndependentOfOpenPaging() {
        assertTrue(!LauncherFolderStyle.expandedGrid(1, 1))
        assertTrue(!LauncherFolderStyle.expandedGrid(2, 2))
        assertTrue(LauncherFolderStyle.expandedGrid(4, 5))
        assertEquals(9, LauncherFolderStyle.PER_PAGE)
        val layout = LauncherFolderStyle.preview(4, 5, 960, 1200, 115f, 24f, 51.7f, 160f)!!
        assertEquals(960f, (layout.icon + layout.gapX * 2) * 4 + layout.padX * 2, 0.01f)
        assertEquals(1140f, (layout.icon + layout.gapY * 2) * 5 + layout.padY * 2, 0.01f)
        assertTrue(layout.icon <= 160f)
    }

    @Test fun longThinGridsStayInsideEachCell() {
        for (columns in 1..8) for (rows in 1..10) {
            val width = 232 * columns
            val height = 248 * rows
            val layout = LauncherFolderStyle.preview(columns, rows, width, height, 340f, -20f, -40f, 170f)
            if (columns <= 2 && rows <= 2) {
                assertEquals(null, layout)
                continue
            }
            requireNotNull(layout)
            assertTrue(layout.gapX > 0 && layout.gapY > 0)
            assertTrue(layout.icon > 0 && layout.icon <= 170f)
            assertTrue((layout.icon + 2 * layout.gapX) * columns + 2 * layout.padX <= width + 0.01f)
            assertTrue((layout.icon + 2 * layout.gapY) * rows + 2 * layout.padY <= height + 0.01f)
        }
        assertEquals(null, LauncherFolderStyle.preview(4, 5, 0, 1000, 100f, 1f, 2f, 130f))
        assertEquals(null, LauncherFolderStyle.preview(4, 5, 950, 1000, 100f, 1f, 2f, Float.NaN))
    }

    @Test fun dragBothAxesIndependentlyOnFiveColumnDesktop() {
        val x = DragAxis.start(5, 0, 2, 360, 200)!!
        val y = DragAxis.start(7, 1, 1, 180, 220)!!
        assertEquals(4 to 3, x.target(760) to y.target(620))
        assertEquals(5 to 3, x.target(960) to y.target(620))
        assertEquals(1 to 6, x.target(150) to y.target(1600))
        assertEquals(5 to 1, x.target(1300) to y.target(80))
    }

    @Test fun reanchorAfterSpringAndShrinkToOneCell() {
        val x = DragAxis.start(6, 1, 4, 780, 200)!!
        assertEquals(4, x.target(760))
        assertEquals(5, x.target(1500))
        assertEquals(3, x.target(590))
        assertEquals(1, x.target(0))
    }

    @Test fun smallCorrectionsNearBoundaryDoNotReverseSpring() {
        val x = DragAxis.start(5, 0, 2, 360, 200)!!
        assertEquals(3, x.target(490))
        assertEquals(3, x.target(459))
        assertEquals(3, x.target(461))
        assertEquals(2, x.target(430))
    }

    @Test fun acceptedSpringDoesNotJumpBackOnFirstMove() {
        val x = DragAxis.start(4, 0, 1, 170, 252)!!
        assertEquals(2, x.target(265, 2))
        assertEquals(2, x.target(306, 2))
        assertEquals(3, x.target(590, 2))
        val y = DragAxis.start(6, 2, 2, 455, 282)!!
        assertEquals(1, y.target(310, 1))
        assertEquals(1, y.target(290, 1))
        assertEquals(2, y.target(455, 1))
    }

    @Test fun diagonalNativeStepStaysUntilFingerCatchesUpOrReverses() {
        val y = DragAxis.start(6, 2, 1, 170, 282)!!
        for (delta in listOf(72, 84, 94, 108, 126, 152)) {
            assertEquals(2, y.target(170 + delta, 2))
        }
        assertEquals(1, y.target(205, 2))
        val reversed = DragAxis.start(6, 2, 1, 170, 282)!!
        assertEquals(2, reversed.target(242, 2))
        assertEquals(1, reversed.target(195, 2))
    }

    @Test fun noPresetCapOnWideScreens() {
        val x = DragAxis.start(12, 0, 1, 90, 110)!!
        for (width in 1..12) assertEquals(width, x.target(90 + (width - 1) * 110))
    }

    @Test fun rejectInvalidLayoutWhileRebinding() {
        assertEquals(null, DragAxis.start(0, 0, 1, 220, 230))
        assertEquals(null, DragAxis.start(5, -1, 1, 220, 230))
        assertEquals(null, DragAxis.start(5, 4, 2, 220, 230))
        assertEquals(null, DragAxis.start(5, 0, 1, 0, 230))
        assertEquals(null, DragAxis.start(5, 0, 1, 220, 0))
    }

    @Test fun openingAndReversingPreserveTheCurrentFrame() {
        val start = Frame(32f, 55f, 160f, 183f, 15f)
        val end = Frame(10f, 20f, 660f, 750f, 30f)
        val middle = LauncherFolderStyle.frame(start, end, 0.4f)
        assertTrue(middle.left < start.left && middle.bottom > start.bottom && middle.bottom < end.bottom)
        assertEquals(middle, LauncherFolderStyle.frame(middle, start, 0f))
        assertEquals(start, LauncherFolderStyle.frame(middle, start, 1f))
        assertEquals(end, LauncherFolderStyle.frame(start, end, 1f))
        assertEquals(9, LauncherFolderStyle.PER_PAGE)
    }
}
