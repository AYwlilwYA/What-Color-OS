package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.TransitionInstanceGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 过期转场事件必须真正失效：实例收尾后的迟到帧不得再写状态或喂渲染。 */
class TransitionInstanceGuardTest {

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
    fun freshInstanceAcceptsEveryState() {
        val g = TransitionInstanceGuard()
        assertFalse(g.shouldDrop("STARTED"))
        assertFalse(g.shouldDrop("RUNNING"))
        assertFalse(g.shouldDrop(null))
    }

    @Test
    fun finishedInstanceDropsLateFrames() {
        val g = TransitionInstanceGuard()
        g.onState("RUNNING")
        g.onState("FINISHED")
        assertTrue(g.isDone())
        assertTrue("收尾后的 RUNNING 必须丢弃", g.shouldDrop("RUNNING"))
        assertTrue("重复 FINISHED 也必须丢弃", g.shouldDrop("FINISHED"))
        assertTrue("收尾后的 CANCELED 也必须丢弃", g.shouldDrop("CANCELED"))
    }

    @Test
    fun canceledInstanceAlsoExpires() {
        val g = TransitionInstanceGuard()
        g.onState("CANCELED")
        assertTrue(g.shouldDrop("RUNNING"))
    }

    @Test
    fun newStartReopensInstance() {
        val g = TransitionInstanceGuard()
        g.onState("FINISHED")
        g.onStart()
        assertFalse(g.isDone())
        assertFalse(g.shouldDrop("RUNNING"))
    }

    @Test
    fun startedStateReopensWithoutStartHook() {
        val g = TransitionInstanceGuard()
        g.onState("FINISHED")
        assertFalse("系统 STARTED 视作新实例", g.shouldDrop("STARTED"))
        g.onState("STARTED")
        assertFalse(g.isDone())
    }

    @Test
    fun hookWiresGuardOnBothEntryPoints() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/AodHandoffHook.kt").readText()
        assertTrue(
            hook.contains("private val instanceGuard = com.coloros16.liquidglass.engine.TransitionInstanceGuard()"),
        )
        val emit = body(hook, "recordEmit")
        val update = body(hook, "recordUpdate")
        for ((name, src) in listOf("emit" to emit, "update" to update)) {
            assertTrue("$name 必须判过期", src.contains("instanceGuard.shouldDrop(stateName)"))
            assertTrue(
                "$name 过期判定必须先于喂桥",
                src.indexOf("instanceGuard.shouldDrop(stateName)") < src.indexOf("feedBridge()"),
            )
            assertTrue("$name 收尾登记", src.contains("instanceGuard.onState(stateName)"))
        }
        assertTrue("start 开新实例", body(hook, "recordStart").contains("instanceGuard.onStart()"))
        assertTrue("热重载清实例", body(hook, "shutdownForHotReload").contains("instanceGuard.onStart()"))
    }
}
