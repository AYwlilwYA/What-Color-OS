package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.LockHeaderLayout
import com.coloros16.liquidglass.engine.PaintOccupancy
import com.coloros16.liquidglass.engine.PaintOccupancy.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockHeaderLayoutTest {
    private val row = listOf(Box(60f, 600f, 430f, 200f), Box(510f, 600f, 430f, 200f))

    @Test fun clockNeverDisappearsAboveACompactStack() {
        assertEquals(0.5f, LockHeaderLayout.clockScale(400f, 400f), 0f)
        assertEquals(1f, LockHeaderLayout.clockScale(200f, 800f), 0f)
        assertEquals(1f, LockHeaderLayout.clockScale(200f, 0f), 0f)
    }

    @Test fun unchangedGridReservesItsBottom() {
        val result = LockHeaderLayout.solve(row, 1000f, 2000f, 500f)
        assertEquals(600f, result.slots.first().box.top, 0.01f)
        assertEquals(822f, result.bottom, 0.01f)
        assertEquals(2, result.slots.size)
    }

    @Test fun tallClockDisplacesBothWidgetsAsOneRow() {
        val result = LockHeaderLayout.solve(row, 1000f, 2000f, 800f)
        assertEquals(822f, result.slots.first().box.top, 0.01f)
        assertEquals(result.slots.first().box.top, result.slots.last().box.top, 0.01f)
        assertFalse(PaintOccupancy.intersects(result.slots.first().box, result.slots.last().box))
        assertEquals(1044f, result.bottom, 0.01f)
    }

    @Test fun fallbackFitsNotificationSpaceWithoutOverwritingClock() {
        val compact = LockHeaderLayout.solve(row, 1000f, 2000f, 600f, 810f)
        assertEquals(2, compact.slots.size)
        assertTrue(compact.slots.all { it.box.top > 600f && it.box.bottom < 810f })
        assertTrue(compact.bottom <= 810f)
        val narrow = LockHeaderLayout.solve(row, 1000f, 2000f, 600f, 680f)
        assertTrue(narrow.slots.isEmpty())
        assertEquals(600f, narrow.bottom, 0f)
        assertEquals(2, LockHeaderLayout.solve(row, 1000f, 2000f, 600f).slots.size)
    }

    @Test fun duplicateAndMalformedWidgetsCannotClaimSpace() {
        val boxes = row + row + Box(0f, Float.NaN, 30f, 10f) + Box(-1f, 100f, 20f, 20f)
        assertEquals(listOf(0, 1), LockHeaderLayout.solve(boxes, 1000f, 2000f, 200f).slots.map { it.index })
        assertEquals(400f, LockHeaderLayout.solve(emptyList(), 1000f, 2000f, 400f).bottom, 0f)
    }

    @Test fun multirowStackLeavesRoomForNotifications() {
        val rows = row + listOf(Box(60f, 830f, 880f, 500f), Box(60f, 1360f, 430f, 240f))
        val layout = LockHeaderLayout.solve(rows, 1000f, 2000f, 650f)
        assertTrue(layout.bottom <= 1441f)
        assertTrue(layout.slots.all { it.box.top > 650f && it.box.bottom < layout.bottom })
        val slots = layout.slots
        for (i in slots.indices) for (j in 0 until i) {
            assertFalse(PaintOccupancy.intersects(slots[i].box, slots[j].box))
        }
    }

    @Test fun unlockClockGuardUsesOriginalWindowAndRestoresEvenAfterOverlayDetach() {
        val file = java.io.File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val sync = file.substringAfter("private fun syncLockClockHidden(").substringBefore("private fun ")
        assertTrue(sync.contains("host === overlayHost && overlayEdge == TransitionEdge.LOCK_TO_HOME"))
        assertTrue(sync.contains("layer.selfClockBound && layer.isAttachedToWindow && host.isShown"))
        assertTrue(sync.contains("shadeRootOrNull() as? ViewGroup"))
        assertTrue(sync.contains("!active || !allowHide -> guard?.stage ?: host"))
        val bind = file.substringAfter("private fun installLockClockGuard(").substringBefore("private fun ")
        assertTrue(bind.contains("lockClockGuards[layer]?.stage === it"))
        assertTrue(bind.contains("LockClockGuard(observer, listener, stage)"))
    }

    @Test fun unlockKeepsSourceClockUntilOverlayOwnsGuard() {
        val code = java.io.File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val migrate = code.substringAfter("private fun migrateToOverlayStage(").substringBefore("private var unlockHandoff")
        val mounted = migrate.indexOf("if (!mountOverlayStage(edge, ctx)) return false")
        assertTrue(mounted >= 0 && mounted < migrate.indexOf("disarmFrameLoop(layer)"))
        assertTrue(mounted < migrate.indexOf("onDetach(host)"))
        assertTrue(migrate.contains("it.second.selfClockBound && it.second.isAttachedToWindow"))
        val sync = code.substringAfter("private fun syncLockClockHidden(").substringBefore("private fun ")
        assertTrue(sync.indexOf("installLockClockGuard(layer, stage)") >= 0)
        assertTrue(sync.indexOf("onClockBound()") > sync.indexOf("installLockClockGuard(layer, stage)"))
        assertTrue(code.contains("if (mounted[host] === layer) layer.alpha = 0f"))
        assertTrue(code.contains("onDetach(host, transferClock = transfer)"))
        val detach = code.substringAfter("private fun onDetach(").substringBefore("layer.release()")
        assertTrue(detach.substringAfter("if (transferClock)").substringBefore("} else").contains("removeLockClockGuard(layer)"))
        assertTrue(detach.substringAfter("} else").contains("syncLockClockHidden(layer, active = false, forceRestore = true)"))
    }

    @Test fun unlockAbortsOnCancellationDetachOrTimeoutAndRejectsStaleCallbacks() {
        val code = java.io.File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val release = code.substringAfter("private fun releaseOverlayForEdge(").substringBefore("private fun releaseOverlayAfterClear(")
        val switch = release.substringAfter("StageOverlayReleasePolicy.Action.NOW ->").substringBefore("StageOverlayReleasePolicy.Action.AFTER_GRACE")
        assertTrue(switch.contains("unlockHandoff?.finish(\"edge-change\")"))
        assertFalse(release.substringBefore("StageOverlayReleasePolicy.Action.NOW ->").contains("unlockHandoff?.finish"))
        assertFalse(release.substringAfter("StageOverlayReleasePolicy.Action.AFTER_GRACE").contains("unlockHandoff?.finish"))
        assertTrue(release.contains("StageOverlayReleasePolicy.Action.AFTER_GRACE -> releaseOverlayAfterClear()"))
        assertTrue(code.contains("it.overlay === host }?.finish(\"overlay-detach\")"))
        assertTrue(code.contains("postDelayed(handoff, OVERLAY_CLEAR_GRACE_MS)"))
        assertTrue(code.contains("override fun run() = finish(\"timeout\")"))
        val finish = code.substringAfter("fun finish(reason: String)").substringBefore("private fun stageContext")
        assertTrue(finish.contains("if (unlockHandoff !== this) return"))
        assertTrue(finish.contains("mainHandler.removeCallbacks(this)"))
        assertTrue(finish.contains("reason == \"clock-bound\" && mounted[overlay] === target"))
        assertTrue(finish.contains("target.isAttachedToWindow && target.selfClockBound && lockClockGuards.containsKey(target)"))
    }
}
