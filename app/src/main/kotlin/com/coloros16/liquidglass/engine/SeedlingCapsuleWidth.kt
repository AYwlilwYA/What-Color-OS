package com.coloros16.liquidglass.engine

import kotlin.math.min

/**
 * 胶囊目标宽度测量（纯 JVM，零 android.*）：宽度与内容共用同一组摆放参数，
 * 文字宽度由调用方注入测量器，App 预览与 hook 可复用同一套夹取规则。
 */
object SeedlingCapsuleWidth {

    /**
     * @param wrap 是否包绕挖孔（跟随锚点或居中/水滴孔）
     * @param measureText 文字测量器：参数为(文本, 是否等宽数字)，返回 px 宽
     */
    fun compute(
        kind: SeedlingKind,
        label: String,
        timerDigits: String,
        hasTrailing: Boolean,
        isCompactMedia: Boolean,
        compactAccessoryPx: Float,
        compactBracketEdgePx: Float,
        params: SeedlingLayoutParams,
        density: Float,
        screenW: Int,
        hole: SeedlingCutoutGeometry.Hole?,
        wrap: Boolean,
        measureText: (String, Boolean) -> Float,
    ): Float {
        val d = density
        val reserve = compactAccessoryPx + 2f * compactBracketEdgePx
        val maxScreenW = minOf(params.capsuleScreenMaxPx(screenW), (screenW - reserve).coerceAtLeast(1f))

        if (isCompactMedia) {
            val capH = params.capsuleHeightPx(d)
            val coverSize = (capH - 6f * d)
                .coerceIn(params.capsuleCoverMinPx(d), params.capsuleCoverMaxPx(d))
            val waveW = 20f * d
            // 与绘制同口径：紧凑媒体用更贴边的 pad/gap，宽度才不会被撑出空白
            val rawW = SeedlingCutoutGeometry.compactMediaWidth(
                if (wrap) hole else null,
                params.mediaGapPx(d),
                params.mediaPadPx(d),
                coverSize / 2f,
                waveW,
            )
            val upper = minOf(maxScreenW, 220f * d)
            val floor = (coverSize + waveW + 2f * params.mediaPadPx(d) + params.mediaGapPx(d)).coerceAtMost(upper)
            return rawW.coerceIn(floor, upper)
        }

        val iconSize = params.capsuleIconPx(d)
        val pad = params.padEndPx(d)
        val trailingW = if (hasTrailing) params.capsuleTrailingPx(d) else 0f

        val measuredTextW = when {
            kind == SeedlingKind.TIMER ->
                if (timerDigits.isEmpty()) 0f else measureText(timerDigits, true) + 4f * d
            label.isEmpty() -> 0f
            else -> measureText(label, false)
        }

        val maxTextBudget = (params.capsuleContentMaxPx(screenW) - pad * 2f - iconSize - trailingW)
            .coerceAtLeast(48f * d)
        val textW = measuredTextW.coerceAtMost(maxTextBudget)
        // 逐侧按真实内容累加：孔站位固定，没有文字/波形的一侧不预留空位
        val natural = SeedlingCutoutGeometry.capsuleWidthForLayout(
            hole = if (wrap) hole else null,
            gapPx = params.holeGapPx(d),
            padPx = pad,
            symbolW = iconSize,
            textW = textW,
            trailingW = trailingW,
        )
        // 下限只保证图标与内边距放得下；capsuleFloorDp 默认 0（不撑宽），需要时才设
        val floor = maxOf(pad * 2f + iconSize, params.capsuleFloorPx(d)).coerceAtMost(maxScreenW)
        return natural.coerceIn(floor, maxScreenW)
    }
}
