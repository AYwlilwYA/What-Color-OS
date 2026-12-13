package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ClockHandoffPolicy
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 原地淡出只留给「桌面端两路承接钟都没有」：有状态栏时钟就必须飞过去。
 *
 * 需求总账明确 HOME 终点优先级 = 大时钟小部件 > 状态栏时钟 > 淡出；
 * 曾经把「状态栏钟不算换手目标」写成原地淡出，真机表现为大钟卡在锁屏位不动。
 */
class ClockFadeInPlaceContractTest {

    private fun stage(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt",
    ).readText()

    private fun bridge(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/DesktopClockAnchorBridge.kt",
    ).readText()

    private fun body(text: String, name: String): String {
        val at = text.indexOf("fun $name(")
        if (at < 0) return ""
        var depth = 0
        var started = false
        val sb = StringBuilder()
        for (i in at until text.length) {
            val c = text[i]
            sb.append(c)
            if (c == '{') { depth++; started = true }
            if (c == '}') { depth--; if (started && depth == 0) break }
        }
        return sb.toString()
    }

    /** 桥口必须能回答「有没有任何承接钟」，不能把状态栏钟漏掉。 */
    @Test
    fun bridgeExposesHomeAnchorPresence() {
        val src = bridge()
        assertTrue(
            "两路合并的判口",
            src.contains("fun homeAnchorPresent(): Boolean = widgetAnchor != null || statusBarAnchor != null"),
        )
        assertTrue("写小部件 alpha 仍只看小部件位", src.contains("moduleTranslates() && widgetAnchor != null"))
        assertTrue("状态栏口径仍在（其它链路要它）", src.contains("fun desktopClockVisible(): Boolean = lastVisible"))
    }

    /** 姿态求值必须走 fadeInPlace 决策，并按非桌面端锚点原地淡出。 */
    @Test
    fun stageAsksForAnyHomeAnchor() {
        val b = body(stage(), "evaluateClockAnchor").replace("\r\n", "\n")
        assertTrue(
            "问策略：补平移 ∧ 有无承接钟 ∧ 交接边",
            b.contains("ClockHandoffPolicy.fadeInPlace(") &&
                b.contains("DesktopClockAnchorBridge.homeAnchorPresent()"),
        )
        assertFalse(
            "不许再拿「只有小部件」当无终点判据",
            b.contains("homeAnchorPresent = DesktopClockAnchorBridge.desktopWidgetPresent()"),
        )
        assertTrue(
            "原地淡出取非桌面端锚点",
            b.contains("ClockHandoffPolicy.inPlaceAnchor(edge)"),
        )
        assertTrue(
            "有承接钟时走状态机插值",
            b.contains("} else {\n            machine.pose\n        }"),
        )
    }

    /** 交接透明度不再以状态栏时钟在场为前提，否则有终点时时钟会满亮飞走。 */
    @Test
    fun handoffFadeDoesNotRequireStatusBarClock() {
        val b = body(stage(), "handoffAlphaOf").replace("\r\n", "\n")
        assertFalse(
            "状态栏时钟可见不能当作「有承接钟」",
            b.contains("desktopClockVisible()"),
        )
        assertTrue("仍按交接进度淡出", b.contains("ClockHandoffPolicy.progress(edge, t)"))
        assertTrue("让位档照旧不动", b.contains("moduleTranslates()"))
    }

    /** 阳性对照：策略层把「有承接钟」判成必须平移，否则上面的接线也没意义。 */
    @Test
    fun positiveControlPolicyTranslatesWheneverHomeAnchorExists() {
        assertTrue(
            "两路全无才原地淡出",
            ClockHandoffPolicy.fadeInPlace(
                nativeTranslates = true,
                homeAnchorPresent = false,
                edge = TransitionEdge.LOCK_TO_HOME,
            ),
        )
        assertFalse(
            "有承接钟（小部件或状态栏钟）⇒ 平移",
            ClockHandoffPolicy.fadeInPlace(
                nativeTranslates = true,
                homeAnchorPresent = true,
                edge = TransitionEdge.LOCK_TO_HOME,
            ),
        )
        assertTrue(ClockHandoffPolicy.handsOff(TransitionEdge.LOCK_TO_HOME))
        assertFalse(ClockHandoffPolicy.handsOff(TransitionEdge.LOCK_TO_AOD))
        // 常态档（C15/C16 无灵感时钟）下，状态栏钟在就一定会飞
        assertFalse(
            "有状态栏钟时不许原地淡出",
            ClockHandoffPolicy.fadeInPlace(true, true, TransitionEdge.LOCK_TO_HOME),
        )
    }
}
