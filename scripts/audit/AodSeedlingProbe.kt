package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.*
import org.junit.Assert.*
import org.junit.Test
import java.util.ArrayDeque

/** Opt-in diagnostics. No Android, wall time, sleeps, or live notifications. */
class AodSeedlingProbe {
    private val edges = TransitionEdge.values().filter { PumpSourcePolicy.systemDriven(it) }

    private fun bridge(now: () -> Long) =
        TransitionBridge(ScreenMetrics(1440f, 3168f, 3.5f), clock = TransitionClock(now))

    @Test fun livePumpAndTerminalMustNotRestart() {
        assertTrue(edges.isNotEmpty())
        for (edge in edges) {
            var now = 1000L
            val b = bridge { now }
            b.onSystemProgress(edge, 0f)
            for (p in listOf(.25f, .949f, .95f, .96f, .999f)) {
                now += 16
                b.onSystemProgress(edge, p)
                assertFalse("$edge @ $p", b.ensurePlaying(edge, 1000L))
                assertEquals(p, b.evaluateNow().t, .00001f)
            }
            b.onSystemProgress(edge, 1f)
            now += 3000
            assertFalse(b.ensurePlaying(edge, 1000L))
            assertEquals(1f, b.evaluateNow().t, 0f)
        }
    }

    @Test fun droppedTerminalMustSettleOnEverySystemEdge() {
        val points = ((1..99).map { it / 100f } + listOf(.949f, .999f)).sorted()
        val failures = mutableListOf<String>()
        assertTrue(edges.isNotEmpty())
        for (edge in edges) {
            for (p in points) {
                var now = 1000L
                val b = bridge { now }
                b.onSystemProgress(edge, 0f)
                now += 16
                b.onSystemProgress(edge, p)
                // No further host progress. Retry like a frame consumer for ~3.2 s.
                repeat(200) {
                    now += 16
                    if (b.clock.pumpStalled()) b.ensurePlaying(edge, 1000L)
                    b.advance()
                }
                val end = b.evaluateNow().t
                if (end != 1f || b.clock.state().playing) failures += "$edge $p->$end"
            }
        }
        println("AOD: ${edges.size * points.size} interruptions, ${failures.size} unfinished")
        assertTrue(failures.joinToString(), failures.isEmpty())
    }

    @Test fun scenePolicyRejectsMediaOnAod() {
        fun allowed(aod: Boolean) = SeedlingKindPolicy.shouldShow(
            SeedlingKind.MEDIA, SeedlingKindSwitches(), SeedlingDisplayRules(),
            SeedlingSceneState(onAod = aod)
        )
        assertTrue(allowed(false))
        assertFalse(allowed(true))
    }

    private fun withMediaAndMessage(message: SeedlingActivity) = SeedlingScheduler().apply {
        upsert(SeedlingActivity("music", "player", SeedlingKind.MEDIA))
        upsert(message)
    }

    private val message = SeedlingActivity("msg", "chat", SeedlingKind.MESSAGE,
        priority = SeedlingKind.MESSAGE_BURST_PRIORITY, updatedAtElapsedMs = 1000L)

    @Test fun hiddenAcrossBurstDeadlineNeedsFreshLayout() {
        val s = withMediaAndMessage(message.copy(demoteAfterMs = 6000L))
        val cached = s.layout(1000L).main
        assertEquals("msg", cached?.id)
        assertEquals(6020L, SeedlingExpiry.scheduleDelayMs(s.all(), 1000L))
        assertEquals("msg", s.layout(6999L).main?.id)
        assertEquals("music", s.layout(7000L).main?.id)
        assertNotEquals(cached?.id, s.layout(8000L).main?.id)
    }

    @Test fun explicitStaleDeadlineMustAffectRanking() {
        val s = withMediaAndMessage(message.copy(staleAtElapsedMs = 2000L))
        val wake = 1000L + requireNotNull(SeedlingExpiry.scheduleDelayMs(s.all(), 1000L))
        assertEquals(2020L, wake)
        assertEquals("msg", s.layout(1999L).main?.id)
        assertNull(SeedlingExpiry.nextDeadlineMs(s.all(), wake))
        assertEquals("music", s.layout(wake).main?.id)
    }

    // Model of two already queued status callbacks. This exercises the actual scheduler,
    // not Android's Looper. Both orderings are intentional, independent of hook revisions.
    @Test fun extraPostCanEraseReconnectedStatus() {
        fun replay(postRemoveAgain: Boolean): SeedlingActivity? {
            val s = SeedlingScheduler()
            val q = ArrayDeque<() -> Unit>()
            s.upsert(SeedlingStatusPolicy.chargingActivity(60, 1, 1000L))
            q.addLast {
                val remove = { s.remove(SeedlingStatusPolicy.CHARGING_ID) }
                if (postRemoveAgain) q.addLast(remove) else remove()
            }
            q.addLast { s.upsert(SeedlingStatusPolicy.chargingActivity(61, 1, 1020L)) }
            while (q.isNotEmpty()) q.removeFirst().invoke()
            return s.layout(1040L).main
        }
        assertEquals(1020L, replay(false)?.updatedAtElapsedMs)
        assertNull(replay(true))
    }
}
