package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.LauncherFolderStyle
import com.coloros16.liquidglass.engine.LauncherFolderStyle.Cells
import com.coloros16.liquidglass.engine.LauncherFolderStyle.Frame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherFolderStyleTest {
    @Test fun desktopLargeFolderFillsRequestedSpaceOnly() {
        val big = Cells(0, 1, 2, 2)
        assertEquals(Cells(0, 1, 4, 3), LauncherFolderStyle.place(big, 5, 6, 4, 3) { _, _ -> false })
        assertEquals(Cells(0, 1, 5, 3), LauncherFolderStyle.place(big, 5, 6, 5, 3) { _, _ -> false })
        val small = Cells(1, 1, 1, 1)
        assertEquals(small, LauncherFolderStyle.place(small, 5, 6, 5, 3) { _, _ -> false })
    }

    @Test fun edgeAnchorsMoveInwardAndSmallScreensClamp() {
        val corner = Cells(2, 4, 2, 2)
        assertEquals(Cells(0, 3, 4, 3), LauncherFolderStyle.place(corner, 4, 6, 5, 3) { _, _ -> false })
        assertEquals(corner, LauncherFolderStyle.place(corner, 3, 6, 5, 3) { _, _ -> false })
    }

    @Test fun conflictsSearchNearbyThenKeepNativeArea() {
        val original = Cells(1, 1, 2, 2)
        val alternative = LauncherFolderStyle.place(original, 5, 4, 4, 3) { col, _ -> col == 4 }
        assertEquals(Cells(0, 1, 4, 3), alternative)
        assertEquals(original, LauncherFolderStyle.place(original, 5, 4, 4, 3) { col, _ -> col == 3 })
    }

    @Test fun newlyReservedCellsBlockTheNextFolder() {
        val first = Cells(0, 0, 2, 2)
        val second = Cells(4, 0, 2, 2)
        val expanded = LauncherFolderStyle.place(first, 6, 4, 4, 3, second::contains)
        assertEquals(Cells(0, 0, 4, 3), expanded)
        assertEquals(second, LauncherFolderStyle.place(second, 6, 4, 4, 3, expanded::contains))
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
