package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SeedlingCapsuleWidth
import com.coloros16.liquidglass.engine.SeedlingCutoutGeometry
import com.coloros16.liquidglass.engine.SeedlingKind
import com.coloros16.liquidglass.engine.SeedlingLayoutParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 胶囊宽度测量契约：engine 纯函数夹取 + 岛窗口真实委托。 */
class SeedlingCapsuleWidthContractTest {

    private val p = SeedlingLayoutParams()

    private fun measure(fixed: Float): (String, Boolean) -> Float = { _, _ -> fixed }

    private fun compute(
        label: String = "",
        timerDigits: String = "",
        isTimer: Boolean = false,
        isMedia: Boolean = false,
        hasTrailing: Boolean = false,
        hole: SeedlingCutoutGeometry.Hole? = null,
        wrap: Boolean = false,
        textPx: Float = 20f,
    ): Float = SeedlingCapsuleWidth.compute(
        kind = if (isTimer) SeedlingKind.TIMER else SeedlingKind.MEDIA,
        label = label,
        timerDigits = timerDigits,
        hasTrailing = hasTrailing,
        isCompactMedia = isMedia,
        compactAccessoryPx = 0f,
        compactBracketEdgePx = 0f,
        params = p,
        density = 1f,
        screenW = 1080,
        hole = hole,
        wrap = wrap,
        measureText = measure(textPx),
    )

    @Test
    fun shortLabelHugsTextExactly() {
        // 内边距 10 + 图标 20 + 间隙 8 + 文字 20 = 58（不再被固定下限撑宽）
        assertEquals(58f, compute(label = "Hi", textPx = 20f), 0.01f)
    }

    @Test
    fun longLabelGrowsWithMeasuredText() {
        // 上限文本预算 648-10-20=618，10+20+8+618=656
        assertEquals(656f, compute(label = "long", textPx = 1000f), 0.01f)
    }

    @Test
    fun emptyLabelKeepsOnlyIconAndPadding() {
        // 10+20+8 = 38，不补空文字位
        assertEquals(38f, compute(label = "", textPx = 500f), 0.01f)
    }

    @Test
    fun timerUsesDigitsNotLabel() {
        // 数字 200px + 4dp → 10+20+8+204=242
        assertEquals(242f, compute(timerDigits = "00:05", isTimer = true, label = "ignored", textPx = 200f), 0.01f)
    }

    @Test
    fun widthShrinksExactlyWithShorterText() {
        val long = compute(label = "a", textPx = 200f)
        val short = compute(label = "a", textPx = 50f)
        assertEquals("宽度须随文字等量收缩", 150f, long - short, 0.01f)
    }

    @Test
    fun trailingAddsOnlyWhenPresent() {
        val withTrail = compute(label = "a", textPx = 100f, hasTrailing = true)
        val without = compute(label = "a", textPx = 100f, hasTrailing = false)
        // 尾部宽 18 + 间隙 8
        assertEquals(26f, withTrail - without, 0.01f)
    }

    @Test
    fun compactMediaWidthFromGeometry() {
        // 紧凑媒体端部 8 + 封面 24 + 间隙 6 + 波形 20 + 端部 8 = 66
        assertEquals(66f, compute(isMedia = true, textPx = 0f), 0.01f)
    }

    @Test
    fun wrapAroundCenteredHoleAddsOnlyHoleAndGaps() {
        val hole = SeedlingCutoutGeometry.Hole(420f, 0f, 540f, 120f, 1080f)
        val w = compute(label = "Hi", hole = hole, wrap = true, textPx = 20f)
        // 纯内容 58 + 孔 120 + 多出的一侧间隙 8 = 186；孔站位固定但不再多留空位
        assertEquals(186f, w, 0.01f)
        assertTrue("包孔宽度须覆盖孔加两侧间隙", w >= 120f + 8f * 2f)
    }

    @Test
    fun windowDelegatesToEngine() {
        val src = File("src/main/kotlin/com/coloros16/liquidglass/hook/SeedlingIslandWindow.kt").readText()
        assertTrue("岛窗口宽度须走 engine 测量", src.contains("SeedlingCapsuleWidth.compute("))
        assertTrue("测量器须注入", src.contains("measureText = { text, mono ->"))
    }
}
