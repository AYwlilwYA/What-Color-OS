package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 触摸热区刷新契约：几何动画结束必须触发一次窗口 relayout，
 * 否则 WMS 仍按胶囊尺寸派发触摸，展开态点副卡会穿透到桌面。
 */
class SeedlingTouchRegionRefreshContractTest {

    private val src: String by lazy {
        File("src/main/kotlin/com/coloros16/liquidglass/hook/SeedlingIslandWindow.kt")
            .readText()
            .replace("\r\n", "\n")
    }

    @Test
    fun hasRefreshHelperUsingUpdateViewLayout() {
        assertTrue(src.contains("private fun forceTouchRegionRefresh(v: View)"))
        assertTrue("必须走 updateViewLayout 才会 relayout 窗口", src.contains("wm.updateViewLayout(v, lp)"))
        assertTrue("无窗口时退化为 requestLayout", src.contains("v.requestLayout()"))
    }

    @Test
    fun refreshOnMorphSettled() {
        val settled = src.indexOf("seedling-spring: morph settled")
        val nextSection = src.indexOf("val dragActiveX = dragSpringX.advance", settled)
        val refresh = src.indexOf("forceTouchRegionRefresh(v)", settled)
        assertTrue("形变落位后必须刷新热区", settled > 0 && refresh > settled && refresh < nextSection)
    }

    @Test
    fun refreshOnRectSettled() {
        val rectEnd = src.indexOf("rectWasActive = false")
        val nextSection = src.indexOf("val morphActive = morphSpring.advance", rectEnd)
        val refresh = src.indexOf("forceTouchRegionRefresh(v)", rectEnd)
        assertTrue("尺寸落位后必须刷新热区", rectEnd > 0 && refresh > rectEnd && refresh < nextSection)
    }

    @Test
    fun refreshAfterEqualSizeSwitchAndExit() {
        val switching = src.substringAfter("if (nowMs - v.cardSwitchStartMs >= CARD_SWITCH_MS)").substringBefore("} else {")
        assertTrue(switching.contains("if (!rectActive && !morphActive) forceTouchRegionRefresh(v)"))
        val exit = src.substringAfter("private fun handleEmptyLayout(").substringBefore("private fun enterRecallOnlyStandby(")
        assertTrue(exit.contains("if (activity != null) return"))
        assertTrue(exit.contains("v.cancelInteraction()"))
        assertTrue(exit.contains("forceTouchRegionRefresh(v)"))
        val standby = src.substringAfter("private fun enterRecallOnlyStandby(").substringBefore("private fun removeInternal()")
        assertTrue(standby.contains("if (recallOnlyMode) return"))
        assertTrue(standby.contains("forceTouchRegionRefresh(v)"))
    }

    @Test
    fun animFramesOnlyRequestLayout() {
        assertTrue("动画帧只请求布局，不反复 relayout 窗口", src.contains("if (rectActive || morphActive) v.requestLayout()"))
    }
}
