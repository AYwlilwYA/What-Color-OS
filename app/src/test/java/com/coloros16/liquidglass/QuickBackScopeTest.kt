package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.QuickBackScope
import com.coloros16.liquidglass.engine.QuickBackScope.Action
import org.junit.Assert.*
import org.junit.Test

class QuickBackScopeTest {
    @Test fun oneBackWaitsForForegroundAndDeliversOnce() {
        val scope = QuickBackScope()
        assertEquals(Action.APP, scope.press(10, 5))
        assertTrue(scope.pending)
        scope.finish()
        assertTrue(scope.claim())
        assertFalse(scope.claim())
        assertFalse(scope.pending)
    }

    @Test fun secondGestureInterruptsAndCancelsQueuedBack() {
        val scope = QuickBackScope()
        assertEquals(Action.APP, scope.press(10))
        assertEquals(Action.INTERRUPT, scope.press(110))
        assertFalse(scope.claim())
        assertEquals(Action.PASS, scope.press(205))
    }

    @Test fun repeatedKeyAndWindowProxyEchoAreNotTwoBacks() {
        val scope = QuickBackScope()
        assertEquals(Action.APP, scope.press(10, 5))
        assertEquals(Action.IGNORE, scope.press(25))
        assertEquals(Action.IGNORE, scope.press(110, 5))
        assertTrue(scope.claim())
        assertEquals(Action.INTERRUPT, scope.press(130, 125))
    }

    @Test fun separatePhysicalPressCanInterruptImmediately() {
        val scope = QuickBackScope()
        assertEquals(Action.APP, scope.press(30, 11))
        assertEquals(Action.INTERRUPT, scope.press(46, 42))
    }

    @Test fun completedTransitionNeverInterruptsNextOpening() {
        val scope = QuickBackScope()
        assertEquals(Action.APP, scope.press(10))
        scope.finish()
        assertEquals(Action.PASS, scope.press(50))
        assertEquals(Action.APP, QuickBackScope().press(55))
    }
}
