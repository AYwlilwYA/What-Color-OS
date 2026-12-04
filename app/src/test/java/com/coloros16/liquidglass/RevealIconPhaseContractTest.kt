package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.PhotoStyleMotion
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RevealIconPhaseContractTest {
    @Test fun desktopRevealSnapshotContainsOnlyTheBackdrop() {
        val preview = File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt").readText()
        val reveal = preview.substringAfter("private fun captureRevealTarget(")
            .substringBefore("\n    private fun ")
        assertTrue(reveal.contains("drawEffectBackdrop(off"))
        assertFalse(reveal.contains("drawAppGrid(off"))
        assertFalse(reveal.contains("drawDock(off"))
    }

    @Test fun revealUsesTheDestinationScene() {
        assertEquals(SceneState.HOME, PhotoStyleMotion.toOf(TransitionEdge.LOCK_TO_HOME))
        assertEquals(SceneState.HOME, PhotoStyleMotion.toOf(TransitionEdge.AOD_TO_HOME))
        assertEquals(SceneState.LOCK, PhotoStyleMotion.toOf(TransitionEdge.AOD_TO_LOCK))
        assertEquals(SceneState.AOD, PhotoStyleMotion.toOf(TransitionEdge.LOCK_TO_AOD))
    }
}
