package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 预览与独立编辑页的时钟文案/默认色/日期色必须引用共享件，不许各留一份口径。 */
class PreviewClockSharedSourceContractTest {

    private fun src(path: String): String = File("src/main/kotlin/com/coloros16/liquidglass/$path").readText()

    @Test
    fun previewReusesSharedClockTextAndColors() {
        val preview = src("ui/aod/AodPreviewView.kt")
        assertTrue("时间文案走唯一格式化件", preview.contains("ClockText.time("))
        assertTrue("日期文案走唯一格式化件", preview.contains("ClockText.date("))
        assertTrue("息屏默认色引用布局件", preview.contains("ClockLayout.AOD_CLOCK_COLOR"))
        assertTrue("日期色引用绘制件", preview.contains("EditChromePainter.DATE_COLOR"))
        assertFalse("预览不得另存息屏默认色", preview.contains("0xFFC9D4E2"))
        assertFalse("预览不得另存日期色", preview.contains("0xFFE7EDF4"))
        assertFalse("预览不得再定义同名常量", preview.contains("val AOD_CLOCK_COLOR"))
    }

    @Test
    fun previewSceneClockUsesSharedFontBasis() {
        val preview = src("ui/aod/AodPreviewView.kt")
        assertTrue("场景时钟字号走共享排版件", preview.contains("ClockLayout.fontPx(w, h, clockScale)"))
        assertFalse("场景时钟不得再按画布高度自算字号", preview.contains("h * 0.145f * clockScale"))
    }

    @Test
    fun editPageReusesSharedClockText() {
        val edit = src("ui/aod/AodEditView.kt")
        assertTrue("编辑页时间走唯一格式化件", edit.contains("ClockText.time("))
        assertTrue("编辑页日期走唯一格式化件", edit.contains("ClockText.date("))
        assertFalse("编辑页不得再写周几表", edit.contains("\"周一\""))
    }
}
