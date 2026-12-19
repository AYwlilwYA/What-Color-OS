package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.NotifTiltPolicy
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotifTiltPolicyTest {
    @Test fun lockscreenRowsKeepTheirNativeLayoutAndHeadsUpStillFlies() {
        assertFalse(NotifTiltPolicy.allowed(headsUp = false, locked = true, idle = false))
        assertTrue(NotifTiltPolicy.allowed(headsUp = true, locked = true, idle = false))
        assertTrue(NotifTiltPolicy.allowed(headsUp = false, locked = false, idle = false))
        assertTrue(NotifTiltPolicy.allowed(headsUp = true, locked = false, idle = false))
        for (fly in listOf(false, true)) for (locked in listOf(false, true)) {
            assertFalse(NotifTiltPolicy.allowed(fly, locked, idle = true))
        }
    }

    @Test fun theSpringReleasesTransformsAtBothEndsAndOnInvalidInput() {
        for (y in listOf(-480f, -430f, -420f, 60f, 70f, 120f, Float.NaN)) {
            assertEquals(0f, NotifTiltPolicy.fraction(y, -430f, 70f), 0f)
        }
        assertEquals(.5f, NotifTiltPolicy.fraction(-180f, -430f, 70f), .001f)
        assertEquals(0f, NotifTiltPolicy.fraction(1f, 4f, 4f), 0f)
        assertEquals(0f, NotifTiltPolicy.fraction(1f, 4f, Float.POSITIVE_INFINITY), 0f)
    }

    @Test fun cleanupOnlyRestoresPropertiesActuallyOwnedByTheHeadsUpAnimation() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook")
        val src = File(hook, "BlurDrawHook.kt").readText()
        val cleanup = src.substringAfter("private fun zeroNotifFlyOffsetOf(").substringBefore("private fun zeroNotifFlyOffsets(")
        assertTrue("if (a.headsUp)" in cleanup && "a.transform?.restore(t)" in cleanup)
        assertTrue("if (t === view && a.headsUp)" in src)
        assertTrue("NotifTiltPolicy.allowed(a.headsUp" in src)
        val transform = File(hook, "NotifRowTilt.kt").readText()
        for (property in listOf(".scaleX =", ".scaleY =", ".translationX =", ".elevation =", ".translationZ =")) {
            assertFalse(property, property in cleanup || property in transform)
        }
        assertTrue("row.animationMatrix == appliedMatrix" in transform)
        assertTrue("row.resetPivot()" in transform && "row.cameraDistance = camera" in transform)
        assertTrue("row.outlineAmbientShadowColor = ambient" in transform)
        assertTrue("row.outlineSpotShadowColor = spot" in transform)
    }
}
