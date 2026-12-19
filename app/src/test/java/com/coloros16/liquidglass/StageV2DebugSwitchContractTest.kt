package com.coloros16.liquidglass

import com.coloros16.liquidglass.config.Prefs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 三态过渡 V2 调试开关契约：调试页有入口、写同一个 prefs 键、默认关闭。
 */
class StageV2DebugSwitchContractTest {

    private fun src(relative: String): String = File("src/main/$relative").readText().replace("\r\n", "\n")

    @Test
    fun debugPageCarriesTheSwitch() {
        val internal = src("res/layout/view_shell_internal.xml")
        assertTrue("内部调试页要有 V2 开关", internal.contains("android:id=\"@+id/switchAliveAodStageV2\""))
        assertTrue("开关标签走字符串资源", internal.contains("@string/settings_alive_aod_stage_v2"))
        assertTrue("开关说明走字符串资源", internal.contains("@string/settings_alive_aod_stage_v2_desc"))
        val legacy = src("res/layout/view_cat_log.xml")
        assertTrue("旧日志分类页同步有入口", legacy.contains("android:id=\"@+id/switchAliveAodStageV2\""))
        val activity = src("kotlin/com/coloros16/liquidglass/ui/SettingsActivity.kt")
        assertTrue(
            "开关必须绑到 V2 的 prefs 键与默认值",
            activity.contains(
                "R.id.switchAliveAodStageV2,\n            Prefs.KEY_ALIVE_AOD_STAGE_V2,\n            Prefs.DEFAULT_ALIVE_AOD_STAGE_V2,",
            ),
        )
    }

    @Test
    fun labelsArePresent() {
        val strings = src("res/values/strings.xml")
        assertTrue(strings.contains("<string name=\"settings_stage_section\">三态过渡（实验）</string>"))
        assertTrue(strings.contains("<string name=\"settings_alive_aod_stage_v2\">三态过渡 V2（实验）</string>"))
        assertTrue(strings.contains("name=\"settings_alive_aod_stage_v2_desc\""))
    }

    @Test
    fun defaultStaysOffAndGateReadsSameKey() {
        assertFalse("V2 默认必须关闭", Prefs.DEFAULT_ALIVE_AOD_STAGE_V2)
        val gate = src("kotlin/com/coloros16/liquidglass/hook/aod/v2/TransitionSignalBus.kt")
        assertTrue(
            "闸门读同一个键与默认值",
            gate.contains("Prefs.KEY_ALIVE_AOD_STAGE_V2, Prefs.DEFAULT_ALIVE_AOD_STAGE_V2"),
        )
    }
}
