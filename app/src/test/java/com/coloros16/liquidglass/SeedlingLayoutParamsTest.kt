package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SeedlingLayoutParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 接管岛摆放参数契约：默认值、px 派生、比例夹取、非法值不产生负尺寸。 */
class SeedlingLayoutParamsTest {

    private val p = SeedlingLayoutParams()

    @Test
    fun defaultsMatchCurrentIslandGeometry() {
        assertEquals(30f, p.capsuleHeightDp, 0f)
        assertEquals(0f, p.capsuleFloorDp, 0f)
        assertEquals(8f, p.holeGapDp, 0f)
        assertEquals(5f, p.padEndDp, 0f)
        assertEquals(24f, p.satelliteSizeDp, 0f)
        assertEquals(5f, p.satelliteGapDp, 0f)
        assertEquals(8f, p.bracketEdgeDp, 0f)
        assertEquals(16f, p.cardMarginDp, 0f)
        assertEquals(8f, p.cardHoleGapDp, 0f)
        assertEquals(20f, p.cardRadiusDp, 0f)
        assertEquals(120f, p.cardHeightMediaDp, 0f)
        assertEquals(88f, p.cardHeightCompactDp, 0f)
        assertEquals(16f, p.mediaTitleSp, 0f)
        assertEquals(12f, p.mediaSubtitleSp, 0f)
        assertEquals(11f, p.lyricSp, 0f)
    }

    @Test
    fun capsuleRenderMetricsDefaultsAndPx() {
        assertEquals(12f, p.capsuleTextSp, 0f)
        assertEquals(20f, p.capsuleIconDp, 0f)
        assertEquals(18f, p.capsuleTrailingDp, 0f)
        assertEquals(18f, p.capsuleCoverMinDp, 0f)
        assertEquals(24f, p.capsuleCoverMaxDp, 0f)
        assertEquals(12f * 3f, p.capsuleTextSizePx(3f), 0.01f)
        assertEquals(20f * 3f, p.capsuleIconPx(3f), 0.01f)
        assertEquals(18f * 3f, p.capsuleTrailingPx(3f), 0.01f)
        assertEquals(18f * 3f, p.capsuleCoverMinPx(3f), 0.01f)
        assertEquals(24f * 3f, p.capsuleCoverMaxPx(3f), 0.01f)
        assertEquals(0f, p.copy(capsuleTrailingDp = -4f).capsuleTrailingPx(3f), 0f)
        assertTrue(p.copy(capsuleTextSp = 0f).capsuleTextSizePx(3f) > 0f)
        assertTrue(p.copy(capsuleIconDp = 0f).capsuleIconPx(3f) > 0f)
    }

    @Test
    fun nativeCapsulesRespectScreenAndSatelliteSpace() {
        assertEquals(100f, p.fitCapsule(32f, 360, 1f, null, 0f), 0f)
        assertEquals(202f, p.fitCapsule(350f, 360, 1f, null, 0f), 0f)
        assertEquals(78f, p.fitCapsule(80f, 110, 1f, null, 32f), 0f)
        val hole = com.coloros16.liquidglass.engine.SeedlingCutoutGeometry.Hole(10f, 10f, 28f, 28f, 360f)
        assertEquals(168f, p.fitCapsule(410f, 360, 1f, hole, 0f), 0f)
    }

    @Test
    fun tightPresetCarriesNarrowMetrics() {
        val t = SeedlingLayoutParams.TIGHT
        assertEquals(12f, t.cardMarginDp, 0f)
        assertEquals(24f, t.cardRadiusDp, 0f)
        assertEquals(12f, t.padEndDp, 0f)
        assertEquals(8f, t.satelliteGapDp, 0f)
        assertEquals(5f, t.cardHoleGapDp, 0f)
        assertEquals(0.62f, t.capsuleContentMaxRatio, 0f)
        assertEquals(p.cardHeightMediaDp, t.cardHeightMediaDp, 0f)
    }

    @Test
    fun cardWidthLeavesBothMargins() {
        assertEquals(1080f - 2f * 16f * 3f, p.cardWidthPx(1080, 3f), 0.01f)
        assertEquals(1080f - 2f * 12f * 3f, SeedlingLayoutParams.TIGHT.cardWidthPx(1080, 3f), 0.01f)
    }

    @Test
    fun cardBodyHeightFollowsKind() {
        assertEquals(120f * 3f, p.cardBodyHeightPx(true, 3f), 0.01f)
        assertEquals(88f * 3f, p.cardBodyHeightPx(false, 3f), 0.01f)
    }

    @Test
    fun capsuleHeightScalesWithThickness() {
        val thick = p.copy(capsuleThicknessScale = 1.2f)
        assertEquals(30f * 1.2f * 3f, thick.capsuleHeightPx(3f), 0.01f)
        assertEquals(30f * 3f, p.capsuleHeightPx(3f), 0.01f)
    }

    @Test
    fun contentMaxNeverExceedsScreenMax() {
        val bad = p.copy(capsuleContentMaxRatio = 0.99f, capsuleScreenMaxRatio = 0.8f)
        assertTrue(bad.contentMaxRatio <= 0.8f)
        assertEquals(1080f * 0.8f, bad.capsuleContentMaxPx(1080), 0.01f)
    }

    @Test
    fun cardTopGapAddsHoleBottom() {
        assertEquals(120f + 8f * 3f, p.cardTopGapPx(120f, 3f), 0.01f)
        assertEquals(120f + 5f * 3f, SeedlingLayoutParams.TIGHT.cardTopGapPx(120f, 3f), 0.01f)
    }

    @Test
    fun satelliteAndBracketConvertToPx() {
        assertEquals(24f * 3f, p.satelliteSizePx(3f), 0.01f)
        assertEquals(5f * 3f, p.satelliteGapPx(3f), 0.01f)
        assertEquals(8f * 3f, p.bracketEdgePx(3f), 0.01f)
    }

    @Test
    fun negativeValuesDoNotProduceNegativeSizes() {
        val bad = p.copy(
            cardMarginDp = -10f,
            holeGapDp = -4f,
            padEndDp = -2f,
            satelliteSizeDp = 0f,
            cardHeightMediaDp = -1f,
            mediaTitleSp = 0f,
        )
        assertTrue(bad.cardWidthPx(1080, 3f) > 0f)
        assertTrue(bad.holeGapPx(3f) >= 0f)
        assertTrue(bad.padEndPx(3f) >= 0f)
        assertTrue(bad.satelliteSizePx(3f) > 0f)
        assertTrue(bad.cardBodyHeightPx(true, 3f) > 0f)
        assertTrue(bad.mediaTitleSizePx(3f) > 0f)
    }

    @Test
    fun textBlockOffsetsKeepSignAndConvertToPx() {
        assertEquals(0f, p.mediaTextOffsetXPx(3f), 0f)
        assertEquals(0f, p.compactTextOffsetYPx(3f), 0f)
        val shifted = p.copy(
            mediaTextOffsetXDp = -16f,
            mediaTextOffsetYDp = 12f,
            compactTextOffsetXDp = 8f,
            compactTextOffsetYDp = -6f,
        )
        assertEquals(-48f, shifted.mediaTextOffsetXPx(3f), 0.01f)
        assertEquals(36f, shifted.mediaTextOffsetYPx(3f), 0.01f)
        assertEquals(24f, shifted.compactTextOffsetXPx(3f), 0.01f)
        assertEquals(-18f, shifted.compactTextOffsetYPx(3f), 0.01f)
    }

    @Test
    fun stackDefaultsFollowReference() {
        assertEquals(2f, p.stackLayersMax, 0f)
        assertEquals(12f, p.stackPeekDp, 0f)
        assertEquals(0.92f, p.stackScale, 0f)
        assertEquals(0.15f, p.stackFade, 0f)
    }

    @Test
    fun stackLayersRespectQueueAndCap() {
        assertEquals(0, p.stackLayerCount(1))
        assertEquals(1, p.stackLayerCount(2))
        assertEquals(2, p.stackLayerCount(9))
        assertEquals(3, p.copy(stackLayersMax = 5f).stackLayerCount(9))
        assertEquals(0, p.copy(stackLayersMax = 0f).stackLayerCount(9))
    }

    @Test
    fun stackGeometryShrinksAndFades() {
        assertEquals(12f * 3f, p.stackPeekPx(3f), 0.01f)
        assertEquals(1000f * 0.92f, p.stackWidthPx(1000f, 1), 0.01f)
        assertEquals(1000f * 0.92f * 0.92f, p.stackWidthPx(1000f, 2), 0.05f)
        assertEquals(0.85f, p.stackAlpha(1), 0.001f)
        assertEquals(0.70f, p.stackAlpha(2), 0.001f)
        assertEquals(0f, p.copy(stackFade = 0.9f).stackAlpha(3), 0.001f)
    }

    @Test
    fun textBlockMetricsConvertToPx() {
        assertEquals(16f * 3f, p.mediaTitleSizePx(3f), 0.01f)
        assertEquals(12f * 3f, p.mediaSubtitleSizePx(3f), 0.01f)
        assertEquals(33f * 3f, p.mediaTitleBaselinePx(3f), 0.01f)
        assertEquals(51f * 3f, p.mediaSubtitleBaselinePx(3f), 0.01f)
        assertEquals(49f * 3f, p.mediaBarBottomPx(3f), 0.01f)
        assertEquals(18f * 3f, p.lyricOffsetPx(3f), 0.01f)
    }
}
