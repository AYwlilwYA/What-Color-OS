package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SeedlingNativeOwnership
import com.coloros16.liquidglass.engine.SeedlingStatusPolicy
import com.coloros16.liquidglass.engine.SeedlingScheduler
import org.junit.Assert.*
import org.junit.Test

class SeedlingNativeOwnershipTest {
    private val state = SeedlingNativeOwnership()
    private val charge = SeedlingStatusPolicy.chargingActivity(54, 1, 100L)
    private val audio = SeedlingStatusPolicy.headsetActivity(true, 100L)

    @Test fun aSystemCapsuleTakesPrecedenceOverTheSyntheticBattery() {
        assertFalse(state.useNative(charge))
        state.setSystem(true)
        assertTrue(state.useNative(charge))
        assertFalse(state.useNative(audio))
        state.setSystem(false)
        assertFalse(state.useNative(charge))
    }

    @Test fun richTransitKeepsItsOriginalTouchPath() {
        state.update("1", "metro", "")
        state.update("2", "", "地铁到站")
        state.remove("1")
        assertTrue(state.useNative(null))
        state.remove("2")
        assertFalse(state.useNative(null))
        state.update("3", "delivery", "即将送达")
        assertFalse(state.useNative(audio))
    }

    @Test fun clearingTransitKeepsSystemBatterySignal() {
        state.setSystem(true)
        state.update("metro", "metro", "下一站")
        assertTrue(state.useNative(audio))
        state.clearTransit()
        assertFalse(state.useNative(audio))
        assertTrue(state.useNative(charge))
    }

    @Test fun unknownPluginIsReleasedOnDisconnect() {
        state.unknownVisible(true)
        assertTrue(state.useNative(audio))
        state.clear()
        assertFalse(state.useNative(audio))
    }

    @Test fun pluginAndBroadcastShowOneBatteryWithFallback() {
        val scheduler = SeedlingScheduler()
        val plugin = charge.copy(id = "seedling:charge", source = "battery")
        scheduler.upsert(charge)
        scheduler.upsert(plugin)
        scheduler.upsert(charge.copy(id = "notif:charge"))
        val one = scheduler.layout(101L)
        assertEquals(plugin, one.main)
        assertNull(one.left)
        scheduler.remove(plugin.id)
        assertEquals(charge, scheduler.layout(102L).main)
        assertNull(scheduler.layout(102L).left)
        scheduler.upsert(audio)
        assertNotNull(scheduler.layout(103L).left)
    }
}
