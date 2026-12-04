package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * heads-up 决策接管接线契约：决策点 / 呈现真值 / 抑制门控 / 配置与设置页必须同步。
 * 任一环漏接的表现：岛显示了但原生横幅也弹（双横幅），或岛没显示却把横幅压掉（通知丢失）。
 */
class SeedlingHeadsUpContractTest {

    private fun read(vararg parts: String): String =
        File(listOf("src", "main", "kotlin", "com", "coloros16", "liquidglass", *parts).joinToString(File.separator))
            .readText()

    private fun res(vararg parts: String): String =
        File(listOf("src", "main", "res", *parts).joinToString(File.separator)).readText()

    @Test
    fun prefKeyDefaultsToOn() {
        val prefs = read("config", "Prefs.kt")
        assertTrue(prefs.contains("const val KEY_SEEDLING_HEADS_UP_SUPPRESS = \"seedling_heads_up_suppress\""))
        assertTrue(prefs.contains("const val DEFAULT_SEEDLING_HEADS_UP_SUPPRESS = true"))
        val hook = read("hook", "SeedlingTakeoverHook.kt")
        assertTrue(hook.contains("cachedHeadsUpSuppress = p.getBoolean("))
        assertTrue(hook.contains("fun headsUpSuppress(): Boolean"))
    }

    @Test
    fun hookTargetsBothDecisionPaths() {
        val hook = read("hook", "SeedlingHeadsUpHook.kt")
        assertTrue(hook.contains("VisualInterruptionDecisionProviderImpl"))
        assertTrue(hook.contains("makeAndLogHeadsUpDecision"))
        assertTrue(hook.contains("makeUnloggedHeadsUpDecision"))
        assertTrue(hook.contains("NotificationInterruptStateProviderImpl"))
        assertTrue(hook.contains("checkHeadsUp"))
        assertTrue(hook.contains("getShouldInterrupt"))
    }

    @Test
    fun suppressRequiresFedAndCurrentMainAndScene() {
        val hook = read("hook", "SeedlingHeadsUpHook.kt")
        val gate = hook
            .substringAfter("private fun onHeadsUp(")
            .substringBefore("private fun suppressedDecision(")
        assertTrue("必须已由岛上接受", gate.contains("SeedlingNotifSource.onHeadsUp"))
        assertTrue("必须占据主岛", gate.contains("isCurrentMain"))
        assertTrue("受开关门控", gate.contains("headsUpSuppress()"))
        assertTrue("接管关不抑制", gate.contains("takeoverEnabled()"))
        assertTrue("场景不可见不抑制", gate.contains("visibleNow()"))
    }

    @Test
    fun notificationExtractionRunsBeforeSystemDispatch() {
        val src = read("hook", "SeedlingNotifSource.kt")
        val posted = src
            .substringAfter("\"onNotificationPosted\" ->")
            .substringBefore("\"onNotificationRemoved\" ->")
        val extract = posted.indexOf("onPosted(it)")
        val proceed = posted.indexOf("chain.proceed()")
        assertTrue("先提取通知事实", extract >= 0)
        assertTrue("再放行给系统（同轮就要做 heads-up 决策）", proceed > extract)
    }

    @Test
    fun fedKeysTrackedAndCleared() {
        val src = read("hook", "SeedlingNotifSource.kt")
        assertTrue(src.contains("private val fedKeys"))
        assertTrue(src.contains("fedKeys.add(key)"))
        assertTrue(src.contains("fedKeys.remove(key)"))
        assertTrue(src.contains("fedKeys.clear()"))
        assertTrue(src.contains("fun onHeadsUp(key: String): Boolean"))
        assertTrue(src.contains("fun activityIdOf(key: String): String?"))
    }

    @Test
    fun installAndShutdownWired() {
        val takeover = read("hook", "SeedlingTakeoverHook.kt")
        assertTrue(takeover.contains("SeedlingHeadsUpHook.install(api, classLoader)"))
        assertTrue(takeover.contains("SeedlingHeadsUpHook.shutdown()"))
    }

    @Test
    fun settingsSwitchExposed() {
        val layout = res("layout", "view_shell_seedling.xml")
        assertTrue(layout.contains("@+id/switchSeedlingHeadsUpSuppress"))
        val activity = read("ui", "SettingsActivity.kt")
        assertTrue(activity.contains("R.id.switchSeedlingHeadsUpSuppress"))
        val strings = res("values", "strings.xml")
        assertTrue(strings.contains("name=\"settings_seedling_heads_up_suppress\""))
        assertTrue(strings.contains("name=\"settings_seedling_heads_up_suppress_desc\""))
    }
}
