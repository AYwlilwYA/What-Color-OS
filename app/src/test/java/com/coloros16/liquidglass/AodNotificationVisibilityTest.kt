package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodNotificationVisibility
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AodNotificationVisibilityTest {
    private fun alpha(
        state: SceneState = SceneState.AOD,
        edge: TransitionEdge? = null,
        partial: Boolean = true,
        panoramic: Boolean = true,
        bouncer: Boolean = false,
        lock: Float = 1f,
    ) = AodNotificationVisibility.factor(state, edge, partial, panoramic, bouncer, lock)

    @Test fun partialAodHidesTheStackEvenOnAPanoramicHost() {
        assertEquals(0f, alpha(), 0f)
        assertEquals(0f, alpha(panoramic = false), 0f)
        assertEquals(1f, alpha(partial = false), 0f)
        assertEquals(1f, alpha(state = SceneState.LOCK), 0f)
        assertEquals(1f, alpha(state = SceneState.HOME), 0f)
        assertEquals(1f, alpha(bouncer = true), 0f)
    }

    @Test fun lockEdgesFollowTheLockChannelWithoutAnEndpointJump() {
        for (i in 0..100) {
            val t = i / 100f
            assertEquals(t, alpha(edge = TransitionEdge.AOD_TO_LOCK, lock = t), 0f)
            assertEquals(1f - t, alpha(edge = TransitionEdge.LOCK_TO_AOD, lock = 1f - t), 0f)
            assertEquals(1f, alpha(edge = TransitionEdge.AOD_TO_LOCK, partial = false, lock = t), 0f)
        }
        assertEquals(alpha(), alpha(edge = TransitionEdge.LOCK_TO_AOD, lock = 0f), 0f)
        assertEquals(alpha(state = SceneState.LOCK), alpha(edge = TransitionEdge.AOD_TO_LOCK), 0f)
    }

    @Test fun homeEdgesNeverIntroduceLockNotificationsOrOverrideNativeUnlock() {
        assertEquals(0f, alpha(edge = TransitionEdge.HOME_TO_AOD), 0f)
        assertEquals(0f, alpha(edge = TransitionEdge.AOD_TO_HOME), 0f)
        assertEquals(1f, alpha(edge = TransitionEdge.LOCK_TO_HOME, lock = 0f), 0f)
        assertEquals(1f, alpha(edge = TransitionEdge.HOME_TO_LOCK, lock = 0f), 0f)
    }

    @Test fun reassertionDoesNotCompoundAndReleaseRespectsExternalWrites() {
        val gate = AodNotificationVisibility.Multiplier()
        val first = gate.apply(.8f, .5f)
        assertEquals(.4f, first, 0f)
        assertEquals(first, gate.apply(first, .5f), 0f)
        val hidden = gate.apply(first, 0f)
        assertEquals(0f, hidden, 0f)
        assertEquals(.8f, gate.restore(hidden), 0f)
        assertEquals(.7f, gate.restore(.7f), 0f)
        assertEquals(.3f, gate.apply(.6f, .5f), 0f)
        assertEquals(.6f, gate.restore(.3f), 0f)
    }

    @Test fun stageUsesTheSelectedFormAndNeverWritesAbsoluteStackAlpha() {
        val dir = File("src/main/kotlin/com/coloros16/liquidglass")
        val stage = dir.resolve("hook/aod/AodStageHook.kt").readText()
        val gate = dir.resolve("hook/aod/AodNotificationGate.kt").readText()
        val catalog = dir.resolve("ui/aod/AodStyleCatalog.kt").readText()
        assertTrue(catalog.lineSequence().any { "AodStyle(ID_MOUNTAIN," in it && "AodForm.PARTIAL" in it })
        assertTrue("AodStyleCatalog.find(id).form == AodForm.PARTIAL" in stage)
        assertTrue("AodNotificationGate.containsStack(aodContainer, lockNotifs)" in stage)
        assertTrue("syncLockNotifications(layer, findNotificationTarget(layer), null, 1f)" in stage)
        assertFalse("ContentLayerApply.apply(lockNotifs" in stage)
        assertTrue("target.transitionAlpha" in gate)
        assertFalse("target.alpha =" in gate)
    }
}
