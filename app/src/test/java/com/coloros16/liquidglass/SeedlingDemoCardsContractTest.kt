package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SeedlingDemoCards
import com.coloros16.liquidglass.engine.SeedlingTimerText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeedlingDemoCardsContractTest {
    @Test fun mediaControlsChangeOnlyDemoPlayback() {
        val track = requireNotNull(SeedlingDemoCards.create("media", 20_000L))
        val paused = requireNotNull(SeedlingDemoCards.act(track, "play_pause", 22_000L))
        assertFalse(paused.expanded.playing)
        assertEquals(39_000L, paused.expanded.positionMs)
        val next = requireNotNull(SeedlingDemoCards.act(paused, "next", 23_000L))
        assertNotEquals(paused.expanded.title, next.expanded.title)
        assertFalse(next.expanded.playing)
        assertEquals(105_000L, SeedlingDemoCards.seek(next, 0.5f, 24_000L).expanded.positionMs)
    }

    @Test fun stopwatchPauseResumeAndReset() {
        val timer = requireNotNull(SeedlingDemoCards.create("stopwatch", 20_000L))
        val paused = requireNotNull(SeedlingDemoCards.act(timer, "toggle_timer", 23_000L))
        assertEquals(SeedlingTimerText.Display("00:15", false), SeedlingTimerText.display(paused, 30_000L))
        val resumed = requireNotNull(SeedlingDemoCards.act(paused, "toggle_timer", 30_000L))
        assertEquals(SeedlingTimerText.Display("00:17", true), SeedlingTimerText.display(resumed, 32_000L))
        val reset = requireNotNull(SeedlingDemoCards.act(resumed, "reset", 32_000L))
        assertEquals(SeedlingTimerText.Display("00:00", false), SeedlingTimerText.display(reset, 35_000L))
    }

    @Test fun callControlsFollowCallState() {
        val ring = requireNotNull(SeedlingDemoCards.create("call", 20_000L))
        val connected = requireNotNull(SeedlingDemoCards.act(ring, "answer", 22_000L))
        assertEquals(listOf("speaker", "hangup"), connected.expanded.actions.map { it.id })
        assertNull(SeedlingDemoCards.act(connected, "hangup", 25_000L))
    }
}
