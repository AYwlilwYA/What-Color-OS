package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SeedlingActivity
import com.coloros16.liquidglass.engine.SeedlingCapsuleStyle
import com.coloros16.liquidglass.engine.SeedlingCapsuleStyle.Icon
import com.coloros16.liquidglass.engine.SeedlingCapsuleStyle.Tail
import com.coloros16.liquidglass.engine.SeedlingCompact
import com.coloros16.liquidglass.engine.SeedlingCutoutGeometry.Hole
import com.coloros16.liquidglass.engine.SeedlingElement
import com.coloros16.liquidglass.engine.SeedlingExpanded
import com.coloros16.liquidglass.engine.SeedlingKind
import com.coloros16.liquidglass.engine.SeedlingLayoutParams
import com.coloros16.liquidglass.engine.SeedlingStatusPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeedlingCapsuleStyleTest {
    private val style = SeedlingCapsuleStyle
    private fun sample(label: String, kind: SeedlingKind = SeedlingKind.LIVE_UPDATE) =
        SeedlingActivity("seedling:example", "local.test", kind, compact = SeedlingCompact(label = label))

    @Test
    fun batteryUsesActualLevelAndPreservesChargeMode() {
        for (level in listOf(0, 45, 88, 100)) {
            val c = style.resolve(SeedlingStatusPolicy.chargingActivity(level, 2, 100L), 200L)
            assertEquals(Tail.BATTERY, c.tail)
            assertEquals(level / 100f, c.fraction, 0.0001f)
            assertEquals("$level%", c.right)
        }
        val rapid = style.resolve(sample("超级闪充 · 45%"), 0)
        assertEquals("超级闪充", rapid.left)
        assertEquals("45%", rapid.right)
        assertEquals(Tail.NONE, style.resolve(sample("充电中"), 0).tail)
    }

    @Test
    fun batteryReadsSplitFieldsAndAppliesChargingColors() {
        val titleOnly = sample("").copy(
            expanded = SeedlingExpanded(title = "超级闪充", subtitle = "40%", progressFraction = 0.17f),
        )
        val split = sample("").copy(compact = SeedlingCompact(
            leading = SeedlingElement.Text("闪充"), trailing = SeedlingElement.Text("45％"),
            leftColorArgb = 123, rightColorArgb = 456, progressColorArgb = 789,
        ))
        for ((act, value) in listOf(titleOnly to "40%", split to "45%")) {
            val c = style.resolve(act, 0)
            assertTrue(style.isCharging(act))
            assertTrue(c.fastCharge)
            assertEquals(Tail.BATTERY, c.tail)
            assertEquals(value, c.right)
            assertEquals(style.orange, c.leftColor)
            assertEquals(style.orange, c.rightColor)
            assertEquals(style.orange, c.tailColor)
        }
        val normal = style.resolve(sample("充电中 88%"), 0)
        assertFalse(normal.fastCharge)
        assertEquals(style.green, normal.tailColor)
        assertFalse(style.isCharging(sample("充电中 88%", SeedlingKind.MESSAGE)))
        assertFalse(style.isCharging(sample("充电宝 · 配送中")))
    }

    @Test
    fun nativeIconReservesSpaceWithoutDisplacingBatteryOrChangingTextColor() {
        val icon = SeedlingElement.Symbol("NATIVE_ICON")
        val native = sample("").copy(compact = SeedlingCompact(
            leading = SeedlingElement.Text("翻译"), trailing = icon, leftColorArgb = 123,
        ))
        val c = style.resolve(native, 0)
        assertEquals("翻译", c.left)
        assertEquals("", c.right)
        assertEquals(123, c.leftColor)
        assertEquals(Tail.ARROW, c.tail)
        assertTrue(style.metrics(c, SeedlingLayoutParams(), 1f) { _, _ -> 12f }.tail > 0f)
        val battery = native.copy(compact = SeedlingCompact(label = "超级闪充 45%", trailing = icon))
        assertEquals(Tail.BATTERY, style.resolve(battery, 0).tail)
    }

    @Test
    fun batteryLeavesSpaceOnBothRoundedEnds() {
        val c = style.resolve(sample("充电中 88%"), 0)
        for (d in listOf(1f, 2.75f, 4f)) {
            val m = style.metrics(c, SeedlingLayoutParams(), d) { text, _ -> text.length * 10f * d }
            assertTrue(m.pad >= 9f * d)
            assertTrue(m.tail in (20f * d)..(25f * d))
            val width = m.width(null)
            val slots = m.place(0f, width, null)
            assertEquals(m.pad, slots.leadLeft, 0.001f)
            assertEquals(m.pad, width - slots.tailRight, 0.001f)
        }
    }

    @Test
    fun retainsStatusAndTimeOrAmountInSeparateSlots() {
        for ((status, data) in listOf("配送中" to "11:17送达", "备餐中" to "12:29",
            "已接单" to "7月11日 00:47", "登机口" to "B203", "待支付" to "28.56元")) {
            val c = style.resolve(sample("$status · $data"), 0)
            assertEquals(status, c.left)
            assertEquals(data, c.right)
        }
    }

    @Test
    fun templateColorsAndNativeProgressWin() {
        val act = sample("服务").copy(compact = SeedlingCompact(
            leading = SeedlingElement.Text("等待"), trailing = SeedlingElement.Text("5分钟"),
            leftColorArgb = 123, rightColorArgb = 456, progressColorArgb = 789,
        ), expanded = SeedlingExpanded(progressFraction = 0.36f))
        val c = style.resolve(act, 0)
        assertEquals("等待", c.left)
        assertEquals("5分钟", c.right)
        assertEquals(123, c.leftColor)
        assertEquals(456, c.rightColor)
        assertEquals(789, c.tailColor)
        assertEquals(Tail.RING, c.tail)
        assertEquals(0.36f, c.fraction, 0.0001f)
        assertEquals(Tail.NONE, style.resolve(act.copy(expanded = SeedlingExpanded(progressFraction = Float.NaN)), 0).tail)
    }

    @Test
    fun navigationAndSportRetainUnits() {
        val turn = style.resolve(sample("前方31米左转"), 0)
        assertEquals(Icon.LEFT, turn.icon)
        assertEquals("31米", turn.right)
        val run = style.resolve(sample("跑步 · 0.6 km"), 0)
        assertEquals(Icon.RUN, run.icon)
        assertEquals("0.6 km", run.right)
        assertEquals(Tail.CHECK, style.resolve(sample("已进站"), 0).tail)
        assertEquals(Tail.WARNING, style.resolve(sample("胎压低"), 0).tail)
    }

    @Test
    fun timersAndRecordingRetainFullDigits() {
        val timer = sample("秒表", SeedlingKind.TIMER).copy(expanded = SeedlingExpanded(timerSnapshot = "10:01:05"))
        assertEquals("10:01:05", style.resolve(timer, 0).right)
        val rec = sample("录音中 00:00", SeedlingKind.RECORDING).copy(startedAtElapsedMs = 1000)
        val c = style.resolve(rec, 72000)
        assertEquals(Icon.DOT, c.icon)
        assertEquals("01:11", c.right)
        assertTrue(c.mono)
    }

    @Test
    fun iconOnlyUsesOpenArrowAndGenericMessagesKeepTheirScrollingLane() {
        assertEquals(Tail.ARROW, style.resolve(sample(""), 0).tail)
        assertFalse(style.shouldUse(sample("消息", SeedlingKind.MESSAGE)))
        assertFalse(style.shouldUse(sample("验证码", SeedlingKind.CODE)))
        assertFalse(style.shouldUse(sample("音乐", SeedlingKind.MEDIA)))
    }

    @Test
    fun compactStatusRowsRetainOriginalText() {
        for (label in listOf("静音", "1 台", "已断开", "已记住", "已开启", "门禁卡", "导航中", "手势识别",
            "开启 WLAN", "振动", "2件待取", "3件待取", "已接单", "行驶到地下停")) {
            assertEquals(label, label, style.resolve(sample(label), 0).right)
        }
        for ((state, value) in listOf("召唤骑手" to "19:19", "送货中" to "50分钟",
            "备货中" to "12:45送达", "行程中" to "17:20到", "待支付" to "28.56元")) {
            val content = style.resolve(sample("$state · $value"), 0)
            assertEquals(state, content.left)
            assertEquals(value, content.right)
        }
    }

    @Test
    fun slotsNeverOverlapEvenAtNarrowWidths() {
        val c = style.resolve(sample("充电中 88%"), 0)
        val m = style.metrics(c, SeedlingLayoutParams(), 1f) { text, _ -> text.length * 10f }
        val mid = Hole(180f, 4f, 200f, 24f, 380f)
        val natural = m.place(mid.left - m.lead - m.gap - m.pad, m.width(mid), mid)
        assertEquals(m.lead, natural.leadRight - natural.leadLeft, 0.001f)
        assertEquals(m.text, natural.textRight - natural.textLeft, 0.001f)
        assertEquals(m.tail, natural.tailRight - natural.tailLeft, 0.001f)
        for (hole in listOf(null, mid, mid.copy(left = 12f, right = 32f), mid.copy(left = 348f, right = 368f))) {
            for (width in 0..380) {
                val left = (380f - width) / 2f
                val s = m.place(left, width.toFloat(), hole)
                assertTrue(left <= s.leadLeft && s.leadLeft <= s.leadRight && s.leadRight <= s.textLeft)
                assertTrue(s.textLeft <= s.textRight && s.textRight <= s.tailLeft)
                assertTrue(s.tailLeft <= s.tailRight && s.tailRight <= left + width)
                if (hole == mid && s.leadLeft < s.leadRight) assertTrue(s.leadRight <= mid.left)
                if (hole == mid && s.textLeft < s.tailRight) assertTrue(s.textLeft >= mid.right)
            }
        }
    }
}
