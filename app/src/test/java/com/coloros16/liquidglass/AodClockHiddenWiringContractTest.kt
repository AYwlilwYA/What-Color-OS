package com.coloros16.liquidglass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「隐藏息屏时钟」的接线契约：配置键 / hook 三条落位路径 / 预览门控 / 设置页开关必须同步。
 *
 * 只压时钟，AOD 内容与效果照常：任何一处漏接，都会出现「预览关了真机还亮」或反过来。
 */
class AodClockHiddenWiringContractTest {

    private fun read(vararg parts: String): String =
        File(listOf("src", "main", "kotlin", "com", "coloros16", "liquidglass", *parts).joinToString(File.separator))
            .readText()

    private fun res(vararg parts: String): String =
        File(listOf("src", "main", "res", *parts).joinToString(File.separator)).readText()

    @Test
    fun prefKeyAndDefault() {
        val prefs = read("config", "Prefs.kt")
        assertTrue(prefs.contains("const val KEY_AOD_CLOCK_HIDDEN = \"aod_clock_hidden\""))
        assertTrue(prefs.contains("const val DEFAULT_AOD_CLOCK_HIDDEN = false"))
    }

    /** hook 三条时钟落位路径（静止 / 转场 / 补尾）都要乘可见度系数。 */
    @Test
    fun hookAppliesVisibilityOnAllThreeClockPaths() {
        val hook = read("hook", "aod", "AodStageHook.kt")
        assertEquals(
            "三处落位 + 一次定义 = clockVisibility 至少 3 处调用",
            3,
            Regex("clockVisibility\\(surface, ").findAll(hook).count(),
        )
        val staticPath = hook.substringAfter("private fun applyStaticClock(").substringBefore("private val driftRuns")
        assertTrue("静止落位要乘可见度", staticPath.contains("clockVisibility(surface"))
        val stagePath = hook.substringAfter("private fun evaluateClockAnchor(")
            .substringBefore("private fun clockCurveName(")
        assertTrue(
            "双面钟取端值，单钟幕布按息屏权重",
            stagePath.contains("val aodWeight = if (driveSystemClock) 1f else driftWeight") &&
                stagePath.contains("clockVisibility(surface, aodWeight)"),
        )
        assertFalse(
            "双面钟不得无条件按权重淡出",
            stagePath.contains("clockVisibility(surface, AodClockEntry.weightOf"),
        )
        val tailPath = hook.substringAfter("private fun applyClockTailScale(")
            .substringBefore("private fun withHandPaintFade(")
        assertTrue("补尾只改缩放，也要带上可见度", tailPath.contains("clockVisibility(surface"))

        assertTrue("开关必须走 TTL 惰性读，不许每帧读配置", hook.contains("private fun aodClockHidden()"))
        assertTrue(hook.contains("Prefs.KEY_AOD_CLOCK_HIDDEN, Prefs.DEFAULT_AOD_CLOCK_HIDDEN"))
        assertTrue("换样式/复位时要清缓存", hook.contains("clockHiddenCache = null"))
        assertTrue("开关变化要留一条诊断", hook.contains("stage-clock-hidden"))
    }

    /** 预览只画一颗钟：隐藏时按息屏权重压 alpha，编辑态放行以便拖柄。 */
    @Test
    fun previewGatesBothClockPaths() {
        val src = read("ui", "aod", "AodPreviewView.kt")
        assertTrue(src.contains("var aodClockHidden: Boolean = false"))
        val factor = src.substringAfter("private fun aodClockFactor(").substringBefore("private var clockFadeLogKey")
        assertTrue("编辑态（旧内联/元素布局）必须放行", factor.contains("if (driftFrozen()) 1f"))
        assertTrue("非编辑态走引擎判定", factor.contains("AodClockVisibility.factor(aodClockHidden, aodWeight)"))

        val aod = src.substringAfter("private fun drawAod(").substringBefore("private fun drawAodFrame(")
        assertTrue("非场景样式的息屏时钟要门控", aod.contains("aodClockFactor(1f)"))

        val scene = src.substringAfter("private fun drawSceneClock(").substringBefore("private fun logClockScale(")
        assertTrue("场景样式单钟要按息屏权重淡出", scene.contains("AodClockEntry.weightOf(effEdge, effT, scene)"))
        assertTrue("门控值必须乘进 alpha", Regex("pose\\.alpha \\* lensClockFade\\(\\) \\* visible").containsMatchIn(scene))
        assertFalse("隐藏判定不许绕开引擎件另算一套",
            scene.contains("if (aodClockHidden) return"))
    }

    @Test
    fun controllerInjectsPrefIntoPreview() {
        val ctl = read("ui", "aod", "AodDisplayController.kt")
        assertTrue(
            "控制器必须把配置注入预览",
            Regex("preview\\.aodClockHidden = readBoolean\\(\\s*Prefs\\.KEY_AOD_CLOCK_HIDDEN,\\s*Prefs\\.DEFAULT_AOD_CLOCK_HIDDEN")
                .containsMatchIn(ctl),
        )
    }

    @Test
    fun settingsRowWritesAndRefreshes() {
        val ui = read("ui", "aod", "AodSettingsUi.kt")
        assertTrue("显示组要有开关项", ui.contains("Prefs.KEY_AOD_CLOCK_HIDDEN"))
        assertTrue("改动后必须通知刷新预览", ui.contains("if (item.notify) onChanged?.invoke()"))
        val row = ui.substringAfter("R.string.settings_aod_hide_clock,").substringBefore("AodItem.Choice(")
        assertTrue("开关要标 notify", row.contains("notify = true"))
    }

    @Test
    fun stringsPresent() {
        val s = res("values", "strings.xml")
        val title = Regex("<string name=\"settings_aod_hide_clock\">([^<]*)</string>").find(s)?.groupValues?.get(1)
        val desc = Regex("<string name=\"settings_aod_hide_clock_desc\">([^<]*)</string>").find(s)?.groupValues?.get(1)
        assertTrue("标题文案不能为空", !title.isNullOrBlank())
        assertTrue("说明文案不能为空", !desc.isNullOrBlank())
        assertTrue("说明要讲清只隐藏时钟", desc!!.contains("时钟"))
    }
}
