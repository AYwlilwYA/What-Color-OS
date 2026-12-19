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
        assertEquals(SeedlingGesturePolicy.Gesture.NONE, classify(false))
    }

    @Test
    fun outgoingCardDoesNotOwnHits() {
        assertTrue(src.contains("val keep = if (recordHits) -1 else actionRects.size"))
        assertTrue(src.contains("while (actionRects.size > keep) actionRects.removeAt(actionRects.size - 1)"))
    }

    @Test
    fun threeEntryPointsBeginSwitch() {
        assertTrue("横滑换卡", src.contains("islandView?.beginCardSwitch(prevAct, dir)"))
        assertTrue("点副岛按相对位置定向", src.contains("islandView?.beginCardSwitch(previous, direction ?: if (nextIndex >= prevIndex) 1 else -1)"))
        assertTrue("点堆叠卡", src.contains("islandView?.beginCardSwitch(prevAct, 1)"))
    }
}
