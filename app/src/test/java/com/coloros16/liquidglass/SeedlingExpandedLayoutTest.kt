package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SeedlingAction
import com.coloros16.liquidglass.engine.SeedlingActivity
import com.coloros16.liquidglass.engine.SeedlingExpanded
import com.coloros16.liquidglass.engine.SeedlingExpandedLayout
import com.coloros16.liquidglass.engine.SeedlingKind
import com.coloros16.liquidglass.engine.SeedlingLayoutParams
import com.coloros16.liquidglass.engine.SeedlingNativeOwnership
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeedlingExpandedLayoutTest {
    private val params = SeedlingLayoutParams()
    private val title = SeedlingExpanded(title = "订单进度", subtitle = "正在配送")
    private val entry = SeedlingActivity("seedling:1", "service", SeedlingKind.LIVE_UPDATE, expanded = title)

    @Test fun interactiveHandoffIsScopedToTheCurrentActivity() {
        val owner = SeedlingNativeOwnership()
        val other = entry.copy(id = "seedling:2")
        owner.update(entry.id, "delivery", "", nativePanel = true)
        assertTrue(owner.useNative(entry))
        assertFalse(owner.useNative(other))
        assertFalse(owner.useNative(null))
        owner.update(entry.id, "delivery", "", nativePanel = false)
        assertFalse(owner.useNative(entry))
        owner.update(entry.id, "delivery", "", nativePanel = true)
        owner.remove(entry.id)
        assertFalse(owner.useNative(entry))
        owner.update(entry.id, "delivery", "", nativePanel = true)
        owner.clear()
        assertFalse(owner.useNative(entry))
    }

    @Test fun explicitNativePanelOrProviderBackedActionsNeedTheirOwnView() {
        assertTrue(SeedlingNativeOwnership.needsPanel(true, false, false, false, false))
        assertTrue(SeedlingNativeOwnership.needsPanel(false, false, false, true, false))
        assertTrue(SeedlingNativeOwnership.needsPanel(false, true, false, false, true))
        assertTrue(SeedlingNativeOwnership.needsPanel(false, true, true, false, false))
        assertFalse(SeedlingNativeOwnership.needsPanel(false, true, false, false, false))
        assertFalse(SeedlingNativeOwnership.needsPanel(false, false, true, false, true))
    }

    @Test fun rowsLeaveRoomForTextAndProgress() {
        val actions = List(4) { SeedlingAction("button$it", "操作 $it", "INFO") }
        val item = entry.copy(expanded = title.copy(actions = actions, progressFraction = .5f, body = "配送员已到达小区"))
        val plan = SeedlingExpandedLayout.plan(item, params, 328f)
        assertEquals(2, plan.rows)
        assertEquals(3, plan.columns)
        assertEquals(3, plan.details)
        assertTrue(plan.track)
        assertEquals(20f, plan.footer - plan.controls, .001f)
        assertTrue(plan.height - plan.footer >= 100f)
        val narrow = SeedlingExpandedLayout.plan(item, params, 220f)
        assertEquals(2, narrow.columns)
        assertTrue(narrow.height >= plan.height)
    }

    @Test fun shortActionsStayInlineUntilTheyWouldDisplaceTheTimer() {
        val actions = listOf(SeedlingAction("pause", "暂停", "PAUSE"), SeedlingAction("stop", "结束", "STOP"))
        val timer = entry.copy(kind = SeedlingKind.TIMER, expanded = title.copy(actions = actions))
        assertEquals(0, SeedlingExpandedLayout.plan(timer, params, 360f).rows)
        assertEquals(1, SeedlingExpandedLayout.plan(timer, params, 240f).rows)
        assertEquals(88f, SeedlingExpandedLayout.plan(entry, params, 320f).height, .001f)
    }

    @Test fun mediaControlsAndSeekStayBelowTheCover() {
        val media = entry.copy(kind = SeedlingKind.MEDIA,
            expanded = title.copy(durationMs = 120000, actions = List(5) { SeedlingAction("$it", "播放", "PLAY") }))
        val plan = SeedlingExpandedLayout.plan(media, params, 320f)
        assertEquals(1, plan.rows)
        val bottom = SeedlingExpandedLayout.MEDIA_TRACK_BOTTOM
        assertTrue(plan.height - bottom - 10f > 2f * params.mediaCoverDp + 12f)
        assertTrue(bottom - 10f > plan.controls)
        val live = media.copy(expanded = media.expanded.copy(durationMs = 0))
        assertEquals(params.cardHeightMediaDp, SeedlingExpandedLayout.plan(live, params, 320f).height, .001f)
    }

    @Test fun expandedTextDeduplicatesAndNeverAddsPrivateBodyOnLockScreen() {
        val item = entry.copy(expanded = title.copy(body = "正在配送，预计五分钟后到达"))
        assertEquals(item.expanded.body, SeedlingExpandedLayout.detail(item, false))
        assertEquals(title.subtitle, SeedlingExpandedLayout.detail(item, true))
        assertEquals(title.subtitle, SeedlingExpandedLayout.detail(item.copy(kind = SeedlingKind.CODE), false))
        assertEquals("正在配送\n即将到达", SeedlingExpandedLayout.detail(
            item.copy(expanded = title.copy(body = "即将到达")), false))
    }
}
