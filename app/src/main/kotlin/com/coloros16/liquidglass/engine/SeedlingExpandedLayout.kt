package com.coloros16.liquidglass.engine

internal object SeedlingExpandedLayout {
    const val MEDIA_TRACK_BOTTOM = 60f
    data class Plan(
        val height: Float,
        val columns: Int,
        val rows: Int,
        val details: Int,
        val track: Boolean,
    ) {
        val controls: Float get() = rows * 44f + if (rows > 0) 4f else 0f
        val footer: Float get() = controls + if (track) 20f else 0f
    }

    fun plan(activity: SeedlingActivity, params: SeedlingLayoutParams, width: Float): Plan {
        val exp = activity.expanded
        val media = activity.kind == SeedlingKind.MEDIA
        val time = activity.kind == SeedlingKind.TIMER || activity.kind == SeedlingKind.RECORDING
        val actions = exp.actions
        val labels = actions.any { it.symbol == "INFO" && it.label.isNotBlank() }
        val available = width - 2f * params.cardContentPadDp
        val inlineSpace = available - 2f * params.cardIconRadiusDp - 16f -
            if (time) 4.7f * params.timerTitleSp else 120f
        val row = media || actions.size > 2 || (labels && actions.size > 1) ||
            actions.size * (if (labels) 96f else 44f) > inlineSpace
        val capacity = if (labels && !media) 3 else 6
        val columns = if (media) actions.size.coerceAtLeast(1) else
            (available / if (labels) 80f else 44f).toInt().coerceIn(1, capacity)
        val rows = if (row && actions.isNotEmpty()) (actions.size + columns - 1) / columns else 0
        val track = !media && (exp.progress != null || exp.progressFraction != null) &&
            !SeedlingCapsuleStyle.isCharging(activity)
        val detailLines = when {
            media || time || activity.kind == SeedlingKind.CODE -> 1
            exp.body.isNotBlank() && exp.body != exp.subtitle -> 3
            exp.subtitle.length > 12 || '\n' in exp.subtitle -> 2
            else -> 1
        }
        if (media) {
            val artBottom = params.mediaCoverDp * 2f + 12f
            val textBottom = params.mediaSubtitleBaselineDp + params.mediaTextOffsetYDp + params.mediaSubtitleSp * .4f
            val lower = when {
                exp.durationMs > 0L -> 12f + maxOf(MEDIA_TRACK_BOTTOM, params.mediaBarBottomDp)
                rows > 0 -> 54f
                else -> 12f
            }
            val minimum = maxOf(artBottom, textBottom) + lower
            return Plan(maxOf(minimum, params.cardHeightMediaDp), columns, rows, 1, false)
        }
        val title = if (time) params.timerTitleSp else params.compactTitleSp
        val detail = (params.compactSubtitleSp * 1.28f).coerceAtLeast(params.lyricOffsetDp)
        val block = maxOf(params.cardIconRadiusDp * 2f, title * 1.25f + detail * detailLines)
        val footer = rows * 44f + if (rows > 0) 4f else 0f
        val height = block + 30f + footer + if (track) 20f else 0f
        return Plan(maxOf(params.cardHeightCompactDp, height), columns, rows, detailLines, track)
    }

    fun detail(activity: SeedlingActivity, locked: Boolean): String {
        val exp = activity.expanded
        val short = exp.subtitle.trim().take(512)
        if (locked || activity.kind == SeedlingKind.CODE) return short
        val body = exp.body.trim().take(512)
        if (body.isBlank() || body == exp.title || short.contains(body)) return short
        if (short.isBlank() || body.contains(short) || short == exp.title) return body
        return "$short\n$body"
    }
}
