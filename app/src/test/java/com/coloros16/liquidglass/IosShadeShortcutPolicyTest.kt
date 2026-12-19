package com.coloros16.liquidglass

import com.coloros16.liquidglass.hook.IosShadeShortcutPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IosShadeShortcutPolicyTest {
    @Test fun paddedAndUnpaddedVectorsUseNativeProportions() {
        assertEquals(144, IosShadeShortcutPolicy.edge(144, 144, 144))
        assertEquals(72, IosShadeShortcutPolicy.edge(144, 144, 72))
        assertEquals(55, IosShadeShortcutPolicy.edge(109, 144, 72))
    }

    @Test fun neverExceedCircleOrDrawInvalidResources() {
        assertEquals(48, IosShadeShortcutPolicy.edge(48, 48, 96))
        assertEquals(0, IosShadeShortcutPolicy.edge(0, 48, 24))
        assertEquals(0, IosShadeShortcutPolicy.edge(48, 0, 48))
        assertEquals(0, IosShadeShortcutPolicy.edge(48, 48, -1))
    }

    @Test fun onlyVisibleAndExplicitlyUnlockedCanLaunch() {
        assertTrue(IosShadeShortcutPolicy.canLaunch(true, true, false))
        assertFalse(IosShadeShortcutPolicy.canLaunch(true, true, null))
        assertFalse(IosShadeShortcutPolicy.canLaunch(true, true, true))
        assertFalse(IosShadeShortcutPolicy.canLaunch(false, true, false))
        assertFalse(IosShadeShortcutPolicy.canLaunch(true, false, false))
    }
}
