package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.IosShadeDesktopPolicy
import com.coloros16.liquidglass.engine.IosShadeDesktopPolicy.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IosShadeDesktopPolicyTest {
    private val policy = IosShadeDesktopPolicy()

    @Test fun ordinaryControlsAndOriginalResetPassThrough() {
        assertEquals(Action.PASS, policy.next(false, .7f, false))
        assertEquals(Action.PASS, policy.next(false, 1f, true))
        assertEquals(Action.PASS, policy.next(true, 0f, false))
        assertEquals(Action.PASS, policy.next(true, Float.NaN, false))
        assertNull(policy.release(true))
    }

    @Test fun shadeNeutralizesOnlyOnceAndNeverReplaysOnCollapse() {
        assertEquals(Action.RESET, policy.next(true, .1f, false))
        assertEquals(Action.SKIP, policy.next(true, .6f, true))
        assertEquals(Action.SKIP, policy.next(true, 1f, true))
        assertNull(policy.release(false))
        assertNull(policy.release(true))
    }

    @Test fun switchingToControlsRestoresOnlyTheLatestTargetOnce() {
        policy.next(true, .1f, false)
        policy.next(true, .76f, true)
        assertEquals(.76f, requireNotNull(policy.release(true)), 0f)
        assertNull(policy.release(true))
        assertEquals(Action.PASS, policy.next(false, .8f, true))
    }

    @Test fun reconnectResetsNewProxyAndOriginalZeroClearsTheTarget() {
        policy.next(true, .4f, false)
        assertEquals(Action.RESET, policy.next(true, .55f, false))
        assertEquals(Action.PASS, policy.next(true, 0f, true))
        assertNull(policy.release(true))
        assertEquals(Action.RESET, policy.next(true, .2f, true))
    }
}
