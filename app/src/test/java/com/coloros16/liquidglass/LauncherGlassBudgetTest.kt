package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.LauncherGlassBudget as Budget
import org.junit.Assert.*
import org.junit.Test

class LauncherGlassBudgetTest {
    @Test fun idleAndHiddenStopScheduling() {
        assertFalse(Budget.followLive(false, true, false, 0))
        assertFalse(Budget.followLive(true, false, false, 0))
        assertFalse(Budget.followLive(true, true, true, 0))
        assertFalse(Budget.followLive(true, true, false, 3))
        assertTrue(Budget.followLive(true, true, false, 0))
    }

    @Test fun stillContentStopsWhileChangingContentContinues() {
        var unchanged = 0
        var next = 0L
        var grabs = 0
        for (ms in 0L..60000L step 8L) {
            if (!Budget.followLive(true, true, false, unchanged) || ms < next) continue
            grabs++
            unchanged++
            next = ms + Budget.intervalMs(0, false, unchanged)
        }
        assertEquals(3, grabs)
        assertTrue(Budget.followLive(true, true, false, 0))
    }

    @Test fun pacingHonorsSlowerUserRate() {
        assertEquals(33L, Budget.intervalMs(0, false, 0))
        assertEquals(16L, Budget.intervalMs(0, true, 0))
        assertEquals(500L, Budget.intervalMs(500, true, 2))
        assertEquals(132L, Budget.intervalMs(0, false, 2))
    }

    @Test fun overflowPreservesJustRegisteredAndRecentFolders() {
        val victims = Budget.evictions((0..512).toList(), 0, 512) { if (it == 481) Long.MIN_VALUE else it.toLong() }
        assertEquals(65, victims.size)
        assertEquals(481, victims.first())
        assertFalse(0 in victims)
        assertFalse(512 in victims)
        assertTrue(Budget.evictions(listOf(1,2), 2, 2) { 0L }.isEmpty())
    }
}
