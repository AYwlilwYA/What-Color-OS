package com.coloros16.liquidglass

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SidebarEntryContractTest {
    private val source = File("src/main/kotlin/com/coloros16/liquidglass/ui/SettingsActivity.kt").readText()
    private val layouts = File("src/main/res/layout")

    private fun ids(layout: String): List<String> {
        val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(layouts, "$layout.xml"))
        val nodes = xml.getElementsByTagName("*")
        return (0 until nodes.length).mapNotNull {
            nodes.item(it).attributes.getNamedItem("android:id")?.nodeValue?.substringAfter('/')
        }
    }

    @Test fun gestureHasOneDedicatedSwitchAndGlassSettingsAreUnchanged() {
        for (glass in listOf("view_shell_glass", "view_cat_components")) {
            assertTrue("保留原厂玻璃 $glass", "switchSmartSidebarGlass" in ids(glass))
            assertFalse("手势移出 $glass", "switchRightBackSidebar" in ids(glass))
        }
        assertEquals(listOf("switchRightBackSidebar", "tvSidebarHoldValue", "seekSidebarHold"), ids("view_cat_sidebar"))
        assertEquals(1, source.split("R.id.switchRightBackSidebar").size - 1)
    }

    @Test fun functionSearchFindsBothEdgesAndOpensTheSidebarCategory() {
        assertTrue("funcRowSidebar" in ids("view_shell_func"))
        val entry = source.substringAfter("R.id.funcRowSidebar,").substringBefore("),")
        assertTrue(entry.contains("cat/sidebar"))
        assertTrue(entry.contains("R.string.settings_func_sidebar_desc"))
        assertTrue(source.contains("row.setOnClickListener { pushScreen(entry.target) }"))
        val strings = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/values/strings.xml")).getElementsByTagName("string")
        val labels = (0 until strings.length).associate {
            val text = strings.item(it)
            text.attributes.getNamedItem("name").nodeValue to text.textContent
        }
        val keywords = labels.getValue("settings_func_sidebar") + labels.getValue("settings_func_sidebar_desc") + entry
        for (query in listOf("侧边栏", "左边缘", "右边缘", "返回手势", "返回箭头", "停留半秒", "停留时间", "最近任务")) {
            assertTrue(query, keywords.contains(query))
        }
        val instructions = labels.getValue("settings_right_back_sidebar_desc")
        assertTrue(instructions.contains("左边缘或右边缘"))
        assertTrue(labels.getValue("settings_func_sidebar_desc").contains("变成四格后松手"))
        val slide = instructions.indexOf("再往里拉一段")
        val hold = instructions.indexOf("停留")
        assertFalse(instructions.contains("停留半秒"))
        val icon = instructions.indexOf("四个小方块")
        val release = instructions.indexOf("松手打开侧边栏")
        assertTrue(slide >= 0 && slide < hold && hold < icon && icon < release)
        val retract = instructions.indexOf("往回滑可恢复箭头")
        val retry = instructions.indexOf("再向内滑一段")
        val secondHold = instructions.lastIndexOf("重新停留")
        assertTrue(retract > release && instructions.indexOf("手指不松开") in (retract + 1) until retry)
        assertTrue(retry < secondHold && secondHold < instructions.indexOf("四格才会再次出现"))
    }

    @Test fun categoryUsesExistingPreferenceWithoutAnyGlassToggle() {
        assertTrue(source.contains("""Category("sidebar", R.string.settings_func_sidebar, R.string.settings_func_sidebar_desc, R.layout.view_cat_sidebar)"""))
        assertTrue(source.contains("\"sidebar\" -> bindSidebar(view)"))
        val binder = source.substringAfter("private fun bindSidebar(").substringBefore("private fun ")
        assertTrue(binder.contains("writePrefBoolean(Prefs.KEY_RIGHT_BACK_SIDEBAR, checked)"))
        assertTrue(binder.contains("refreshBooleanSwitch(toggle, listener, Prefs.KEY_RIGHT_BACK_SIDEBAR, false)"))
        assertFalse(binder.contains("Glass"))
        assertFalse(binder.contains("GLASS"))
    }

    @Test fun holdSliderAndSystemUiUseTheSameNotifiedKey() {
        val binder = source.substringAfter("private fun bindSidebar(").substringBefore("private fun ")
        val key = "Prefs.KEY_RIGHT_BACK_SIDEBAR_HOLD_MS"
        assertTrue(binder.contains("bindIntSeekBarStep("))
        assertTrue(binder.contains(key))
        assertTrue(binder.contains("max = timing.STEPS, step = timing.STEP_MS, offset = timing.MIN_MS"))
        val notify = source.substringAfter("private fun putConfig(").substringBefore("private fun ")
        assertTrue(notify.contains("key == $key"))
        assertTrue(notify.contains("Prefs.SYSTEM_UI_FEATURES_URI"))
        val hooks = File("src/main/kotlin/com/coloros16/liquidglass/hook")
        assertTrue(hooks.resolve("SystemUiFeatureObserver.kt").readText().contains("RightBackSidebarHook.refreshSettings()"))
        val hook = hooks.resolve("RightBackSidebarHook.kt").readText()
        assertTrue(hook.contains("Prefs.readIntCompat("))
        assertTrue(hook.contains(key))
        assertTrue(hook.contains("arrow = pulled, holdMs = holdMs"))
    }
}
