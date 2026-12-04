package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.LiquidEffectMath
import com.coloros16.liquidglass.engine.effect.TapRipple
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 触摸涟漪契约：弹簧升落、五槽轮转、位移场半径语义、大帧长不发散。
 */
class TapRippleTest {

    @Test
    fun `按下后升起并转入回落`() {
        val ripple = TapRipple()
        ripple.tap(0.5f, 0.5f)
        ripple.step(0.1f)
        val strength = ripple.maxStrength()
        assertTrue("升到峰值附近", strength > 0.39f && strength <= TapRipple.MAX_STRENGTH + 1e-4f)
        val taps = ripple.taps()
        assertEquals(1, taps.size)
        assertEquals(TapRipple.TAP_RADIUS, taps[0].radius, 0f)
        assertEquals(0.5f, taps[0].u, 0f)
    }

    @Test
    fun `五秒内回落到零`() {
        val ripple = TapRipple()
        ripple.tap(0.5f, 0.5f)
        var t = 0f
        while (t < 5f) {
            ripple.step(0.05f)
            t += 0.05f
        }
        assertEquals(0f, ripple.maxStrength(), 0f)
        assertEquals(0, ripple.activeCount())
    }

    @Test
    fun `槽位轮转最多五个`() {
        val ripple = TapRipple()
        repeat(9) { ripple.tap(0.05f * it, 0.5f) }
        assertEquals(TapRipple.MAX_TAPS, ripple.activeCount())
    }

    @Test
    fun `位移场无涟漪为零`() {
        val field = LiquidEffectMath.tapField(emptyList(), 1f)
        val out = FloatArray(2)
        field.displacementAt(0.5f, 0.5f, out)
        assertEquals(0f, out[0], 0f)
        assertEquals(0f, out[1], 0f)
    }

    @Test
    fun `涟漪半径内位移半径外为零`() {
        val tap = LiquidEffectMath.Tap(0.5f, 0.5f, TapRipple.TAP_RADIUS, TapRipple.MAX_STRENGTH)
        val field = LiquidEffectMath.tapField(listOf(tap), 1f)
        val out = FloatArray(2)
        field.displacementAt(0.6f, 0.5f, out)
        assertTrue(abs(out[0]) + abs(out[1]) > 0f)
        field.displacementAt(0.95f, 0.5f, out)
        assertEquals(0f, abs(out[0]) + abs(out[1]), 0f)
    }

    @Test
    fun `大帧长不发散且会结束`() {
        val ripple = TapRipple()
        ripple.tap(0.5f, 0.5f)
        ripple.step(1f)
        assertTrue(ripple.maxStrength() <= TapRipple.MAX_STRENGTH + 1e-4f)
        ripple.step(10f)
        assertEquals(0, ripple.activeCount())
    }

    @Test
    fun `同输入同输出`() {
        val a = TapRipple()
        val b = TapRipple()
        a.tap(0.3f, 0.7f)
        b.tap(0.3f, 0.7f)
        repeat(20) {
            a.step(1f / 60f)
            b.step(1f / 60f)
        }
        assertEquals(a.maxStrength(), b.maxStrength(), 0f)
    }
}
