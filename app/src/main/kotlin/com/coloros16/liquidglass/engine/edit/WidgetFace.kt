package com.coloros16.liquidglass.engine.edit

/**
 * 锁屏小组件的一帧内容：主值 / 副行 / 进度。
 *
 * 纯 JVM 只做文案与进度换算，数据来源由宿主注入；缺数据一律给出占位而不隐藏。
 */
class WidgetFace(
    val typeId: String,
    val primary: String,
    val secondary: String? = null,
    val progress: Float = -1f,
    val active: Boolean = false,
    val glyph: String = "",
) {

    companion object {

        /** 步数目标的默认值，与系统健康默认目标一致。 */
        const val DEFAULT_STEP_GOAL = 8000

        fun battery(percent: Int?, charging: Boolean): WidgetFace = WidgetFace(
            typeId = WidgetCatalog.BATTERY,
            primary = percent?.let { "$it%" } ?: "--%",
            secondary = if (charging) "充电中" else "电量",
            progress = percent?.let { (it / 100f).coerceIn(0f, 1f) } ?: -1f,
            active = charging,
            glyph = "电",
        )

        fun music(title: String?, artist: String?, playing: Boolean): WidgetFace = WidgetFace(
            typeId = WidgetCatalog.MUSIC,
            primary = title?.takeIf { it.isNotBlank() } ?: "未在播放",
            secondary = artist?.takeIf { it.isNotBlank() } ?: if (playing) "播放中" else "音乐",
            progress = -1f,
            active = playing,
            glyph = "♪",
        )

        fun steps(steps: Int?, goal: Int = DEFAULT_STEP_GOAL): WidgetFace {
            val target = if (goal > 0) goal else DEFAULT_STEP_GOAL
            return WidgetFace(
                typeId = WidgetCatalog.STEPS,
                primary = steps?.let { group(it) } ?: "--",
                secondary = "步",
                progress = steps?.let { (it.toFloat() / target).coerceIn(0f, 1f) } ?: -1f,
                active = steps != null && steps >= target,
                glyph = "步",
            )
        }

        fun weather(line: String?): WidgetFace {
            val text = line?.takeIf { it.isNotBlank() }
            val parts = text?.trim()?.split(Regex("\\s+")) ?: emptyList()
            val hasTemp = parts.isNotEmpty() && parts.first().matches(Regex("^-?\\d+°.*$"))
            return WidgetFace(
                typeId = WidgetCatalog.WEATHER,
                primary = if (hasTemp) parts.first() else text ?: "--",
                secondary = when {
                    !hasTemp -> "天气"
                    parts.size > 1 -> parts.drop(1).joinToString(" ")
                    else -> "天气"
                },
                progress = -1f,
                active = false,
                glyph = glyphOf(text),
            )
        }

        /** 按天气描述挑一个单色天气符号；识别不了给通用符号。 */
        fun glyphOf(line: String?): String {
            val text = line ?: return "☁"
            return when {
                text.contains("雷") -> "⚡"
                text.contains("雪") -> "❄"
                text.contains("雨") -> "☂"
                text.contains("晴") -> "☀"
                text.contains("云") || text.contains("阴") -> "☁"
                else -> "☁"
            }
        }

        /** 千分位分组；非正数原样输出。 */
        fun group(value: Int): String {
            if (value < 1000) return value.toString()
            val digits = value.toString()
            val out = StringBuilder(digits.length + digits.length / 3)
            for ((i, c) in digits.withIndex()) {
                if (i > 0 && (digits.length - i) % 3 == 0) out.append(',')
                out.append(c)
            }
            return out.toString()
        }
    }
}
