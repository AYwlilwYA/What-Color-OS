package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.IosShadePagePolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IosShadePagePolicyTest {
    private val policy = IosShadePagePolicy

    @Test fun onlyUnlockedEnabledShadeOwnsThePager() {
        assertFalse(policy.controlsOpen(false, 0, 1f, false))
        assertFalse(policy.controlsOpen(true, 1, 1f, false))
        assertFalse(policy.controlsOpen(true, 2, 1f, false))
        assertFalse(policy.controlsOpen(true, 0, 0f, true))
        assertFalse(policy.blockHorizontal(false, true, true))
    }

    @Test fun preserveControlsUntilBothProgressAndManagerHaveClosed() {
        assertTrue(policy.controlsOpen(true, 0, 1f, false))
        assertTrue(policy.controlsOpen(true, 0, .1f, true))
        assertTrue(policy.controlsOpen(true, 0, 0f, false))
        assertFalse(policy.controlsOpen(true, 0, 0f, true))
    }

    @Test fun overlapUsesTheOriginatingPageAndIgnoresHandedness() {
        assertTrue(policy.blockHorizontal(true, true, false))
        assertTrue(policy.blockHorizontal(true, true, true))
        assertTrue(policy.blockHorizontal(true, false, true))
        assertFalse(policy.blockHorizontal(true, false, false))
    }

    @Test fun horizontalVelocityCannotDismissTheControls() {
        assertTrue(policy.keepExpanded(935f, 0f, 18f))
        assertTrue(policy.keepExpanded(-600f, 120f, 18f))
        assertFalse(policy.keepExpanded(40f, -205f, 18f))
        assertFalse(policy.keepExpanded(10f, 0f, 18f))
    }

    @Test fun onlyPagerHorizontalGatesAreIntercepted() {
        val source = File("src/main/kotlin/com/coloros16/liquidglass/hook/IosShadePager.kt").readText()
        assertTrue(source.contains("isInScrollXHotZone"))
        assertTrue(source.contains("isInScrollXOverHotArea"))
        assertTrue(source.contains("updateQSExpandFraction"))
        assertFalse(source.contains("isInScrollYHotZone"))
        assertFalse(source.contains("onTouchEvent"))
        assertFalse(source.contains("dispatchTouchEvent"))
        assertFalse(source.contains("setAlpha("))
        assertFalse(source.contains("applyBlur("))
    }
}
