package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SeedlingActivity
import com.coloros16.liquidglass.engine.SeedlingCardSwitch
import com.coloros16.liquidglass.engine.SeedlingIslandMotion
import com.coloros16.liquidglass.engine.SeedlingKind
import com.coloros16.liquidglass.engine.SeedlingRectSpring
import com.coloros16.liquidglass.engine.SeedlingTakeoverMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeedlingIslandMotionTest {
    @Test fun morphHasNoEmptyFrameInEitherDirection() {
        for (i in 0..1000) {
            val u = i / 1000f
            val alpha = SeedlingTakeoverMotion.contentAlpha(u)
            assertEquals(1f, alpha.card + alpha.capsule, .00001f)
            assertTrue(maxOf(alpha.card, alpha.capsule) >= .5f)
        }
        assertEquals(0f, SeedlingIslandMotion.stackAlpha(.5f), 0f)
        assertEquals(1f, SeedlingIslandMotion.stackAlpha(1f), 0f)
        assertEquals(1f, SeedlingIslandMotion.glyphScale(1f), .00001f)
        assertEquals(0f, SeedlingIslandMotion.glyphShift(1f, 600f, true), .00001f)
    }

    @Test fun retractDoesNotFlattenAndReversalKeepsAllChannels() {
        for (fps in listOf(30, 60, 90, 120)) {
            val spring = SeedlingRectSpring(20f, 140f, 1000f, 720f,
                dampingRatio = SeedlingIslandMotion.damping(.42f, shrinking = true))
            spring.setTarget(490f, 16f, 100f, 68f)
            repeat(fps / 8) { spring.advance(1f / fps) }
            val channels = listOf(spring.x, spring.y, spring.w, spring.h)
            val before = channels.map { it.value to it.velocity }
            spring.setTarget(20f, 140f, 1000f, 720f)
            assertEquals(before, channels.map { it.value to it.velocity })
            repeat(fps) { spring.advance(1f / fps) }
            spring.setTarget(490f, 16f, 100f, 68f)
            repeat(fps) {
                spring.advance(1f / fps)
                assertTrue(spring.w.value > 95f && spring.h.value > 63f)
            }
            assertTrue(channels.all { it.settled })
        }
    }

    @Test fun reappearingDuringExitDoesNotResetToCutout() {
        assertTrue(SeedlingIslandMotion.restartAtCutout(false, 1f))
        assertTrue(SeedlingIslandMotion.restartAtCutout(true, 0f))
        assertFalse(SeedlingIslandMotion.restartAtCutout(true, .015f))
        assertFalse(SeedlingIslandMotion.restartAtCutout(true, .94f))
    }

    @Test fun thirdCardRetainsBothPositionsAndWeights() {
        val a = SeedlingActivity("a", "demo", SeedlingKind.MEDIA)
        val b = a.copy(id = "b")
        val c = a.copy(id = "c")
        for (dir in listOf(-1, 1)) {
            val seed = SeedlingIslandMotion.capture(a, b, emptyList(), 100L, dir)
            val first = SeedlingIslandMotion.mixed(seed, c, SeedlingCardSwitch.sample(0, 1f, -dir))
            for (old in seed) assertEquals(old, first.single { it.activity.id == old.activity.id })
            val next = SeedlingIslandMotion.capture(b, c, seed, 75, -dir)
            val reversed = SeedlingIslandMotion.mixed(next, a, SeedlingCardSwitch.sample(0, 1f, dir))
            assertEquals(3, reversed.size)
            assertEquals(1f, reversed.sumOf { it.alpha.toDouble() }.toFloat(), .00001f)
            val settled = SeedlingIslandMotion.mixed(next, a,
                SeedlingCardSwitch.sample(SeedlingCardSwitch.DURATION_MS, 1f, dir))
            val visible = settled.single { it.alpha > .001f }
            assertEquals("a", visible.activity.id)
            assertEquals(1f, visible.alpha, .00001f)
            assertEquals(0f, visible.offset, .00001f)
        }
    }
}
