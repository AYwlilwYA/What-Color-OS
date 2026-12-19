package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ClockSource
import com.coloros16.liquidglass.engine.ScreenMetrics
import com.coloros16.liquidglass.engine.TransitionBridge
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitionBridgeEnsurePlayingTest {

    private var fakeNow = 1000L

    private fun bridge() = TransitionBridge(
        ScreenMetrics(1080f, 2400f, 3f),
        clock = com.coloros16.liquidglass.engine.TransitionClock { fakeNow },
    )

    @Test
    fun firstCallStartsPlayback() {
        fakeNow = 1000L
        val b = bridge()
        assertTrue(b.ensurePlaying(TransitionEdge.LOCK_TO_HOME, 800L))
        assertTrue(b.clock.state().playing)
        assertEquals(TransitionEdge.LOCK_TO_HOME, b.clock.state().edge)
    }

    @Test
    fun secondCallWhilePlayingDoesNotRestart() {
        fakeNow = 1000L
        val b = bridge()
        assertTrue(b.ensurePlaying(TransitionEdge.LOCK_TO_HOME, 800L))
        fakeNow = 1400L; b.advance()
        val mid = b.clock.state().t
        assertFalse(b.ensurePlaying(TransitionEdge.LOCK_TO_HOME, 800L))
        assertEquals(mid, b.clock.state().t, 0.0001f)
    }

    @Test
    fun systemPumpOwnershipIsNotStolen() {
        fakeNow = 1000L
        val b = bridge()
        b.onSystemProgress(TransitionEdge.AOD_TO_LOCK, 0.2f)
        b.onSystemProgress(TransitionEdge.AOD_TO_LOCK, 0.4f)
        assertFalse(b.ensurePlaying(TransitionEdge.AOD_TO_LOCK, 600L))
        assertEquals(ClockSource.SYSTEM_PUMP, b.clock.state().source)
        assertEquals(0.4f, b.clock.state().t, 0.0001f)
    }

    @Test
    fun systemPumpOnOtherEdgeAllowsSelfTimed() {
        fakeNow = 1000L
        val b = bridge()
        b.onSystemProgress(TransitionEdge.AOD_TO_LOCK, 0.4f)
        assertTrue(b.ensurePlaying(TransitionEdge.LOCK_TO_HOME, 800L))
        assertEquals(TransitionEdge.LOCK_TO_HOME, b.clock.state().edge)
    }

    @Test
    fun finishedEdgeDoesNotReplay() {
        fakeNow = 1000L
        val b = bridge()
        b.ensurePlaying(TransitionEdge.LOCK_TO_HOME, 800L)
        fakeNow = 2000L; b.advance()
        assertFalse(b.clock.state().playing)
        assertEquals(1f, b.clock.state().t, 0.0001f)
        assertFalse(b.ensurePlaying(TransitionEdge.LOCK_TO_HOME, 800L))
    }

    @Test
    fun oppositeEdgeStartsFresh() {
        fakeNow = 1000L
        val b = bridge()
        b.ensurePlaying(TransitionEdge.LOCK_TO_HOME, 800L)
        fakeNow = 2000L; b.advance()
        assertTrue(b.ensurePlaying(TransitionEdge.HOME_TO_LOCK, 600L))
        assertEquals(TransitionEdge.HOME_TO_LOCK, b.clock.state().edge)
        assertEquals(0f, b.clock.state().t, 0.0001f)
    }

    @Test
    fun advanceReachesEndAndStops() {
        fakeNow = 1000L
        val b = bridge()
        b.ensurePlaying(TransitionEdge.LOCK_TO_HOME, 800L)
        fakeNow = 1400L
        assertTrue(b.advance())
        assertEquals(0.5f, b.clock.state().t, 0.001f)
        fakeNow = 1800L
        assertFalse(b.advance())
        assertEquals(1f, b.clock.state().t, 0.0001f)
    }

    @Test
    fun evaluateProducesActiveParamsWhilePlaying() {
        fakeNow = 1000L
        val b = bridge()
        b.setCapabilities(
            com.coloros16.liquidglass.engine.StyleCapabilities(mask = true, crossfade = true),
            com.coloros16.liquidglass.engine.StyleCapabilities(mask = true, crossfade = true),
        )
        b.ensurePlaying(TransitionEdge.LOCK_TO_HOME, 800L)
        fakeNow = 1400L; b.advance()
        val p = b.evaluateNow()
        assertTrue(p.active)
        assertEquals(TransitionEdge.LOCK_TO_HOME, p.edge)
        assertEquals(0.5f, p.t, 0.001f)
    }

    @Test
    fun systemPumpMidwayBlocksRestartOnNonSystemDrivenEdge() {
        fakeNow = 1000L
        val b = bridge()
        b.onSystemProgress(TransitionEdge.LOCK_TO_HOME, 0.0f)
        b.onSystemProgress(TransitionEdge.LOCK_TO_HOME, 0.54f)
        assertFalse("系统已喂到 0.54，不得从 0 重播", b.ensurePlaying(TransitionEdge.LOCK_TO_HOME, 3840L))
        assertEquals(0.54f, b.clock.state().t, 0.0001f)
        assertEquals(ClockSource.SYSTEM_PUMP, b.clock.state().source)
    }

    @Test
    fun systemPumpEndpointStillAllowsSelfTimed() {
        fakeNow = 1000L
        val b = bridge()
        b.onSystemProgress(TransitionEdge.LOCK_TO_HOME, 1.0f)
        assertTrue("端点直跳（0→1）仍要自播，保住无进度边的动画", b.ensurePlaying(TransitionEdge.LOCK_TO_HOME, 800L))
        assertEquals(0f, b.clock.state().t, 0.0001f)
    }

    /** 灭屏途中反向唤醒：系统从半程带到端点后，状态回调不得再从 0 重演一遍。 */
    @Test
    fun systemPumpMidThenTerminalDoesNotReplay() {
        fakeNow = 1000L
        val b = bridge()
        b.onSystemProgress(TransitionEdge.AOD_TO_LOCK, 0.783f)
        b.onSystemProgress(TransitionEdge.AOD_TO_LOCK, 1.0f)
        assertFalse(
            "系统已把这条息屏边从半程带到端点，不得从头重播",
            b.ensurePlaying(TransitionEdge.AOD_TO_LOCK, 600L),
        )
        assertEquals(1f, b.clock.state().t, 0.0001f)
    }

    /** 阳性对照：只宣告端点、从没给过中间态时，息屏边仍要自播（否则整段动画丢失）。 */
    @Test
    fun systemPumpAodEndpointOnlyStillSelfTimes() {
        fakeNow = 1000L
        val b = bridge()
        b.onSystemProgress(TransitionEdge.AOD_TO_LOCK, 1.0f)
        assertTrue(b.ensurePlaying(TransitionEdge.AOD_TO_LOCK, 600L))
        assertEquals(0f, b.clock.state().t, 0.0001f)
    }

    /** 阳性对照：系统先写 t=0 开新一轮，之前跑完的同一端点不得挡住自播。 */
    @Test
    fun newRunAfterCompletionSelfTimesAgain() {
        fakeNow = 1000L
        val b = bridge()
        b.onSystemProgress(TransitionEdge.AOD_TO_LOCK, 0.5f)
        b.onSystemProgress(TransitionEdge.AOD_TO_LOCK, 1.0f)
        assertFalse(b.ensurePlaying(TransitionEdge.AOD_TO_LOCK, 600L))
        b.onSystemProgress(TransitionEdge.AOD_TO_LOCK, 0f)
        fakeNow = 2000L
        assertTrue("新一轮先写 t=0，必须照常起播", b.ensurePlaying(TransitionEdge.AOD_TO_LOCK, 600L))
        assertEquals(0f, b.clock.state().t, 0.0001f)
    }

    @Test
    fun systemPumpAtZeroStillAllowsSelfTimed() {
        fakeNow = 1000L
        val b = bridge()
        b.onSystemProgress(TransitionEdge.LOCK_TO_HOME, 0.0f)
        assertTrue("只宣告 t=0 还没推进，自播必须照起", b.ensurePlaying(TransitionEdge.LOCK_TO_HOME, 800L))
    }

    @Test
    fun endpointJumpNeverPublishesDestinationBeforeSelfTiming() {
        for (edge in TransitionEdge.values()) {
            fakeNow = 0L
            val b = bridge()
            val values = mutableListOf<Float>()
            b.clock.subscribe { _, _, progress, _, _ -> values.add(progress) }
            b.onSystemProgress(edge, 0f)
            assertTrue(b.onSystemProgress(edge, 1f))
            assertEquals(0f, b.evaluateNow().t, 0f)
            assertTrue(b.ensurePlaying(edge, 1000L))
            fakeNow = 400L
            assertTrue(b.advance())
            assertFalse(b.onSystemProgress(edge, 1f))
            assertTrue(values.all { it < 1f })
            assertTrue(b.clock.state().t > 0f)
            fakeNow = 1400L
            assertFalse(b.advance())
            assertEquals(1f, b.clock.state().t, 0f)
            assertFalse(b.onSystemProgress(edge, 0.98f))
            assertFalse(b.ensurePlaying(edge, 1000L))
            assertEquals(1f, b.clock.state().t, 0f)
        }
    }

    @Test
    fun stallResumesEveryUnfinishedPositionAndSettlesOnce() {
        for (edge in TransitionEdge.values()) {
            for (step in 0..99) {
                fakeNow = 0L
                val b = bridge()
                val progress = step / 100f
                b.onSystemProgress(edge, 0f)
                b.onSystemProgress(edge, progress)
                fakeNow = 79L
                assertFalse(b.clock.pumpStalled())
                fakeNow = 80L
                assertTrue(b.clock.pumpStalled())
                assertTrue(b.ensurePlaying(edge, 1000L))
                assertEquals(progress, b.clock.state().t, 0f)
                fakeNow = 1080L
                assertFalse(b.advance())
                assertEquals(1f, b.clock.state().t, 0f)
                assertFalse(b.clock.pumpStalled())
                assertFalse(b.ensurePlaying(edge, 1000L))
            }
        }
    }

    @Test
    fun staleTailDoesNotRewindRecoveryAndReverseCanInterrupt() {
        val b = bridge()
        val edge = TransitionEdge.AOD_TO_HOME
        b.onSystemProgress(edge, 0f)
        b.onSystemProgress(edge, 0.95f)
        fakeNow += 80L
        assertTrue(b.ensurePlaying(edge, 1000L))
        fakeNow += 25L
        assertTrue(b.advance())
        b.onSystemProgress(edge, 0.96f)
        assertEquals(0.975f, b.clock.state().t, 0.0001f)
        b.onSystemProgress(TransitionEdge.HOME_TO_AOD, 0.03f)
        assertEquals(TransitionEdge.HOME_TO_AOD, b.clock.state().edge)
        assertEquals(0.03f, b.clock.state().t, 0f)
        assertEquals(ClockSource.SYSTEM_PUMP, b.clock.state().source)
    }

    @Test
    fun canceledPumpCannotResumeLater() {
        val b = bridge()
        b.onSystemProgress(TransitionEdge.AOD_TO_HOME, 0.998f)
        b.clock.reset()
        fakeNow += 1000L
        assertFalse(b.clock.pumpStalled())
        assertFalse(b.advance())
        assertFalse(b.evaluateNow().active)
        assertTrue(b.onSystemProgress(TransitionEdge.AOD_TO_HOME, 1f))
        assertEquals(0f, b.clock.state().t, 0f)
    }
}
