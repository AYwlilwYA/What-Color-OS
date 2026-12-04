package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.TextTintHysteresis
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 文字黑白取色的滞回：阈值附近抖动不得逐帧翻转。 */
class TextTintHysteresisTest {

    private val thr = 196
    private val band = 12
    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    @Test
    fun noHistoryUsesPlainThreshold() {
        assertTrue(TextTintHysteresis.wantDarkText(197, thr, 0, band))
        assertFalse(TextTintHysteresis.wantDarkText(196, thr, 0, band))
    }

    @Test
    fun unknownPreviousColorUsesPlainThreshold() {
        val gray = 0xFF808080.toInt()
        assertTrue(TextTintHysteresis.wantDarkText(200, thr, gray, band))
        assertFalse(TextTintHysteresis.wantDarkText(150, thr, gray, band))
    }

    @Test
    fun darkTextHoldsThroughBandBelowThreshold() {
        assertTrue("已黑字，亮度只降到阈值下方带内仍保持黑", TextTintHysteresis.wantDarkText(190, thr, black, band))
        assertTrue(TextTintHysteresis.wantDarkText(185, thr, black, band))
        assertFalse("越过带宽才转白", TextTintHysteresis.wantDarkText(184, thr, black, band))
    }

    @Test
    fun whiteTextHoldsThroughBandAboveThreshold() {
        assertFalse("已白字，亮度只升到阈值上方带内仍保持白", TextTintHysteresis.wantDarkText(200, thr, white, band))
        assertFalse(TextTintHysteresis.wantDarkText(207, thr, white, band))
        assertTrue("越过带宽才转黑", TextTintHysteresis.wantDarkText(208, thr, white, band))
    }

    /** 用户报的缺陷本身：196/197 抖动曾逐帧翻转黑白。 */
    @Test
    fun oneStepJitterAroundThresholdDoesNotFlip() {
        assertFalse(TextTintHysteresis.wantDarkText(196, thr, white, band))
        assertFalse(TextTintHysteresis.wantDarkText(197, thr, white, band))
        assertTrue(TextTintHysteresis.wantDarkText(197, thr, black, band))
        assertTrue(TextTintHysteresis.wantDarkText(196, thr, black, band))
    }

    @Test
    fun alphaIsPreservedForDetection() {
        val halfBlack = 0x8A000000.toInt()
        val halfWhite = 0x8AFFFFFF.toInt()
        assertTrue(TextTintHysteresis.wantDarkText(190, thr, halfBlack, band))
        assertFalse(TextTintHysteresis.wantDarkText(200, thr, halfWhite, band))
    }

    @Test
    fun transparentPreviousIsNoHistory() {
        assertFalse(TextTintHysteresis.wantDarkText(190, thr, 0x00000000, band))
        assertTrue(TextTintHysteresis.wantDarkText(200, thr, 0x00000000, band))
    }

    @Test
    fun farValuesFlipBothWays() {
        assertFalse(TextTintHysteresis.wantDarkText(10, thr, black, band))
        assertTrue(TextTintHysteresis.wantDarkText(250, thr, white, band))
    }
}
