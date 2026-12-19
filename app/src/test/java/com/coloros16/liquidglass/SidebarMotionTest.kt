package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SidebarMotion
import com.coloros16.liquidglass.engine.SidebarMotion.Pose
import com.coloros16.liquidglass.engine.SidebarMotion.Transition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SidebarMotionTest {
    private fun frame(pose: Pose, left: Boolean) = SidebarMotion.frame(pose, left, 72, 342, 9)

    @Test fun mirrorsBothEdgesAndKeepsTheWindowWithinTheScreen() {
        for (i in 0..100) {
            val pose = Pose(i / 100f, i / 100f)
            val left = frame(pose, true)
            val right = frame(pose, false)
            assertEquals(left.width, right.width)
            assertEquals(left.inset, right.inset)
            assertEquals(left.railShift, -right.railShift, 0f)
            assertEquals(left.drawerShift, -right.drawerShift, 0f)
            assertTrue(left.width > 0 && left.width + 2 * left.inset <= 360)
            assertTrue(left.railShift <= 0f && right.railShift >= 0f)
            assertTrue(left.drawerAlpha in 0f..1f)
        }
        assertEquals(0f, frame(Pose(), false).alpha, 0f)
        assertEquals(72, frame(Pose(1f), true).width)
        assertEquals(342, frame(Pose(1f, 1f), false).width)
        assertEquals(1f, frame(Pose(1f, 1f), true).drawerAlpha, 0f)
    }

    @Test fun reversingAnInterruptedDrawerKeepsTheExactVisibleFrame() {
        val opening = Transition(Pose(1f), show = true, expanded = true)
        val before = opening.at(.35f)
        val closing = Transition(before, show = true, expanded = false)
        assertEquals(before, closing.at(0f))
        val returning = closing.at(.46f)
        assertTrue(returning.drawer < before.drawer)
        val reopening = Transition(returning, show = true, expanded = true)
        assertEquals(frame(returning, false), frame(reopening.at(0f), false))
        assertTrue(reopening.durationMs < opening.durationMs)
        assertEquals(Pose(1f, 1f), reopening.at(1f))
        assertEquals(Pose(1f), closing.at(1f))
    }

    @Test fun exitDoesNotFlashTheCollapsedRailOrLeaveTheWindowVisible() {
        for (start in listOf(Pose(.24f), Pose(1f, .5f), Pose(1f, 1f))) {
            val exit = Transition(start, show = false, expanded = true)
            assertTrue(exit.durationMs in 1L..180L)
            var previous = frame(start, false)
            for (step in 0..100) {
                val pose = exit.at(step / 100f)
                val now = frame(pose, false)
                assertEquals(start.drawer, pose.drawer, 0f)
                assertTrue(now.alpha <= previous.alpha)
                assertTrue(now.width <= previous.width)
                previous = now
            }
            assertEquals(0f, previous.alpha, 0f)
        }
    }

    @Test fun quickTapWhileEnteringContinuesFromTheCurrentWidth() {
        val partial = Transition(Pose(), show = true, expanded = false).at(.22f)
        val opening = Transition(partial, show = true, expanded = true)
        var previous = frame(partial, true)
        for (step in 0..100) {
            val now = frame(opening.at(step / 100f), true)
            assertTrue(now.width >= previous.width)
            assertTrue(now.alpha >= previous.alpha)
            previous = now
        }
        assertEquals(Pose(1f, 1f), opening.end)
        assertEquals(0L, Transition(opening.end, true, true).durationMs)
    }
}
