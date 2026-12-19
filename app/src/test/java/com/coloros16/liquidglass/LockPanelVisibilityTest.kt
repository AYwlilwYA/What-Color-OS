package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.LockPanelVisibility
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockPanelVisibilityTest {
    private val visibility = LockPanelVisibility()

    @Test fun lockQsOpensOnceAndRestoresWithoutRebinding() {
        assertFalse(visibility.covered(false))
        visibility.updateStatus(1)
        assertFalse(visibility.covered(false))
        assertTrue(visibility.updateQs(0.001f))
        assertTrue(visibility.covered(false))
        assertFalse(visibility.updateQs(1f))
        assertFalse(visibility.updateQs(Float.NaN))
        assertTrue(visibility.covered(false))
        assertFalse(visibility.covered(true))
        assertTrue(visibility.updateQs(0f))
        assertFalse(visibility.covered(false))
    }

    @Test fun lockedShadeAndQsEachKeepTheOtherCovered() {
        visibility.updateStatus(2)
        assertTrue(visibility.covered(false))
        visibility.updateQs(1f)
        visibility.updateStatus(1)
        assertTrue(visibility.covered(false))
        visibility.updateStatus(2)
        visibility.updateQs(0f)
        assertTrue(visibility.covered(false))
        visibility.updateStatus(1)
        assertFalse(visibility.covered(false))
    }

    @Test fun homeKeepsOnlyTheMovingClockAndHidesStaticContent() {
        visibility.updateStatus(1)
        visibility.updateStatus(0)
        assertFalse(visibility.covered(false, handingOff = true))
        assertTrue(visibility.covered(false, handingOff = false))
        assertFalse(visibility.covered(true))
        visibility.updateQs(1f)
        visibility.updateStatus(1)
        assertFalse(visibility.covered(false))
    }

    @Test fun hotReloadDropsStalePanelState() {
        visibility.updateStatus(2)
        visibility.updateQs(1f)
        visibility.reset()
        assertFalse(visibility.covered(false))
        assertFalse(visibility.updateStatus(99))
    }

    @Test fun realEventsReachStageAndSeparateInteractiveLayers() {
        val stage = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val installed = stage.substringAfter("installed = hook > 0").substringBefore("val stale =")
        val bindings = installed.substringAfter("if (installed) {", "").substringBefore("}")
        assertTrue(bindings.contains("mountPanelSignals(api, loader)"))
        assertTrue(bindings.contains("watchLayout(api)"))
        assertTrue(stage.contains("getDeclaredMethod(\"setQsExpansion\", Float::class.javaPrimitiveType)"))
        assertTrue(stage.contains("getDeclaredMethod(\"setState\", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)"))
        assertTrue(stage.contains("current.invoke(chain.getThisObject())"))
        assertTrue(stage.contains("panelVisibility.covered(layer.surface == SceneState.AOD, layer.transitionPlaying)"))
        assertTrue(stage.contains("widgetLayer?.let { setPanelVisibility(it, panelVisibility.covered(widgetOnAod)) }"))
        assertTrue(stage.contains("extraPillLayer?.let { setPanelVisibility(it, panelVisibility.covered(false)) }"))
        assertTrue(stage.contains("if (covered || bouncerVisible) View.INVISIBLE else View.VISIBLE"))
    }
}
