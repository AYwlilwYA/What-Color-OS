package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.edit.ClockText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime

/**
 * 自绘时钟契约：真机画的是预览那一套（字号/字型/颜色/拉伸），系统时钟只让位。
 *
 * 息屏面与锁屏面都接管，三态只剩一颗钟；任何一处退回系统时钟都会让画面闪一下。
 */
class AodSelfClockContractTest {

    private fun read(vararg parts: String): String =
        File(listOf("src", "main", "kotlin", "com", "coloros16", "liquidglass", *parts).joinToString(File.separator))
            .readText()

    @Test
    fun clockTextMatchesPreviewFormatting() {
        assertEquals("09:05", ClockText.time(LocalDateTime.of(2026, 11, 25, 9, 5), is24Hour = true))
        assertEquals("9:05", ClockText.time(LocalDateTime.of(2026, 11, 25, 9, 5), is24Hour = false))
        assertEquals("12:00", ClockText.time(LocalDateTime.of(2026, 11, 25, 0, 0), is24Hour = false))
        assertEquals("12:00", ClockText.time(LocalDateTime.of(2026, 11, 25, 12, 0), is24Hour = false))
        assertEquals("11月25日 周三", ClockText.date(LocalDateTime.of(2026, 11, 25, 9, 5)))
        assertEquals(
            ClockText.minuteOf(LocalDateTime.of(2026, 11, 25, 9, 5, 1)),
            ClockText.minuteOf(LocalDateTime.of(2026, 11, 25, 9, 5, 59)),
        )
        assertTrue(
            ClockText.minuteOf(LocalDateTime.of(2026, 11, 25, 9, 6)) >
                ClockText.minuteOf(LocalDateTime.of(2026, 11, 25, 9, 5)),
        )
    }

    /** 绘制件与换算必须复用预览那两个件，不许另起一套字号/排版。 */
    @Test
    fun layerDrawsWithPreviewPieces() {
        val layer = read("hook", "aod", "AodTransitionLayer.kt")
        assertTrue(layer.contains("ClockGlyphPainter.draw("))
        assertTrue(layer.contains("ClockLayout.fontPx("))
        assertTrue(layer.contains("ClockText.time("))
        assertTrue(layer.contains("ClockText.date("))
        assertTrue("日期色与预览同源", layer.contains("EditChromePainter.DATE_COLOR"))
        assertFalse("不许在本层另存日期色", layer.contains("0xFFE7EDF4"))
        assertFalse("自绘层不许轮询", layer.contains("Thread.sleep"))
        assertFalse("自绘层不许 while 循环", Regex("while\\s*\\(").containsMatchIn(layer))
    }

    /** 分钟更新只走系统广播：注册要带 NOT_EXPORTED，解挂必须注销。 */
    @Test
    fun minuteRefreshIsEventDriven() {
        val layer = read("hook", "aod", "AodTransitionLayer.kt")
        assertTrue(layer.contains("Intent.ACTION_TIME_TICK"))
        assertTrue(layer.contains("Context.RECEIVER_NOT_EXPORTED"))
        val attach = layer.substringAfter("override fun onAttachedToWindow()")
            .substringBefore("override fun onDetachedFromWindow()")
        assertTrue("挂载时注册", attach.contains("registerReceiver("))
        val detach = layer.substringAfter("override fun onDetachedFromWindow()")
            .substringBefore("override fun onDraw(")
        assertTrue("解挂时注销", detach.contains("unregisterReceiver("))
    }

    /** 三条落位路径（静止/转场/补尾）都要绑定自绘时钟，否则换态后回不到自绘。 */
    @Test
    fun hookBindsOnAllThreeClockPaths() {
        val hook = read("hook", "aod", "AodStageHook.kt")
        assertEquals(
            "syncSelfClock 三处调用 + 一次定义",
            4,
            Regex("syncSelfClock\\(").findAll(hook).count(),
        )
        assertFalse("不许只接管息屏面", hook.contains("surface != EditSurface.AOD || state != SceneState.AOD"))
        assertTrue("系统时钟让位", hook.contains("pose.copy(alpha = 0f)"))
        assertTrue("取不到上下文时交回系统时钟", hook.contains("stage-selfclock-nocontext"))
        assertTrue("字型走唯一解析件", hook.contains("ClockTypefaces.timeOf("))
        assertTrue("默认色与预览同源", hook.contains("ClockLayout.AOD_CLOCK_COLOR"))
        assertTrue("锁屏默认色也与预览同源", hook.contains("ClockLayout.LOCK_CLOCK_COLOR"))
        assertTrue("可整体关回系统时钟", hook.contains("private const val SELF_DRAW_CLOCK = true"))
    }

    /** 覆盖舞台尾淡只压世界层：钟画在内容透明度层之外，飞到落点才交接。 */
    @Test
    fun selfClockDrawnOutsideContentAlphaLayer() {
        val layer = read("hook", "aod", "AodTransitionLayer.kt")
        assertTrue("内容透明度通道必须在", layer.contains("fun bindContentAlpha(a: Float)"))
        val b = layer.substringAfter("override fun onDraw(")
            .substringBefore("private fun drawContent(")
        val save = b.indexOf("canvas.saveLayerAlpha")
        val content = b.indexOf("drawContent(canvas, w, h)")
        val restore = b.indexOf("canvas.restoreToCount(content)")
        val clock = b.lastIndexOf("drawSelfClock(canvas, w, h)")
        assertTrue("内容层必须先开层再画", save >= 0 && content > save)
        assertTrue("画完内容要关层", restore > content)
        assertTrue("钟必须在内容层之外画", clock > restore)
    }

    /** 独立窗口舞台没有系统时钟视图：自绘钟必须先绑，不能卡在系统时钟查找的早退后面。 */
    @Test
    fun selfClockBindsBeforeSystemClockLookup() {
        val hook = read("hook", "aod", "AodStageHook.kt")
        val b = hook.substringAfter("private fun applyClockAnchor(")
            .substringBefore("private fun syncSelfClock(")
        val bind = b.indexOf("syncSelfClock(")
        val lookup = b.indexOf("clockViewOf(stageView, surface)")
        assertTrue("自绘绑定必须在", bind >= 0)
        assertTrue("系统时钟查找必须在", lookup >= 0)
        assertTrue("自绘钟要先于系统时钟查找绑定", bind < lookup)
    }
}
