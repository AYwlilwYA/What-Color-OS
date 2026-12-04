package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 状态栏自绘球必须跟着系统图标色走：分发器入口挂上、当前色直落、注册后不再自判。 */
class StatusBarDuoTintFollowContractTest {

    private fun hook(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/BlurDrawHook.kt",
    ).readText()

    private fun duo(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/statusbar/StatusBarDuoView.kt",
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

    @Test
    fun dispatcherEntryIsHookedAndPushedToDuo() {
        val src = hook()
        assertTrue("分发器类名缺失", src.contains("DarkIconDispatcherImpl"))
        assertTrue("未挂分发器逐帧入口", src.contains("\"applyDarkIntensity\""))
        assertTrue("未推送系统色", src.contains("StatusBarDuoHost.onSystemTint("))
    }

    @Test
    fun systemTintLandsImmediatelyAndRegistersReceiver() {
        val b = body(duo(), "onSystemTint")
        assertTrue("onSystemTint 未找到", b.isNotEmpty())
        assertTrue("系统色必须直落，不能再叠自己的补间", b.contains("setTintImmediate("))
        assertTrue("拿到实例后必须注册接收器", b.contains("registerTint("))
    }

    @Test
    fun registeredDuoNoLongerSelfJudges() {
        val b = body(duo(), "correctTintOnDraw")
        assertTrue("correctTintOnDraw 未找到", b.isNotEmpty())
        assertTrue("已注册分发器时以系统色为准", b.contains("if (registered) return"))
    }
}
