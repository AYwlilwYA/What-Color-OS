package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.edit.ClockLayout
import com.coloros16.liquidglass.engine.edit.EditLayoutSolver
import com.coloros16.liquidglass.engine.edit.EditSurface
import com.coloros16.liquidglass.engine.edit.LockLayoutSettings
import com.coloros16.liquidglass.engine.edit.WidgetCatalog
import com.coloros16.liquidglass.ui.aod.ClockGlyphPainter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 息屏小组件默认落点必须避开息屏大钟。
 *
 * 治过的问题：息屏默认位沿用锁屏那套（0.28 / 0.40），落进时钟网格第 1~2 行，
 * 卡片直接压住大钟与日期/信息行。息屏面时钟居中且字号更大，默认位要下到底排。
 */
class AodWidgetDefaultLayoutContractTest {

    private val screenW = 1080f
    private val screenH = 2376f

    private val grid = EditLayoutSolver.Grid()
    private val rect = EditLayoutSolver.Rect()

    /** 息屏时钟块（时间 + 日期 + 信息行）的纵向范围，按时钟绘制口径算。 */
    private fun clockBlock(): Pair<Float, Float> {
        val fontPx = ClockLayout.fontPx(screenW, screenH, 1f)
        val centerY = LockLayoutSettings.AOD_DEFAULT_CLOCK_Y * screenH
        val dateSize = fontPx * ClockGlyphPainter.DATE_SIZE_RATIO
        val infoBaseline = centerY +
            fontPx * ClockGlyphPainter.DATE_BASELINE_RATIO +
            dateSize * ClockGlyphPainter.INFO_LINE_RATIO
        val top = centerY - fontPx * ClockGlyphPainter.BOUNDS_HALF_HEIGHT_RATIO
        val bottom = infoBaseline + dateSize * 0.3f
        return top to bottom
    }

    private fun aodRect(typeId: String): EditLayoutSolver.Rect {
        val widget = WidgetCatalog.create(typeId, surface = EditSurface.AOD)!!
        val out = EditLayoutSolver.Rect()
        assertTrue(EditLayoutSolver.widgetRect(widget, screenW, screenH, EditLayoutSolver.WIDGET_GRID_TOP, grid, out))
        return out
    }

    @Test
    fun aodDefaultsSitBelowClockBlock() {
        val (_, clockBottom) = clockBlock()
        for (def in WidgetCatalog.all) {
            val widget = WidgetCatalog.create(def.id, surface = EditSurface.AOD)!!
            EditLayoutSolver.widgetRect(widget, screenW, screenH, EditLayoutSolver.WIDGET_GRID_TOP, grid, rect)
            assertTrue(
                "${def.id} 息屏默认位压到时钟块（top=${rect.top} clockBottom=$clockBottom）",
                rect.top >= clockBottom,
            )
        }
    }

    @Test
    fun aodDefaultsUseBottomGridRow() {
        val widget = WidgetCatalog.create(WidgetCatalog.WEATHER, surface = EditSurface.AOD)!!
        val cell = EditLayoutSolver.cellOf(widget.x, widget.y, EditLayoutSolver.WIDGET_GRID_TOP, widget.size)
        assertEquals("息屏默认落在网格最后一行", EditLayoutSolver.GRID_ROWS - widget.size.rows, cell[1])
    }

    @Test
    fun aodCommonPairDoesNotStack() {
        val weather = aodRect(WidgetCatalog.WEATHER)
        val battery = aodRect(WidgetCatalog.BATTERY)
        assertFalse("天气与电量同时加时不能叠在同一格", EditLayoutSolver.overlaps(weather, battery))
    }

    @Test
    fun lockDefaultsStayUnchanged() {
        for (def in WidgetCatalog.all) {
            val widget = WidgetCatalog.create(def.id)!!
            assertEquals(def.defaultX, widget.x, 0.0001f)
            assertEquals(def.defaultY, widget.y, 0.0001f)
        }
    }
}
