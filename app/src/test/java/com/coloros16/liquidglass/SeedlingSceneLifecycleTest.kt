package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SeedlingAlertPolicy
import com.coloros16.liquidglass.engine.SeedlingDisplayRules
import com.coloros16.liquidglass.engine.SeedlingKind
import com.coloros16.liquidglass.engine.SeedlingKindPolicy
import com.coloros16.liquidglass.engine.SeedlingKindSwitches
import com.coloros16.liquidglass.engine.SeedlingSceneState
import com.coloros16.liquidglass.engine.SeedlingSleepGate
import com.coloros16.liquidglass.engine.TransitionEdge
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeedlingSceneLifecycleTest {
    @Test fun sleepEdgesHideEarlyAndCancellationNeedsAnUnlockedInteractiveDisplay() {
        for (edge in listOf(TransitionEdge.HOME_TO_AOD, TransitionEdge.LOCK_TO_AOD)) {
            assertTrue(SeedlingSleepGate.waitForDisplay(false, edge, interactive = true, locked = false))
        }
        assertTrue(SeedlingSleepGate.waitForDisplay(true, null, interactive = true, locked = true))
        assertTrue(SeedlingSleepGate.waitForDisplay(true, null, interactive = false, locked = false))
        assertFalse(SeedlingSleepGate.waitForDisplay(true, null, interactive = true, locked = false))
        assertTrue(SeedlingSleepGate.waitForDisplay(true, TransitionEdge.AOD_TO_LOCK, false, true))
        assertFalse(SeedlingSleepGate.waitForDisplay(true, TransitionEdge.AOD_TO_LOCK, true, true))
        assertFalse(SeedlingSleepGate.waitForDisplay(true, TransitionEdge.AOD_TO_HOME, true, false))
        assertFalse(SeedlingSleepGate.waitForDisplay(false, TransitionEdge.HOME_TO_LOCK, true, true))
    }

    @Test fun anAlertCannotReopenOnADetachedOrReplacedCapsule() {
        assertTrue(SeedlingAlertPolicy.canDeliver("a", "a", true, 0f, 0f))
        assertFalse(SeedlingAlertPolicy.canDeliver("a", "a", false, 0f, 0f))
        assertFalse(SeedlingAlertPolicy.canDeliver("a", "b", true, 0f, 0f))
        assertFalse(SeedlingAlertPolicy.canDeliver("a", null, true, 0f, 0f))
        assertFalse(SeedlingAlertPolicy.canDeliver("a", "a", true, .1f, 1f))
        assertFalse(SeedlingAlertPolicy.canDeliver("a", "a", true, .4f, 0f))
    }

    @Test fun lockscreenAllowsMediaButDozeDoesNotAllowAnIndependentWindow() {
        fun visible(awake: Boolean, media: Boolean = true) = SeedlingKindPolicy.shouldShow(
            SeedlingKind.MEDIA, SeedlingKindSwitches(media = media), SeedlingDisplayRules(),
            SeedlingSceneState(onLockscreen = awake, onAod = !awake),
        )
        assertTrue(visible(true))
        assertFalse(visible(false))
        assertFalse(visible(true, media = false))
    }

    @Test fun gateIsInstalledBeforeContentAndScreenOffDiscardsPendingWork() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook")
        val takeover = File(hook, "SeedlingTakeoverHook.kt").readText()
        assertTrue(takeover.indexOf("SeedlingSceneGate.install(ctx)") in 0 until takeover.indexOf("SeedlingMediaSource.install(ctx)"))
        val gate = File(hook, "SeedlingSceneGate.kt").readText()
        assertTrue("if (Looper.myLooper() != mainHandler.looper)" in gate)
        assertTrue("if (!screenOn || waitingForDisplay) return false" in gate)
        assertTrue("SeedlingSceneGate.onAodEdge(edge)" in File(hook, "AodHandoffHook.kt").readText())
        val window = File(hook, "SeedlingIslandWindow.kt").readText()
        val detach = window.substringAfter("private fun removeInternal()").substringBefore("private fun forceTouchRegionRefresh(")
        assertTrue("cancelPendingAlert()" in detach)
        assertTrue("scheduler.expandedId = null" in detach)
        assertTrue("morphSpring.snap(0f)" in detach)
        assertTrue("if (dir > 0 && !SeedlingSceneGate.visibleNow()) return" in window)
        assertTrue("SeedlingAlertPolicy.canDeliver(" in window)
    }
}
