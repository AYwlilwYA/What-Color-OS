package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.BrightnessGrid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** 亮度网格取格：快照是降采样的，屏幕坐标必须折算到位图坐标才能落对格。 */
class BrightnessGridCoordsTest {

    private val screenW = 1080f
    private val screenH = 2376f
    private val bmpW = 270
    private val bmpH = 594

    private fun cell(x: Int, y: Int): IntArray =
        BrightnessGrid.toGridCoords(x, y, 0f, 0f, screenW, screenH, bmpW, bmpH)

    @Test
    fun topLeftMapsToFirstCell() {
        assertEquals(0, cell(0, 0)[0])
        assertEquals(0, cell(0, 0)[1])
    }

    @Test
    fun bottomRightMapsToLastCell() {
        val c = cell(1079, 2375)
        assertEquals(BrightnessGrid.GRID - 1, BrightnessGrid.cellIndex(c[0], c[1], bmpW, bmpH) % BrightnessGrid.GRID)
        assertEquals(BrightnessGrid.GRID - 1, BrightnessGrid.cellIndex(c[0], c[1], bmpW, bmpH) / BrightnessGrid.GRID)
    }

    @Test
    fun statusBarRowStaysInTopCells() {
        // 状态栏 y≈120 在 2376 高的屏上属于最上一两格，折算后不能跑到屏幕中部
        val c = cell(1000, 120)
        assertEquals(0, BrightnessGrid.cellIndex(c[0], c[1], bmpW, bmpH) / BrightnessGrid.GRID)
    }

    @Test
    fun withoutConversionMiddleOfScreenCollapsesToEdgeCell() {
        // 反证：不折算时屏幕坐标直接当位图坐标用，屏中央 (540,1200) 已越过 270x594 → 夹到最右/最下格
        val raw = BrightnessGrid.cellIndex(540, 1200, bmpW, bmpH)
        val c = cell(540, 1200)
        val mapped = BrightnessGrid.cellIndex(c[0], c[1], bmpW, bmpH)
        assertEquals(BrightnessGrid.GRID - 1, raw % BrightnessGrid.GRID)
        assertEquals(BrightnessGrid.GRID - 1, raw / BrightnessGrid.GRID)
        assertNotEquals(raw, mapped)
        // 折算后应落在屏幕中央对应的格子（第 6 格 / 第 6 行）
        assertEquals(BrightnessGrid.GRID / 2, mapped % BrightnessGrid.GRID)
        assertEquals(BrightnessGrid.GRID / 2, mapped / BrightnessGrid.GRID)
    }

    @Test
    fun invalidRegionReturnsInputUnchanged() {
        val c = BrightnessGrid.toGridCoords(500, 700, 0f, 0f, 0f, 0f, bmpW, bmpH)
        assertEquals(500, c[0])
        assertEquals(700, c[1])
    }

    @Test
    fun regionOffsetIsSubtracted() {
        // 区域快照只覆盖屏幕右半边：屏幕 x=810 应落在位图 x=135
        val c = BrightnessGrid.toGridCoords(810, 1000, 540f, 0f, 540f, 2376f, 270, 1188)
        assertEquals(135, c[0])
    }
}
