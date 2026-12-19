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
