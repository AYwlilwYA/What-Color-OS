package com.coloros16.liquidglass

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import com.coloros16.liquidglass.hook.SidebarPins
import com.coloros16.liquidglass.hook.SidebarTaskPolicy
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SidebarAppsTest {
    @Test fun recentSlotsSkipPinnedAndBackfillInOrder() {
        val rows = listOf("first", "fixed", "first", "next", "last")
        fun pick(pins: Set<String>, slots: Int) = SidebarPins.recentSlots(rows, pins, slots) { it }
        assertEquals(listOf("first", "next"), pick(setOf("fixed"), 2))
        assertEquals(listOf("fixed"), pick(setOf("first"), 1))
        assertEquals(listOf("first", "fixed"), pick(emptySet(), 2))
        assertTrue(pick(rows.toSet(), 2).isEmpty())
    }

    @Test fun pinOrderRoundTripsAndHasNoDuplicatePackages() {
        assertTrue(SidebarPins.read(null).isEmpty())
        val order = SidebarPins.read("one\ntwo\none\n\nthree")
        assertEquals(listOf("one", "two", "three"), order)
        assertEquals(order, SidebarPins.read(order.joinToString("\n")))
        assertEquals(order, SidebarPins.change(order, "two", true))
        assertEquals(order + "four", SidebarPins.change(order, "four", true))
        assertEquals(listOf("one", "three"), SidebarPins.change(order, "two", false))
    }

    @Test fun orderIsPartitionedEvenWhenAUserIdIsReused() {
        assertNotEquals(SidebarPins.key(0, 4), SidebarPins.key(10, 4))
        assertNotEquals(SidebarPins.key(10, 4), SidebarPins.key(10, 9))
        assertTrue(runCatching { SidebarPins.key(0, -1) }.isFailure)
    }

    @Test fun reorderUsesVisiblePositionsAndRetainsHiddenSlots() {
        val order = listOf("one", "hidden", "two", "three")
        val visible = setOf("one", "two", "three")
        assertEquals(listOf("three", "hidden", "one", "two"), SidebarPins.move(order, visible, "three", -2))
        assertEquals(listOf("two", "hidden", "three", "one"), SidebarPins.move(order, visible, "one", 99))
        assertEquals(order, SidebarPins.move(order, visible, "hidden", 0))
        assertEquals(order, SidebarPins.move(order, visible, "missing", 1))
    }

    @Test fun tasksRequireSameUserDisplayAndPackage() {
        fun accept(user: Int = 0, display: Int = 0, id: Int = 7, running: Boolean = true,
                   flags: Int = 0, base: String? = "front") =
            SidebarTaskPolicy.accepts(0, user, display, id, running, flags, "front", base)
        assertTrue(accept())
        assertFalse(accept(user = 10))
        assertFalse(accept(display = 1))
        assertFalse(accept(id = -1))
        assertFalse(accept(running = false))
        assertFalse(accept(flags = Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
        assertFalse(accept(base = "other"))
        assertFalse(accept(base = null))
    }

    @Test fun appLockHiddenProfileAndComponentExclusions() {
        fun allow(pkg: String = "app", same: Boolean = true, enabled: Boolean = true,
                  app: Int = 0, activity: Int = 0) =
            SidebarTaskPolicy.allowed(pkg, "host", setOf("locked", "hidden"), same, enabled, app, activity)
        assertTrue(allow())
        assertFalse(allow("host"))
        assertFalse(allow("locked"))
        assertFalse(allow("hidden"))
        assertFalse(allow(same = false))
        assertFalse(allow(enabled = false))
        assertFalse(allow(app = ApplicationInfo.FLAG_SUSPENDED))
        assertFalse(allow(activity = ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS))
        assertFalse(allow(activity = ActivityInfo.FLAG_NO_HISTORY))
    }

    @Test fun taskLaunchIsRevalidatedAndArtworkIsLazy() {
        val code = File("src/main/kotlin/com/coloros16/liquidglass/hook/SidebarApps.kt").readText()
        assertTrue(code.contains("Context.MODE_PRIVATE"))
        assertFalse(code.substringBefore("fun icon(").contains("loadIcon("))
        val launch = code.substringAfter("fun launch(app: App)")
        assertTrue(launch.contains("actual.topActivity == app.component && task(actual, isFront) != null"))
        assertTrue(launch.contains("app.taskId == -1 -> launchers(app.component.packageName)"))
        assertTrue(launch.indexOf("if (!verified) return false") in 0 until launch.indexOf("SidebarFreeform.launch("))
    }
}
