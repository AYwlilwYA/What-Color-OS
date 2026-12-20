package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.LauncherIconMotion
import com.coloros16.liquidglass.engine.LauncherIconMotion.Body
import com.coloros16.liquidglass.engine.LauncherIconMotion.Gravity
import com.coloros16.liquidglass.engine.LauncherIconMotion.Shake
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconMotionTest {
    @Test fun rebindCanUseActualPageSpacingBeforeLauncherPublishesScrollOffsets() {
        val span = LauncherIconMotion.PageSpan()
        val laidOut = listOf(68, 1204, 2340)
        assertTrue(span.locate(1704, 3, { 0 }, { laidOut[it] }))
        assertTrue(span.fromLayout)
        assertEquals(1, span.left)
        assertEquals(2, span.right)
        assertEquals(1136, span.lo)
        assertEquals(2272, span.hi)
        assertFalse(span.locate(1136, 3, { 0 }, { laidOut[it] }))
        assertFalse(span.locate(600, 3, { 0 }, { null }))
        assertFalse(span.locate(100, 1, { 0 }, { laidOut[it] }))
    }

    @Test fun preferRealAnchorsAndRestoreAtBoundariesEvenWithReversedPageOrder() {
        val span = LauncherIconMotion.PageSpan()
        val real = listOf(2076, 1038, 0)
        fun resolve(x: Int) = span.locate(x, real.size, { real[it] }, { error("不应读取布局") })
        assertTrue(resolve(400))
        assertFalse(span.fromLayout)
        assertEquals(2, span.left)
        assertEquals(1, span.right)
        assertEquals(0, span.lo)
        assertEquals(1038, span.hi)
        for (x in listOf(-30, 0, 1038, 2076, 2222)) assertFalse(resolve(x))
    }

    @Test fun launcherBindsAfterModelLoadAndReleasesResourcesOnExit() {
        val code = File("src/main/kotlin/com/coloros16/liquidglass/hook/LauncherIconMotionHook.kt").readText()
        assertFalse(code.contains("workspace.declaredMethods"))
        assertTrue(code.contains("""bind(activity, "finishBindingItems", "util.IntSet")"""))
        assertTrue(code.contains("""bind(activity, "onResume")"""))
        assertTrue(code.contains("""bind(activity, "onPause")"""))
        assertTrue(code.contains("""bind(workspace, "onAttachedToWindow")"""))
        assertTrue(code.contains("""bind(workspace, "onDetachedFromWindow")"""))
        assertTrue(code.contains("pendingView !== ticket"))
        assertTrue(code.contains("previous.ensureSensor()"))
        assertTrue(code.contains("addOnScrollChangedListener(this)"))
        assertTrue(code.contains("removeOnScrollChangedListener(this)"))
        assertTrue(code.contains("sensors?.unregisterListener(this)"))
        assertTrue(code.contains("handle.unhook()"))
    }

    @Test fun orbitRestoresPositionsAtPageAnchors() {
        for (t in listOf(-1f, 0f, 1f, Float.NaN)) {
            assertEquals(LauncherIconMotion.Offset(0f, 0f, 0f), LauncherIconMotion.orbit(42f, 30f, t, 400f, 108f, 0, 24))
        }
    }

    @Test fun bothPagesConvergeOnOneEvenRing() {
        for (leftCount in listOf(12, 17, 23)) {
            var previous: Pair<Float, Float>? = null
            for (index in 0 until 24) {
                val offset = if (index < leftCount) -0.5f else 0.5f
                val local = if (index < leftCount) index else index - leftCount
                val x = 80f * (local % 4) - 120f
                val y = 88f * (local / 4) - 220f
                val count = if (index < leftCount) leftCount else 24 - leftCount
                if (local == 0) previous = null
                val delta = LauncherIconMotion.orbit(x, y, offset, 400f, 108f, local, count)
                val px = x + offset * 400f + delta.x
                val py = y + delta.y
                assertEquals(108f, kotlin.math.hypot(px, py), 0.001f)
                assertTrue(px * offset > 0f)
                val chord = (216 * kotlin.math.sin(Math.PI / (2 * count))).toFloat()
                previous?.let { assertEquals(chord, kotlin.math.hypot(px - it.first, py - it.second), 0.01f) }
                previous = px to py
                assertEquals(-360f * offset, delta.degrees, 0.001f)
                assertTrue(delta.scale < 1f)
            }
        }
    }

    @Test fun movingPageBoundaryLeavesBothArcsVisible() {
        for (i in 41..59) {
            val t = i / 100f
            val seam = (0.5f - t) * 400f
            for (offset in listOf(-t, 1f - t)) for (index in 0 until 18) {
                val d = LauncherIconMotion.orbit(40f, 0f, offset, 400f, 108f, index, 18)
                val x = 40f + offset * 400f + d.x
                assertTrue((x - seam) * offset > 0f)
                assertEquals(108f, kotlin.math.hypot(x, d.y), 0.001f)
            }
        }
    }

    @Test fun normalWalkingSingleBumpAndSameDirectionDoNotStartGravity() {
        val s = Shake()
        repeat(100) { assertFalse(s.sample(it * 80L, if (it % 2 == 0) 4f else -4f, 3f, 0f)) }
        repeat(10) { assertFalse(s.sample(8200L + it * 100L, 23f, 0f, 0f)) }
        assertFalse(s.sample(9800L, -23f, 0f, 0f))
        assertFalse(s.sample(10300L, 23f, 0f, 0f))
    }

    @Test fun threeStrongReversingImpulsesFireOnce() {
        val s = Shake()
        assertFalse(s.sample(0L, 0f, 1f, 19f))
        assertFalse(s.sample(110L, 0f, 0f, -21f))
        assertTrue(s.sample(230L, 0f, 0f, 18f))
        assertFalse(s.sample(320L, 0f, 0f, -21f))
        assertFalse(s.sample(440L, 0f, 0f, 19f))
        assertFalse(s.sample(550L, 0f, 0f, -21f))
    }

    @Test fun collisionStacksIconsAndStopsFrames() {
        val top = Body(60f, 30f, 20f, 20f)
        val bottom = Body(60f, 110f, 20f, 20f)
        val world = Gravity(120f, 250f, listOf(top, bottom))
        repeat(360) { world.advance(1f / 60f) }
        assertFalse(world.advance(1f / 60f))
        assertEquals(230f, bottom.y, 0.5f)
        assertEquals(190f, top.y, 0.5f)
        assertEquals(30f, top.originY, 0f)
    }

    @Test fun tiltWakesSleepingBodiesAndBoundsLargeTimeSteps() {
        val b = Body(45f, 30f, 10f, 10f)
        val world = Gravity(120f, 180f, listOf(b))
        repeat(360) { world.advance(1f / 60f) }
        assertFalse(world.tilt(0.01f, 0.99f))
        assertTrue(world.tilt(1f, 0f))
        assertTrue(world.advance(5f))
        assertTrue(b.x in 45f..70f)
        repeat(360) { world.advance(1f / 60f) }
        assertEquals(110f, b.x, 1f)
        assertTrue(world.tilt(0f, -1f))
        repeat(360) { world.advance(1f / 60f) }
        assertEquals(10f, b.y, 1f)
    }

    @Test fun diagonalShakeSurvivesFilteringAndSmallAxisChanges() {
        val detector = Shake()
        assertFalse(detector.sample(1000, 11.2f, 1f, 2f))
        assertTrue(detector.accepted)
        assertFalse(detector.sample(1020, -12f, 1f, 0f))
        assertFalse(detector.accepted)
        assertFalse(detector.sample(1180, -8f, 8f, -2f))
        assertTrue(detector.sample(1340, 10f, 1f, 5f))
        assertFalse(detector.sample(1450, -13f, 1f, 0f))
    }

    @Test fun gravityAndBriefOrientationChangesCannotTriggerAlone() {
        val detector = Shake()
        repeat(15) { i ->
            assertFalse(detector.sample(100L * i, 0f, if (i % 2 == 0) 9.81f else -9.81f, 0f))
        }
        assertFalse(detector.sample(1800L, 12f, 0f, 0f))
        assertFalse(detector.sample(2000L, 0f, 12f, 0f))
        assertFalse(detector.sample(2200L, 0f, 0f, 12f))
    }
}
