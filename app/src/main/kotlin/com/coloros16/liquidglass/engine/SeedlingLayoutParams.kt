package com.coloros16.liquidglass.engine

import kotlin.math.roundToInt

/**
 * 接管岛摆放参数（纯 JVM，零 android.*；长度 dp，字号 sp，比例无量纲）。
 * px 换算由调用方传 density / screenW；派生函数自带夹取，非法值不产生负尺寸。
 */
data class SeedlingLayoutParams(
    // 胶囊
    val capsuleHeightDp: Float = 30f,
    val capsuleThicknessScale: Float = 1f,
    /** 胶囊最小宽下限（dp）；0=不设下限，完全按内容贴合。 */
    val capsuleFloorDp: Float = 0f,
    val capsuleContentMaxRatio: Float = 0.6f,
    val capsuleScreenMaxRatio: Float = 0.92f,
    val holeGapDp: Float = 8f,
    val padEndDp: Float = 5f,
    // 胶囊内容渲染
    val capsuleTextSp: Float = 12f,
    val capsuleIconDp: Float = 20f,
    val capsuleTrailingDp: Float = 18f,
    val capsuleCoverMinDp: Float = 18f,
    val capsuleCoverMaxDp: Float = 24f,
    /** 音乐紧凑态端部内边距（dp）：紧凑胶囊比普通胶囊更贴边。 */
    val mediaPadDp: Float = 8f,
    /** 音乐紧凑态内容间隙（dp）。 */
    val mediaGapDp: Float = 6f,
    // 副岛
    val satelliteSizeDp: Float = 24f,
    val satelliteGapDp: Float = 5f,
    val bracketEdgeDp: Float = 8f,
    // 展开卡
    val cardMarginDp: Float = 16f,
    val cardHoleGapDp: Float = 8f,
    val cardStackGapDp: Float = 8f,
    val cardRadiusDp: Float = 20f,
    val cardHeightMediaDp: Float = 120f,
    val cardHeightCompactDp: Float = 88f,
    val cardContentPadDp: Float = 20f,
    val cardIconRadiusDp: Float = 20f,
    val mediaCoverDp: Float = 26f,
    // 卡片文字块
    val mediaTitleSp: Float = 16f,
    val mediaSubtitleSp: Float = 12f,
    val mediaTitleBaselineDp: Float = 33f,
    val mediaSubtitleBaselineDp: Float = 51f,
    val mediaBarBottomDp: Float = 49f,
    val compactTitleSp: Float = 20f,
    val compactSubtitleSp: Float = 14f,
    val timerTitleSp: Float = 30f,
    val lyricSp: Float = 11f,
    val lyricOffsetDp: Float = 18f,
    // 文字块整体偏移（正=右/下）
    val mediaTextOffsetXDp: Float = 0f,
    val mediaTextOffsetYDp: Float = 0f,
    val compactTextOffsetXDp: Float = 0f,
    val compactTextOffsetYDp: Float = 0f,
    // 堆叠提示（后方露出的排队卡层）
    val stackLayersMax: Float = 2f,
    val stackPeekDp: Float = 12f,
    val stackScale: Float = 0.92f,
    val stackFade: Float = 0.15f,
) {
    val contentMaxRatio: Float
        get() = capsuleContentMaxRatio.coerceIn(0.05f, capsuleScreenMaxRatio.coerceIn(0.05f, 1f))

    fun capsuleHeightPx(density: Float): Float =
        capsuleHeightDp.coerceAtLeast(1f) * capsuleThicknessScale.coerceIn(0.5f, 2f) * density

    fun capsuleFloorPx(density: Float): Float = capsuleFloorDp.coerceAtLeast(0f) * density

    fun capsuleContentMaxPx(screenW: Int): Float = screenW * contentMaxRatio

    fun capsuleScreenMaxPx(screenW: Int): Float = screenW * capsuleScreenMaxRatio.coerceIn(0.05f, 1f)

    fun holeGapPx(density: Float): Float = holeGapDp.coerceAtLeast(0f) * density

    fun padEndPx(density: Float): Float = padEndDp.coerceAtLeast(0f) * density

    fun capsuleTextSizePx(density: Float): Float = capsuleTextSp.coerceAtLeast(1f) * density

    fun capsuleIconPx(density: Float): Float = capsuleIconDp.coerceAtLeast(1f) * density

    fun capsuleTrailingPx(density: Float): Float = capsuleTrailingDp.coerceAtLeast(0f) * density

    fun capsuleCoverMinPx(density: Float): Float = capsuleCoverMinDp.coerceAtLeast(1f) * density

    fun capsuleCoverMaxPx(density: Float): Float = capsuleCoverMaxDp.coerceAtLeast(1f) * density

    fun mediaPadPx(density: Float): Float = mediaPadDp.coerceAtLeast(0f) * density

    fun mediaGapPx(density: Float): Float = mediaGapDp.coerceAtLeast(0f) * density

    fun cardWidthPx(screenW: Int, density: Float): Float =
        (screenW - 2f * cardMarginDp.coerceAtLeast(0f) * density).coerceAtLeast(1f)

    fun cardHoleGapPx(density: Float): Float = cardHoleGapDp.coerceAtLeast(0f) * density

    fun cardStackGapPx(density: Float): Float = cardStackGapDp.coerceAtLeast(0f) * density

    fun cardRadiusPx(density: Float): Float = cardRadiusDp.coerceAtLeast(0f) * density

    fun cardBodyHeightPx(isMedia: Boolean, density: Float): Float =
        (if (isMedia) cardHeightMediaDp else cardHeightCompactDp).coerceAtLeast(1f) * density

    fun cardTopGapPx(holeBottomPx: Float, density: Float): Float =
        holeBottomPx + cardHoleGapPx(density)

    fun satelliteSizePx(density: Float): Float = satelliteSizeDp.coerceAtLeast(1f) * density

    fun satelliteGapPx(density: Float): Float = satelliteGapDp.coerceAtLeast(0f) * density

    fun bracketEdgePx(density: Float): Float = bracketEdgeDp.coerceAtLeast(0f) * density

    fun cardContentPadPx(density: Float): Float = cardContentPadDp.coerceAtLeast(0f) * density

    fun cardIconRadiusPx(density: Float): Float = cardIconRadiusDp.coerceAtLeast(1f) * density

    fun mediaCoverPx(density: Float): Float = mediaCoverDp.coerceAtLeast(1f) * density

    fun mediaTitleSizePx(density: Float): Float = mediaTitleSp.coerceAtLeast(1f) * density

    fun mediaSubtitleSizePx(density: Float): Float = mediaSubtitleSp.coerceAtLeast(1f) * density

    fun mediaTitleBaselinePx(density: Float): Float = mediaTitleBaselineDp.coerceAtLeast(0f) * density

    fun mediaSubtitleBaselinePx(density: Float): Float = mediaSubtitleBaselineDp.coerceAtLeast(0f) * density

    fun mediaBarBottomPx(density: Float): Float = mediaBarBottomDp.coerceAtLeast(0f) * density

    fun compactTitleSizePx(density: Float): Float = compactTitleSp.coerceAtLeast(1f) * density

    fun compactSubtitleSizePx(density: Float): Float = compactSubtitleSp.coerceAtLeast(1f) * density

    fun timerTitleSizePx(density: Float): Float = timerTitleSp.coerceAtLeast(1f) * density

    fun lyricSizePx(density: Float): Float = lyricSp.coerceAtLeast(1f) * density

    fun lyricOffsetPx(density: Float): Float = lyricOffsetDp.coerceAtLeast(0f) * density

    fun mediaTextOffsetXPx(density: Float): Float = mediaTextOffsetXDp * density

    fun mediaTextOffsetYPx(density: Float): Float = mediaTextOffsetYDp * density

    fun compactTextOffsetXPx(density: Float): Float = compactTextOffsetXDp * density

    fun compactTextOffsetYPx(density: Float): Float = compactTextOffsetYDp * density

    /** 后方堆叠层数：受上限与排队卡数共同约束（排队卡数含主卡）。 */
    fun stackLayerCount(queued: Int): Int =
        stackLayersMax.roundToInt().coerceIn(0, 3).coerceAtMost((queued - 1).coerceAtLeast(0))

    fun stackPeekPx(density: Float): Float = stackPeekDp.coerceAtLeast(0f) * density

    /** 第 index 层（1 起）的宽度：每层相对前一层按比例收窄。 */
    fun stackWidthPx(baseWidth: Float, index: Int): Float {
        val f = stackScale.coerceIn(0.5f, 1f)
        var out = baseWidth
        repeat(index.coerceAtLeast(0)) { out *= f }
        return out.coerceAtLeast(1f)
    }

    /** 第 index 层（1 起）的不透明度：越靠后越淡。 */
    fun stackAlpha(index: Int): Float =
        (1f - stackFade.coerceIn(0f, 0.9f) * index.coerceAtLeast(0)).coerceIn(0f, 1f)

    fun fitCapsule(width: Float, screenW: Int, density: Float, hole: SeedlingCutoutGeometry.Hole?, reserve: Float): Float {
        val maxDp = when {
            screenW >= 600f * density -> 296f
            hole != null && SeedlingCutoutGeometry.classify(hole) == SeedlingCutoutGeometry.CutoutKind.LEFT -> 168f
            else -> 202f
        }
        val max = minOf(maxDp * density, capsuleScreenMaxPx(screenW), screenW - reserve).coerceAtLeast(1f)
        return width.coerceIn((100f * density).coerceAtMost(max), max)
    }

    companion object {
        /** 窄边距预设：卡片 12dp 边距/24dp 圆角、胶囊端部 12dp、副岛间距 8dp、卡片贴挖孔 5dp。 */
        val TIGHT = SeedlingLayoutParams(
            padEndDp = 12f,
            satelliteGapDp = 8f,
            cardMarginDp = 12f,
            cardHoleGapDp = 5f,
            cardRadiusDp = 24f,
            capsuleContentMaxRatio = 0.62f,
        )
    }
}
