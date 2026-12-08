package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ClockHandoffPolicy
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 无桌面钟时原地淡出：舞台必须问「桌面有没有承接的小部件」，
 * 而不是把状态栏那颗小时钟当换手目标（照它飞 = 大钟横穿桌面缩进状态栏）。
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

    /** 桥口必须区分「小部件」与「状态栏时钟」两种可见度。 */
    @Test
    fun bridgeExposesWidgetOnlyVisibility() {
        val src = bridge()
        assertTrue("有只算小部件的入口", src.contains("fun desktopWidgetPresent(): Boolean = widgetAnchor != null"))
        assertTrue("状态栏口径仍在（其它链路要它）", src.contains("fun desktopClockVisible(): Boolean = lastVisible"))
    }

    /** 姿态求值必须走 fadeInPlace 决策，并按非桌面端锚点原地淡出。 */
    @Test
    fun stageEvaluatesInPlaceWhenNoDesktopWidget() {
        val b = body(stage(), "evaluateClockAnchor").replace("\r\n", "\n")
        assertTrue(
            "问策略：补平移 ∧ 无小部件 ∧ 交接边",
            b.contains("ClockHandoffPolicy.fadeInPlace(") &&
                b.contains("DesktopClockAnchorBridge.desktopWidgetPresent()"),
        )
        assertTrue(
            "原地淡出取非桌面端锚点",
            b.contains("ClockHandoffPolicy.inPlaceAnchor(edge)"),
        )
        assertTrue(
            "有承接钟时仍走状态机插值",
            b.contains("} else {\n            machine.pose\n        }"),
        )
    }

    /** 交接透明度不再以状态栏时钟在场为前提，否则无小部件时钟会满亮飞走。 */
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

    /** 阳性对照：策略层真把「无小部件」判成原地淡出，否则上面的接线也没意义。 */
    @Test
    fun positiveControlPolicyActuallyDecidesInPlace() {
        assertTrue(
            ClockHandoffPolicy.fadeInPlace(
                nativeTranslates = true,
                desktopWidget = false,
                edge = TransitionEdge.LOCK_TO_HOME,
            ),
        )
        assertFalse(
            ClockHandoffPolicy.fadeInPlace(
                nativeTranslates = true,
                desktopWidget = true,
                edge = TransitionEdge.LOCK_TO_HOME,
            ),
        )
        assertTrue(ClockHandoffPolicy.handsOff(TransitionEdge.LOCK_TO_HOME))
        assertFalse(ClockHandoffPolicy.handsOff(TransitionEdge.LOCK_TO_AOD))
        // 状态栏时钟存在也不改变决策：决策只看小部件位
        assertTrue(
            "小部件位为假就是原地淡出（与状态栏时钟无关）",
            ClockHandoffPolicy.fadeInPlace(true, false, TransitionEdge.LOCK_TO_HOME),
        )
    }
}
