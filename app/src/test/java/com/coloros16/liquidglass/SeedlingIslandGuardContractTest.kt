package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 接管岛 Phase 1 守卫契约：空活动不画占位英文；面板展开时抑制自动展开大卡。 */
class SeedlingIslandGuardContractTest {

    private fun window(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/SeedlingIslandWindow.kt",
    ).readText()

    @Test
    fun noPlaceholderEnglishLabelWhenEmpty() {
        val src = window()
        assertFalse("空活动不许画 Island Card 占位", src.contains("\"Island Card\""))
        assertFalse("空活动不许画 Island 占位", src.contains("else \"Island\""))
    }

    @Test
    fun autoExpandGuardedByPanelState() {
        val src = window()
        val expandAt = src.indexOf("SeedlingAlertPolicy.shouldAutoExpand(a, a.id != prevId, prevId)")
        assertTrue("自动展开调用须存在", expandAt >= 0)
        val head = src.substring(0, expandAt)
        val guardAt = head.lastIndexOf("!BlurDrawHook.isPanelExpanded()")
        assertTrue("自动展开前须判面板展开", guardAt >= 0)
        assertTrue("面板守卫须紧邻自动展开分支", expandAt - guardAt < 400)
    }
}
