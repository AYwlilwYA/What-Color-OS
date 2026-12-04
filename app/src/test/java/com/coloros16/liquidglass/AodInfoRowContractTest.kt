package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 息屏附加信息行接口契约：painter 收外部文案与图标，默认行为不变。
 *
 * 电量/通知图标的数据源在两侧各自进程，painter 只负责排版；
 * 编辑画布原有的 NONE/LUNAR/WEATHER 语义保持不变。
 */
class AodInfoRowContractTest {

    private fun src(relative: String): String =
        File("src/main/kotlin/com/coloros16/liquidglass/$relative").readText()

    private fun body(text: String, fn: String): String {
        val start = Regex("""^\s*(override |internal |private )*fun $fn\b""", RegexOption.MULTILINE)
            .find(text)?.range?.first ?: error("取不到 $fn")
        var depth = 0
        var i = text.indexOf('{', start)
        val from = i
        while (i < text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(from, i + 1)
                }
            }
            i++
        }
        error("$fn 括号不闭合")
    }

    @Test
    fun painterAcceptsOverrideAndIconWithDefaults() {
        val p = src("ui/aod/ClockGlyphPainter.kt")
        assertTrue("外部文案默认 null 保持旧行为", p.contains("infoOverride: String? = null"))
        assertTrue("外部图标默认 null 保持旧行为", p.contains("infoIcon: Bitmap? = null"))
    }

    @Test
    fun overrideTakesPrecedenceOverBuiltinText() {
        val draw = body(src("ui/aod/ClockGlyphPainter.kt"), "draw")
        assertTrue("override 优先于内置文案", draw.contains("val infoLine = infoOverride ?: infoText(info)"))
    }

    @Test
    fun iconAndTextAreCenteredAsOneGroup() {
        val draw = body(src("ui/aod/ClockGlyphPainter.kt"), "draw")
        assertTrue("图标按日期字号缩放", draw.contains("val iconSize = if (icon != null) sub.textSize else 0f"))
        assertTrue("图标与文字留固定间距", draw.contains("INFO_ICON_GAP_RATIO"))
        assertTrue("整组按实测宽度居中", draw.contains("cx - (iconSize + gap + textW) / 2f"))
        assertTrue("图标与文字同透明度", draw.contains("Paint(sub)"))
    }

    @Test
    fun recycledIconIsSkipped() {
        val draw = body(src("ui/aod/ClockGlyphPainter.kt"), "draw")
        assertTrue("回收后的位图不许画", draw.contains("infoIcon?.takeIf { !it.isRecycled }"))
    }

    @Test
    fun previewBatteryUsesSharedFormatterAndTtl() {
        val view = src("ui/aod/AodPreviewView.kt")
        assertTrue("预览要有电量开关", view.contains("var aodInfoBattery: Boolean = true"))
        assertTrue("电量走系统容量属性", view.contains("BatteryManager.BATTERY_PROPERTY_CAPACITY"))
        assertTrue("静止预览按 TTL 惰性读", view.contains("15_000L"))
        assertTrue("附加信息只在静止息屏接", view.contains("val staticAod = effEdge == null && scene == SceneState.AOD"))
        assertTrue(view.contains("val infoEnabled = staticAod && aodInfoBattery"))
        assertTrue(view.contains("infoBatteryEnabled = infoEnabled"))
        val delegate = src("ui/aod/AodPreviewEditDelegate.kt")
        assertTrue(
            "预览与 hook 共用同一拼接函数",
            delegate.contains("AodInfoRow.text(infoBatteryPercent, ClockGlyphPainter.infoText(info))"),
        )
    }

    @Test
    fun controllerInjectsBatterySwitch() {
        assertTrue(
            src("ui/aod/AodDisplayController.kt")
                .contains("preview.aodInfoBattery = effects.aodInfoBattery"),
        )
    }

    @Test
    fun hookConsumesSameFormatter() {
        val hook = src("hook/aod/AodTransitionLayer.kt")
        assertTrue(hook.contains("AodInfoRow.text(AodBatteryState.percent, infoExtra)"))
    }

    @Test
    fun clockInfoEnumStaysEditingOnly() {
        val models = src("engine/edit/EditModels.kt")
        assertTrue(models.contains("enum class ClockInfo { NONE, LUNAR, WEATHER }"))
        assertFalse("电量/通知不进编辑枚举", models.contains("BATTERY"))
        assertFalse(models.contains("NOTIFICATION"))
    }
}
