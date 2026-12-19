package com.coloros16.liquidglass.engine

import com.coloros16.liquidglass.engine.SeedlingCutoutGeometry.CutoutKind
import com.coloros16.liquidglass.engine.SeedlingCutoutGeometry.Hole

object SeedlingCapsuleStyle {
    enum class Tail { NONE, BATTERY, RING, ARROW, WAVE, CHECK, WARNING }
    enum class Icon { SOURCE, DOT, RUN, LEFT, RIGHT, STRAIGHT, TURN_BACK }
    val white = 0xE6FFFFFF.toInt()
    val green = 0xFF68D881.toInt()
    val orange = 0xFFFF9E37.toInt()
    val red = 0xFFFF7376.toInt()
    val blue = 0xFF8EBBFF.toInt()
    val amber = 0xFFFFCB61.toInt()
    val violet = 0xFFB0A2FF.toInt()

    data class Content(
        val left: String = "",
        val right: String = "",
        val leftColor: Int = white,
        val rightColor: Int = white,
        val icon: Icon = Icon.SOURCE,
        val tail: Tail = Tail.NONE,
        val tailColor: Int = green,
        val fraction: Float = 0f,
        val mono: Boolean = false,
        val active: Boolean = false,
        val fastCharge: Boolean = false,
    )

    private val chargePrefix = Regex("""^(?:无线|有线)?(?:超级闪充中?|极速闪充中?|闪充中?|超级快充中?|快充中?|快速充电中?|充电完成|已充满|电量已满|正在充电|充电中|充电(?=$|[ ·：:0-9]))""")
    private val statusPrefix = Regex("^(配送中|送货中|行程中|备餐中|备货中|召唤骑手|已接单|待支付|登机口|已进站|待取货)")
    private val percent = Regex("""(?<![\d.])(100|[1-9]?\d)\s*[%％]""")
    private val distance = Regex("""\d+(?:\.\d+)?\s*(?:公里|千米|米|km|m)(?![a-z])""", RegexOption.IGNORE_CASE)
    private val directions = listOf("左转", "右转", "直行", "掉头")

    fun shouldUse(activity: SeedlingActivity): Boolean {
        val compact = activity.compact
        if (activity.kind == SeedlingKind.CODE || activity.kind == SeedlingKind.MEDIA) return false
        if (activity.kind == SeedlingKind.UNKNOWN && isCharging(activity)) return true
        return activity.kind != SeedlingKind.UNKNOWN && activity.kind != SeedlingKind.MESSAGE ||
            activity.navigation || compact.leading is SeedlingElement.Text || compact.trailing != null ||
            activity.expanded.progressFraction != null || activity.expanded.progress != null ||
            activity.kind == SeedlingKind.UNKNOWN && (compact.label.isBlank() ||
                statusPrefix.containsMatchIn(compact.label) || activity.id.startsWith("seedling:"))
    }

    private fun statusColor(text: String): Int = when {
        text.contains("充") || text == "登机口" -> green
        text == "配送中" || text == "待支付" || text == "备货中" -> red
        text == "送货中" || text == "行程中" -> blue
        else -> amber
    }

    private fun chargeTitle(act: SeedlingActivity): String? {
        val c = act.compact
        val explicit = act.id == SeedlingStatusPolicy.CHARGING_ID ||
            (c.leading as? SeedlingElement.Symbol)?.name == "BATTERY"
        if (!explicit && act.kind != SeedlingKind.STATUS && act.kind != SeedlingKind.LIVE_UPDATE &&
            act.kind != SeedlingKind.UNKNOWN) return null
        var mode: String? = null
        for (index in 0..4) {
            val source = when (index) {
                0 -> c.label
                1 -> (c.leading as? SeedlingElement.Text)?.text
                2 -> act.expanded.title
                3 -> act.expanded.subtitle
                else -> (c.trailing as? SeedlingElement.Text)?.text
            } ?: continue
            if ('充' !in source && '满' !in source) continue
            val status = chargePrefix.find(source.trim())?.value ?: continue
            if ("充满" in status || "已满" in status || "完成" in status) return "已充满"
            if (mode == null || fast(status)) mode = status
        }
        return mode ?: if (explicit) "充电中" else null
    }

    private fun fast(value: String) = "闪充" in value || "快充" in value || "快速充电" in value

    fun isCharging(act: SeedlingActivity): Boolean = chargeTitle(act) != null

    fun chargingColor(act: SeedlingActivity): Int? =
        chargeTitle(act)?.let { if (fast(it)) orange else green }

    private fun percentOf(text: String): Float? =
        percent.find(text)?.groupValues?.get(1)?.toIntOrNull()?.div(100f)

    fun resolve(act: SeedlingActivity, nowElapsedMs: Long): Content {
        val c = act.compact
        val content = resolveContent(act, nowElapsedMs)
        if (content.tail == Tail.BATTERY) return content
        val base = if ((c.trailing as? SeedlingElement.Symbol)?.name == "NATIVE_ICON")
            content.copy(tail = Tail.ARROW, tailColor = white) else content
        if (c.leftColorArgb == null && c.rightColorArgb == null && c.progressColorArgb == null) return base
        return base.copy(
            leftColor = c.leftColorArgb ?: base.leftColor,
            rightColor = c.rightColorArgb ?: base.rightColor,
            tailColor = c.progressColorArgb ?: base.tailColor,
        )
    }

    private fun resolveContent(act: SeedlingActivity, nowElapsedMs: Long): Content {
        val c = act.compact
        val e = act.expanded
        val symbol = (c.leading as? SeedlingElement.Symbol)?.name
        val label = c.label.trim().ifEmpty { e.title.trim().ifEmpty { e.subtitle.trim() } }
        val left = (c.leading as? SeedlingElement.Text)?.text?.trim().orEmpty()
        val right = (c.trailing as? SeedlingElement.Text)?.text?.trim().orEmpty()
        val wave = c.trailing as? SeedlingElement.Waveform
        val fraction = ((c.trailing as? SeedlingElement.Ring)?.fraction ?: e.progressFraction
            ?: e.progress?.takeUnless { it.indeterminate }?.fraction)?.takeIf { it in 0f..1f }
        val prefix = statusPrefix.find(label)?.value
        val charge = chargeTitle(act)
        if (charge != null) {
            val battery = if (charge == "已充满") 1f else percentOf(right) ?: percentOf(label) ?:
                percentOf(e.subtitle) ?: percentOf(left) ?: percentOf(e.title) ?: fraction
            val rapid = fast(charge)
            val tint = if (rapid) orange else green
            if (battery != null) return Content(
                left = charge,
                right = "${kotlin.math.round(battery * 100f).toInt()}%",
                leftColor = tint, rightColor = tint, tail = Tail.BATTERY, tailColor = tint,
                fraction = battery, mono = true, fastCharge = rapid,
            )
            return Content(left = charge, leftColor = tint, fastCharge = rapid)
        }
        if (act.kind == SeedlingKind.TIMER || act.kind == SeedlingKind.RECORDING) {
            val recording = act.kind == SeedlingKind.RECORDING
            val digits = if (recording) {
                if (act.startedAtElapsedMs > 0L) {
                    val seconds = (nowElapsedMs - act.startedAtElapsedMs).coerceAtLeast(0L) / 1000L
                    SeedlingTimerText.format(seconds * 1000L)
                } else SeedlingTimerText.snapshot(e.timerSnapshot, label)
            } else SeedlingTimerText.display(act, nowElapsedMs).digits
            val shade = if (recording) red else if (e.countdownEndAtElapsedMs > 0L) violet else blue
            return Content(right = digits.ifBlank { label }, mono = digits.isNotEmpty(),
                icon = if (recording) Icon.DOT else Icon.SOURCE,
                leftColor = shade, rightColor = if (recording) white else shade)
        }
        if (wave != null) return Content(tail = Tail.WAVE, active = wave.active)
        if (act.kind == SeedlingKind.CALL) return Content(right = label, leftColor = green)
        val unit = distance.find(label)
        val direction = directions.firstOrNull { label.contains(it) }
        if (act.navigation || direction != null && unit != null) {
            val turn = when (direction) {
                "左转" -> Icon.LEFT
                "右转" -> Icon.RIGHT
                "直行" -> Icon.STRAIGHT
                "掉头" -> Icon.TURN_BACK
                else -> Icon.SOURCE
            }
            return Content(icon = turn, right = unit?.value ?: right.ifBlank { label })
        }
        if (unit != null && (symbol == "RUN" || "跑步" in label || "运动" in label || "骑行" in label)) {
            return Content(icon = Icon.RUN, right = unit.value, leftColor = green, rightColor = green)
        }
        val tail = when {
            fraction != null -> Tail.RING
            label == "已进站" || label == "已完成" -> Tail.CHECK
            "胎压低" in label || "异常" in label -> Tail.WARNING
            (c.trailing as? SeedlingElement.Symbol)?.name == "ARROW" -> Tail.ARROW
            label.isBlank() && left.isBlank() && right.isBlank() && SeedlingOpenSourcePolicy.launchablePackage(act.source) -> Tail.ARROW
            else -> Tail.NONE
        }
        val tailColor = if (tail == Tail.WARNING) red else if (tail == Tail.ARROW) white else green
        val content = Content(tail = tail, fraction = fraction ?: 0f, tailColor = tailColor)
        val value = prefix?.let { label.removePrefix(it).trimStart(' ', '·', ':', '：') }.orEmpty()
        if (prefix != null && value.isNotBlank()) {
            return content.copy(left = prefix, right = value, leftColor = statusColor(prefix))
        }
        if (left.isNotBlank() && right.isNotBlank()) return content.copy(left = left, right = right)
        if (left.isNotBlank() && (c.trailing as? SeedlingElement.Symbol)?.name == "NATIVE_ICON") {
            return content.copy(left = left, right = c.label.trim().takeUnless { it == left }.orEmpty())
        }
        if (act.kind == SeedlingKind.LIVE_UPDATE && e.title.isNotBlank() && e.subtitle.isNotBlank() &&
            e.title != act.source && e.title != e.subtitle) {
            val status = e.title.takeLast(3)
            return content.copy(left = e.title, right = e.subtitle, leftColor = statusColor(status))
        }
        return content.copy(right = right.ifBlank { label }, leftColor = if (act.kind == SeedlingKind.FACE_UNLOCK) green else white)
    }

    data class Metrics(val lead: Float, val text: Float, val tail: Float, val separation: Float, val pad: Float, val gap: Float) {
        val end = text + separation + tail

        fun width(hole: Hole?): Float = SeedlingCutoutGeometry.capsuleWidthForLayout(
            hole, gap, pad, lead, end, 0f,
        )

        fun place(left: Float, width: Float, hole: Hole?): Slots {
            val edge = left + width.coerceAtLeast(0f)
            val inset = pad.coerceAtMost(width.coerceAtLeast(0f) / 2f)
            var l = left + inset
            var r = edge - inset
            val kind = hole?.let(SeedlingCutoutGeometry::classify) ?: CutoutKind.NONE
            val split = hole != null && (kind == CutoutKind.CENTER || kind == CutoutKind.WATERDROP)
            if (hole != null && kind == CutoutKind.LEFT) l = maxOf(l, hole.right + gap).coerceAtMost(r)
            if (hole != null && kind == CutoutKind.RIGHT) r = minOf(r, hole.left - gap).coerceAtLeast(l)
            val leadEnd = if (split) (hole!!.left - gap).coerceIn(l, r) else {
                val budget = (r - l - gap).coerceAtLeast(0f)
                l + lead.coerceAtMost(if (end > 0f) budget * 0.5f + (budget * 0.5f - end).coerceAtLeast(0f) else budget)
            }
            val endStart = if (split) (hole!!.right + gap).coerceIn(leadEnd, r) else (leadEnd + gap).coerceAtMost(r)
            val tailStart = (r - tail).coerceAtLeast(endStart)
            return Slots(l, leadEnd, endStart, (tailStart - separation).coerceAtLeast(endStart), tailStart, r)
        }
    }

    data class Slots(
        val leadLeft: Float, val leadRight: Float,
        val textLeft: Float, val textRight: Float,
        val tailLeft: Float, val tailRight: Float,
    )

    fun inset(content: Content, params: SeedlingLayoutParams, d: Float): Float =
        if (content.tail == Tail.BATTERY) maxOf(params.padEndPx(d), 9f * d) else params.padEndPx(d)

    fun metrics(
        content: Content, params: SeedlingLayoutParams, d: Float,
        measure: (String, Boolean) -> Float,
    ): Metrics {
        val lead = if (content.left.isNotEmpty()) measure(content.left, false) else params.capsuleIconPx(d)
        val text = if (content.right.isNotEmpty()) measure(content.right, content.mono) else 0f
        val tail = when (content.tail) {
            Tail.NONE -> 0f
            Tail.BATTERY -> (params.capsuleTrailingPx(d) * 1.22f).coerceIn(20f * d, 25f * d)
            else -> params.capsuleTrailingPx(d)
        }
        return Metrics(lead, text, tail, if (tail > 0f && text > 0f) 4f * d else 0f, inset(content, params, d), params.holeGapPx(d))
    }
}
