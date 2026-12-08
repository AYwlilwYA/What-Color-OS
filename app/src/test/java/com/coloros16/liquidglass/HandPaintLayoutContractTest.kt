package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.HandPaintLayout
import com.coloros16.liquidglass.engine.HandPaintSource
import com.coloros16.liquidglass.engine.edit.ClockLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 手绘款官方版式：画布与时钟的排布取自设备当前款布局与真机终帧量取。
 *
 * 厂商布局是「180dp 画布 + 紧贴其下的时钟组」竖排，时钟 54dp、常规字型；
 * 旧实现把画布放 0.38h、时钟放 0.72h，与厂商差 0.09h / 0.25h。
 */
class HandPaintLayoutContractTest {

    private fun hook(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()

    private fun catalog(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodSceneCatalog.kt").readText()

    private fun preview(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt").readText()

    @Test
    fun canvasSitsAtVendorMeasuredCenter() {
        assertEquals(0.2955f, HandPaintLayout.CANVAS_CENTER_Y, 1e-4f)
        assertEquals(
            "画布中心必须取版式常量，预览与 hook 同值",
            HandPaintLayout.CANVAS_CENTER_Y,
            HandPaintSource.CENTER_Y,
            1e-6f,
        )
    }

    @Test
    fun clockSitsRightBelowCanvas() {
        assertEquals(0.4655f, HandPaintLayout.CLOCK_CENTER_Y, 1e-4f)
        assertTrue(
            "时钟必须在画布下方且不重叠",
            HandPaintLayout.CLOCK_CENTER_Y > HandPaintLayout.CANVAS_CENTER_Y,
        )
        assertTrue("时钟锚必须取版式常量", catalog().contains("centerY = HandPaintLayout.CLOCK_CENTER_Y"))
        assertTrue("时钟缩放必须取版式常量", catalog().contains("scale = HandPaintLayout.CLOCK_SCALE"))
    }

    @Test
    fun clockScaleYieldsOfficialFontSize() {
        // 54dp × 密度 3.0 = 162px；ClockLayout 字号 = 最短边 × 0.26 × scale
        val fontPx = ClockLayout.fontPx(1080f, 2376f, HandPaintLayout.CLOCK_SCALE)
        assertEquals(162f, fontPx, 2f)
    }

    @Test
    fun handPaintUsesOfficialClockFontAndWeight() {
        // 原版 com/oplus/egview/widget/TimeView.java setTextWidget：水平且非无缝 ⇒ ClockPGX，
        // 字重取布局 textWidget；设备布局实测 textWidget="330"。
        val types = File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/ClockTypefaces.kt").readText()
        assertTrue("时间字型取官方 ClockPGX", types.contains("assets/OPlusSans2.0_ClockPGX.ttf"))
        assertTrue("字重取布局常量", types.contains("HandPaintLayout.CLOCK_WEIGHT"))
        assertTrue("取不到才退系统常规", types.contains("Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)"))
        assertTrue(
            "hook 侧息屏（含进出边）用该字型",
            hook().contains("if (handPaintFace) ClockTypefaces.handPaint(ctx) else ClockTypefaces.timeOf(ctx, style)"),
        )
        assertTrue(
            "预览侧同一判据",
            preview().contains("if (handPaintFace) ClockTypefaces.handPaint(context) else deviceClock"),
        )
    }

    @Test
    fun weightParamsMatchVendorLayoutAndTextView() {
        assertEquals(330, HandPaintLayout.CLOCK_WEIGHT)
        assertEquals(400, HandPaintLayout.DATE_WEIGHT)
        val types = File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/ClockTypefaces.kt").readText()
        assertTrue("日期走系统 SysSans 400 档", types.contains("SysSans-En-Regular.ttf"))
        assertTrue("日期字重取布局常量", types.contains("HandPaintLayout.DATE_WEIGHT"))
        val device = File("src/main/kotlin/com/coloros16/liquidglass/hook/DeviceClockFont.kt").readText()
        assertTrue(
            "要能按 asset 名出字重实例",
            device.contains("fun obtain(cacheDir: File?, asset: String, weight: Int): Typeface?"),
        )
        assertTrue("字重实例走 wght 轴", device.contains("setFontVariationSettings(\"'wght' \$weight\")"))
    }

    @Test
    fun gradientColorsMatchVendorLayout() {
        assertEquals(0xFFFAFF00.toInt(), HandPaintLayout.GRADIENT_START)
        assertEquals(0xFF00FCBF.toInt(), HandPaintLayout.GRADIENT_END)
    }

    @Test
    fun dateAndInfoRowsMatchVendorSpacing() {
        assertEquals(14f / 54f, HandPaintLayout.DATE_FONT_RATIO, 1e-4f)
        assertEquals(0.772f, HandPaintLayout.DATE_CENTER_DELTA, 1e-3f)
        assertEquals(1.154f, HandPaintLayout.INFO_CENTER_DELTA, 1e-3f)
        // 行心 = 时间行心 + 偏移 × 时间字号；折算回屏高必须等于厂商终帧量取值。
        val fontPx = 162f
        val screenH = 2376f
        assertEquals(
            HandPaintLayout.DATE_CENTER_Y,
            (HandPaintLayout.CLOCK_CENTER_Y * screenH + fontPx * HandPaintLayout.DATE_CENTER_DELTA) / screenH,
            2e-4f,
        )
        assertEquals(
            HandPaintLayout.INFO_CENTER_Y,
            (HandPaintLayout.CLOCK_CENTER_Y * screenH + fontPx * HandPaintLayout.INFO_CENTER_DELTA) / screenH,
            2e-4f,
        )
    }

    @Test
    fun dateRowDropsLetterSpacingInHandPaint() {
        // 官方 DateView 无字距属性（默认 0）；沿用 0.10 会把日期行撑宽约 30px。
        val painter = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/ClockGlyphPainter.kt",
        ).readText()
        assertTrue(
            "手绘款日期行字距必须为 0",
            painter.contains("if (handPaint != null) 0f else DATE_LETTER_SPACING"),
        )
        assertTrue(
            "预览回退路径日期同样走系统字型",
            preview().contains("if (handPaint) ClockTypefaces.date() else sansMedium"),
        )
        assertTrue(
            "预览回退路径手绘字距同样为 0",
            preview().contains("text.letterSpacing = if (handPaint) 0f else 0.10f"),
        )
    }

    @Test
    fun painterConsumesHandPaintRowsWithGradient() {
        val painter = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/ClockGlyphPainter.kt",
        ).readText()
        assertTrue("绘制件必须有手绘排布入参", painter.contains("data class HandPaintRows"))
        assertTrue("时间/日期按行铺渐变", painter.contains("glass == null && handPaint != null"))
        assertTrue("渐变由行外接框决定", painter.contains("private fun handPaintGradient"))
        assertTrue("日期行心按偏移取", painter.contains("handPaint.dateCenterOffset"))
        assertTrue("信息行心按偏移取", painter.contains("handPaint.infoCenterOffset"))
        assertTrue("hook 侧装配行排布", hook().contains("HandPaintLayout.DATE_FONT_RATIO"))
        assertTrue("hook 侧传渐变起止色", hook().contains("HandPaintLayout.GRADIENT_START"))
        val clock = File(
            "src/main/kotlin/com/coloros16/liquidglass/hook/aod/SelfDrawnClock.kt",
        ).readText()
        assertTrue("时钟帧携带排布", clock.contains("val handPaint: ClockGlyphPainter.HandPaintRows? = null"))
        assertTrue("排布变化要触发重绘", clock.contains("handPaint != other.handPaint"))
        val layer = File(
            "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt",
        ).readText()
        assertTrue("绘制调用透传排布", layer.contains("handPaint = clock.handPaint"))
    }
}
