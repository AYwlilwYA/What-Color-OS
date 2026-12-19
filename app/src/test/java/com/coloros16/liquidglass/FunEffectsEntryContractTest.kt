package com.coloros16.liquidglass

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FunEffectsEntryContractTest {
    private val source = File("src/main/kotlin/com/coloros16/liquidglass/ui/SettingsActivity.kt").readText()
    private val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()

    private fun ids(layout: String): List<String> {
        val nodes = parser.parse(File("src/main/res/layout/$layout.xml")).getElementsByTagName("*")
        return (0 until nodes.length).mapNotNull {
            nodes.item(it).attributes.getNamedItem("android:id")?.nodeValue?.substringAfter('/')
        }
    }

    @Test fun listFoldHasOneSwitchAndKeepsItsKeyAndScopeInstructions() {
        assertEquals(listOf("switchListFold"), ids("view_cat_fun_effects"))
        val page = File("src/main/res/layout/view_cat_fun_effects.xml").readText()
        assertTrue("@string/motion_list_fold_desc" in page)
        assertEquals(1, source.split("R.id.switchListFold").size - 1)
        assertTrue("\"fun-effects\" -> bindGlassSwitch(view, R.id.switchListFold, Prefs.KEY_LIST_FOLD_ENABLE, false)" in source)
        val launcher = ids("view_shell_launcher")
        assertFalse("switchListFold" in launcher)
        assertTrue(launcher.containsAll(listOf("switchIconOrbit", "switchIconGravity", "switchAnimOpen", "switchAnimClose")))
    }

    @Test fun functionEntryAndSearchOpenTheSameCategory() {
        assertEquals(1, ids("view_shell_func").count { it == "funcRowFunEffects" })
        assertTrue("Category(\"fun-effects\", R.string.settings_func_fun_effects, R.string.settings_func_fun_effects_desc, R.layout.view_cat_fun_effects)" in source)
        assertTrue("R.id.funcRowFunEffects, \"cat/fun-effects\"" in source)
        assertTrue("FuncSub(R.string.motion_list_fold, \"cat/fun-effects\"" in source)
        assertFalse("FuncSub(R.string.motion_list_fold, \"launcher\"" in source)
        val strings = parser.parse(File("src/main/res/values/strings.xml")).getElementsByTagName("string")
        val labels = (0 until strings.length).associate {
            val text = strings.item(it)
            text.attributes.getNamedItem("name").nodeValue to text.textContent
        }
        assertEquals("趣味效果", labels.getValue("settings_func_fun_effects"))
        val title = labels.getValue("motion_list_fold")
        assertTrue(title in labels.getValue("settings_func_fun_effects_desc"))
        assertFalse(title in labels.getValue("settings_func_launcher_desc"))
        assertTrue("作用域" in labels.getValue("motion_list_fold_desc"))
    }
}
