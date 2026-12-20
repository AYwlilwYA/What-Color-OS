package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodGreeting
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AodGreetingTest {
    @Test fun oldAndEmptyEntriesHaveADefault() {
        assertEquals("晚安，好梦", AodGreeting.display(""))
        assertNull(AodGreeting.validate("  \n  "))
        assertEquals("星河", AodGreeting.display(" 星河 "))
    }

    @Test fun twoLinesKeepTheirOwnSpacingAndRejectEmptyLines() {
        assertEquals("星 河\n满月", AodGreeting.validate(" 星 河 \r\n 满月  "))
        assertNull(AodGreeting.validate("甲\n\n乙"))
        assertNull(AodGreeting.validate("甲\n乙\n丙"))
    }

    @Test fun supplementaryCharactersAreCountedOnce() {
        val line = "🌙".repeat(24)
        assertEquals(line, AodGreeting.validate(line))
        assertNull(AodGreeting.validate(line + "星"))
        assertEquals("$line\n$line", AodGreeting.validate("$line\n$line"))
    }

    @Test fun bothDisplaysConsumeTheSavedGreetingWithoutLoggingIt() {
        val root = File("src/main/kotlin/com/coloros16/liquidglass")
        fun source(path: String) = root.resolve(path).readText()
        val store = source("ui/aod/AodConfigStore.kt")
        assertTrue(store.contains("item.optString(\"greeting\", \"\")"))
        assertTrue(store.contains(".put(\"greeting\", config.greeting)"))
        assertTrue(source("ui/SettingsActivity.kt").contains(".putString(Prefs.KEY_ALIVE_AOD_GREETING, greeting)"))
        assertTrue(source("hook/aod/AodStageHook.kt").contains("prefs.getString(Prefs.KEY_ALIVE_AOD_GREETING"))
        assertTrue(source("ui/aod/AodPreviewView.kt").contains("greetingPainter.draw("))
        val hook = source("hook/aod/AodTransitionLayer.kt")
        assertTrue(hook.contains("greetingPainter.set(message)"))
        assertFalse(hook.contains("greeting-draw text="))
    }
}
