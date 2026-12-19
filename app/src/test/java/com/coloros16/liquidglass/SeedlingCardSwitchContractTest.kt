package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 换卡过渡契约：横滑/点副岛/点堆叠三路都触发过渡，旧卡淡出且不抢命中区。 */
class SeedlingCardSwitchContractTest {

    private val src: String by lazy {
        File("src/main/kotlin/com/coloros16/liquidglass/hook/SeedlingIslandWindow.kt")
            .readText()
            .replace("\r\n", "\n")
    }

    @Test
    fun motionGoesInOneDirectionBetweenExactEndpoints() {
        for (dir in listOf(-1, 1)) {
            val frames = (0L..SeedlingCardSwitch.DURATION_MS).map { SeedlingCardSwitch.sample(it, 400f, dir) }
            assertEquals(0f, frames.first().outgoingX, 0f)
            assertEquals(0f, frames.last().incomingX, 0f)
            assertEquals(0f, frames.first().incomingAlpha, 0f)
            assertEquals(1f, frames.last().incomingAlpha, 0f)
            assertTrue(frames.zipWithNext().all { (a, b) ->
                (b.outgoingX - a.outgoingX) * dir <= 0 && (b.incomingX - a.incomingX) * dir <= 0 &&
                    b.incomingAlpha >= a.incomingAlpha
            })
        }
    }

    @Test
    fun interruptedReversePreservesOffsetsAndAlpha() {
        val a = SeedlingActivity("a", "demo", SeedlingKind.MEDIA)
        val b = a.copy(id = "b")
        for (elapsed in listOf(0L, 30L, 130L, 228L)) {
            for (dir in listOf(-1, 1)) {
                val now = 1000L + elapsed
                val old = SeedlingCardSwitch.sample(elapsed, 400f, dir)
                val start = SeedlingCardSwitch.retarget(a, b, a.id, 1000L, dir, now, -dir)
                val next = SeedlingCardSwitch.sample(now - start.atMs, 400f, start.direction)
                assertEquals(b, start.outgoing)
                assertEquals(old.outgoingX, next.incomingX, 0.0001f)
                assertEquals(old.incomingX, next.outgoingX, 0.0001f)
                assertEquals(1f - old.incomingAlpha, next.incomingAlpha, 0.00001f)
            }
        }
    }

    @Test
    fun rapidThirdCardKeepsDominantOutgoing() {
        val a = SeedlingActivity("a", "demo", SeedlingKind.MEDIA)
        val b = a.copy(id = "b")
        val early = SeedlingCardSwitch.retarget(a, b, "c", 1000L, 1, 1050L, 1)
        assertEquals(a, early.outgoing)
        assertEquals(1000L, early.atMs)
        val late = SeedlingCardSwitch.retarget(a, b, "c", 1000L, 1, 1280L, 1)
        assertEquals(b, late.outgoing)
        assertEquals(1280L, late.atMs)
    }

    @Test
    fun statusTapTargetsExpandableSiblingOnly() {
        val charging = SeedlingActivity("charging", SeedlingStatusPolicy.SOURCE, SeedlingKind.STATUS, expandable = false)
        val media = SeedlingActivity("media", "demo", SeedlingKind.MEDIA, expandable = true)
        val pool = listOf(charging, charging.copy(id = "headset"), media)
        assertEquals(media, SeedlingCardModePolicy.groupTarget(charging, pool))
        assertEquals(null, SeedlingCardModePolicy.groupTarget(charging, pool.take(2)))
        assertEquals(null, SeedlingCardModePolicy.groupTarget(charging.copy(source = "other"), pool))
        assertEquals(null, SeedlingCardModePolicy.groupTarget(media, pool))
    }

    @Test
    fun expandedMultiCardSwipesNeverDismiss() {
        fun swipe(dx: Float, vx: Float, multi: Boolean) =
            SeedlingGesturePolicy.classify(dx, 2f, vx, 0f, 8, 2f, true, multi)
        assertEquals(SeedlingGesturePolicy.Gesture.CARD_CYCLE_LEFT, swipe(-90f, -660f, true))
        assertEquals(SeedlingGesturePolicy.Gesture.CARD_CYCLE_RIGHT, swipe(90f, 0f, true))
        assertEquals(SeedlingGesturePolicy.Gesture.REBOUND, swipe(90f, 660f, false))
        assertEquals(SeedlingGesturePolicy.Gesture.CARD_COLLAPSE,
            SeedlingGesturePolicy.classify(0f, -90f, 0f, 0f, 8, 2f, true, true))
        assertTrue(src.contains("hasSatellites = hadMultipleOnDown || stackCandidates.size > 1"))
        assertTrue(src.contains("SeedlingCardModePolicy.groupTarget(current, stackCandidates)"))
        assertTrue(src.contains("SeedlingCardSwitch.retarget("))
    }

    @Test
    fun swipeNeverHidesAndLongPressExpandsWithoutOpeningTheSource() {
        val touch = src.substringAfter("override fun onTouchEvent(event: MotionEvent)").substringBefore("override fun onDetachedFromWindow()")
        val hold = src.substringAfter("private val longPressRunnable = Runnable {").substringBefore("private fun canDismiss()")
        assertTrue(touch.contains("SeedlingGesturePolicy.Gesture.REBOUND"))
        assertTrue(!touch.contains("dismissIsland()") && !touch.contains("scheduler.hide("))
        assertTrue(hold.contains("toggleMorph()") && hold.contains("it.expandable"))
        assertTrue(!hold.contains("openSourceForActivity"))
        assertTrue(hold.contains("isKeyguardLockedForIsland()") && hold.contains("movedBeyondSlop"))
        assertTrue(touch.contains("mainHandler.removeCallbacks(longPressRunnable)"))
        assertTrue(touch.contains("if (longPressFired) return true"))
        assertTrue(src.contains("AccessibilityNodeInfo.ACTION_DISMISS"))
    }

    @Test
    fun rightSwipesCycleAllCapsulesWithoutHidingAny() {
        val scheduler = SeedlingScheduler()
        for (id in listOf("a", "b", "c", "d")) scheduler.upsert(SeedlingActivity(id, id, SeedlingKind.MEDIA))
        val ids = (0..4).map {
            val layout = scheduler.layout(0L)
            val cards = listOfNotNull(layout.main, layout.left, layout.right) + layout.queued
            scheduler.compactSelectedId = SeedlingCardModePolicy.cycleExpanded(
                SeedlingCardModePolicy.Mode.APPLE, cards, cards.first().id, -1,
            )
            cards.first().id
        }
        assertEquals(listOf("a", "d", "c", "b", "a"), ids)
        assertEquals(0, scheduler.hiddenCount())
    }

    @Test
    fun repeatedSwipesReachEveryCard() {
        val scheduler = SeedlingScheduler()
        for (id in listOf("a", "b", "c", "d")) scheduler.upsert(SeedlingActivity(id, id, SeedlingKind.MEDIA))
        val ids = (0..4).map {
            val layout = scheduler.layout(0L)
            val cards = listOfNotNull(layout.main, layout.left, layout.right) + layout.queued
            scheduler.expandedId = SeedlingCardModePolicy.cycleExpanded(
                SeedlingCardModePolicy.Mode.APPLE, cards, cards.first().id, 1,
            )
            cards.first().id
        }
        assertEquals(listOf("a", "b", "c", "d", "a"), ids)
    }

    @Test
    fun demoRespectsScreenAndMasterWithoutEnablingRealMessages() {
        fun show(demo: Boolean, aod: Boolean, enabled: Boolean) = SeedlingKindPolicy.shouldShow(
            SeedlingKind.MESSAGE, SeedlingKindSwitches(), SeedlingDisplayRules(),
            SeedlingSceneState(onAod = aod), masterEnabled = enabled, demo = demo,
        )
        assertTrue(show(true, false, true))
        assertTrue(!show(false, false, true))
        assertTrue(!show(true, true, true))
        assertTrue(!show(true, false, false))
        assertTrue(src.contains("SeedlingOpenSourcePolicy.tapAction(current.kind, current.expandable"))
        assertTrue(src.contains("SeedlingOpenSourcePolicy.fallbackExpandOnOpenFail(current.expandable)"))
    }

    @Test
    fun slowSwipeOnlyCyclesMultipleCards() {
        fun classify(multiple: Boolean) = SeedlingGesturePolicy.classify(-90f, 0f, 0f, 0f, 8, 2f, false, multiple)
        assertEquals(SeedlingGesturePolicy.Gesture.ROTATE_SATELLITE_LEFT, classify(true))
        assertEquals(SeedlingGesturePolicy.Gesture.REBOUND, classify(false))
    }

    @Test
    fun outgoingCardDoesNotOwnHits() {
        val slice = src.substringAfter("private fun drawSlice(").substringBefore("private fun drawContent(")
        assertTrue(slice.contains("recordHits = false"))
        assertTrue(src.contains("val keep = if (recordHits && morphU >= .999f) -1 else actionRects.size"))
        val drop = src.substringAfter("if (keep >= 0)").substringBefore("private fun drawCapsuleContent(")
        assertTrue(drop.contains("seekBarRect.setEmpty()"))
        assertTrue(src.contains("while (actionRects.size > keep) actionRects.removeAt(actionRects.size - 1)"))
    }

    @Test
    fun threeEntryPointsBeginSwitch() {
        assertTrue("横滑换卡", src.contains("islandView?.beginCardSwitch(prevAct, dir)"))
        assertTrue("点副岛按相对位置定向", src.contains("islandView?.beginCardSwitch(previous, direction ?: if (nextIndex >= prevIndex) 1 else -1)"))
        assertTrue("点堆叠卡", src.contains("islandView?.beginCardSwitch(prevAct, 1)"))
    }
}
