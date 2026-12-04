package com.coloros16.liquidglass.engine

object SeedlingDemoCards {
    val samples = listOf("media", "stopwatch", "timer", "call", "delivery", "msg", "recording", "charging", "headset")
    private val tracks = listOf("向海而行", "月下列车", "晚风电台")
    private const val TRACK_DURATION = 210_000L

    private fun action(id: String, label: String, symbol: String, primary: Boolean = false) =
        SeedlingAction(id, label, symbol, primary)

    private fun card(
        name: String, kind: SeedlingKind, symbol: String, label: String, now: Long, expanded: SeedlingExpanded,
    ) = SeedlingActivity(
        id = "demo:$name", source = "demo", kind = kind, exclusive = false,
        updatedAtElapsedMs = now, compact = SeedlingCompact(SeedlingElement.Symbol(symbol), label),
        expanded = expanded, hideWhenSourceForeground = false,
    )

    fun create(name: String, now: Long): SeedlingActivity? = when (name) {
        "media" -> media(0, true, 37_000L, now)
        "stopwatch", "timer", "recording" -> {
            val recording = name == "recording"
            val countdown = name == "timer"
            val title = when (name) {
                "timer" -> "倒计时"
                "recording" -> "录音"
                else -> "秒表"
            }
            card(name, if (recording) SeedlingKind.RECORDING else SeedlingKind.TIMER,
                if (recording) "MIC" else "TIMER", title, now,
                SeedlingExpanded(
                    template = SeedlingTemplate.TIMER, title = title,
                    countdownEndAtElapsedMs = if (countdown) now + 150_000L else 0L,
                    actions = timerActions(name, true),
                ),
            ).copy(startedAtElapsedMs = if (countdown) 0L else (now - 12_000L).coerceAtLeast(1L))
        }
        "call" -> card(name, SeedlingKind.CALL, "PHONE", "来电 · 小林", now,
            SeedlingExpanded(template = SeedlingTemplate.CALL, title = "小林", subtitle = "来电",
                actions = listOf(action("decline", "拒接", "PHONE_END"), action("answer", "接听", "PHONE", true))))
        "delivery" -> card(name, SeedlingKind.LIVE_UPDATE, "NAVIGATION", "外卖配送中", now,
            SeedlingExpanded(template = SeedlingTemplate.PROGRESS, title = "骑手配送中", subtitle = "预计 12 分钟送达",
                progressFraction = 0.65f, actions = listOf(action("details", "进度", "INFO"))))
        "msg" -> card(name, SeedlingKind.MESSAGE, "MESSAGE", "新消息", now,
            SeedlingExpanded(template = SeedlingTemplate.MESSAGE, title = "小林", subtitle = "到家了给我发个消息",
                actions = listOf(action("read", "已读", "CHECK"))))
        "charging", "headset" -> {
            val status = if (name == "charging") SeedlingStatusPolicy.chargingActivity(68, 2, now)
            else SeedlingStatusPolicy.headsetActivity(true, now)
            status.copy(id = "demo:$name", source = "demo", expandable = true)
        }
        else -> null
    }

    fun owns(id: String) = id.startsWith("demo:")

    fun seek(activity: SeedlingActivity, fraction: Float, now: Long): SeedlingActivity =
        media(tracks.indexOf(activity.expanded.title).coerceAtLeast(0), activity.expanded.playing,
            (TRACK_DURATION * fraction.coerceIn(0f, 1f)).toLong(), now)

    fun act(activity: SeedlingActivity, id: String, now: Long): SeedlingActivity? {
        if (activity.expanded.actions.none { it.id == id && it.enabled }) return activity
        val exp = activity.expanded
        return when (id) {
            "prev", "next", "play_pause" -> {
                val index = tracks.indexOf(exp.title).coerceAtLeast(0)
                when (id) {
                    "prev" -> media((index + tracks.size - 1) % tracks.size, exp.playing, 0L, now)
                    "next" -> media((index + 1) % tracks.size, exp.playing, 0L, now)
                    else -> media(index, !exp.playing,
                        exp.positionMs + if (exp.playing) (now - exp.positionAtElapsedMs).coerceAtLeast(0L) else 0L, now)
                }
            }
            "toggle_timer", "reset" -> {
                val name = activity.id.substringAfter(':')
                val countdown = name == "timer"
                val running = activity.startedAtElapsedMs > 0L || exp.countdownEndAtElapsedMs > 0L
                val position = if (id == "reset") {
                    if (countdown) 150_000L else 0L
                } else if (running) {
                    (if (countdown) exp.countdownEndAtElapsedMs - now else now - activity.startedAtElapsedMs).coerceAtLeast(0L)
                } else exp.positionMs
                val nextRunning = id != "reset" && !running
                activity.copy(
                    startedAtElapsedMs = if (nextRunning && !countdown) (now - position).coerceAtLeast(1L) else 0L,
                    expanded = exp.copy(
                        positionMs = position, timerSnapshot = SeedlingTimerText.format(position),
                        countdownEndAtElapsedMs = if (nextRunning && countdown) now + position else 0L,
                        actions = timerActions(name, nextRunning),
                    ),
                )
            }
            "answer" -> activity.copy(expanded = exp.copy(subtitle = "通话中", actions = listOf(
                action("speaker", "免提", "SPEAKER"), action("hangup", "挂断", "PHONE_END", true))))
            "speaker" -> activity.copy(expanded = exp.copy(actions = exp.actions.map {
                if (it.id == id) it.copy(selected = !it.selected) else it
            }))
            "details" -> activity.copy(expanded = exp.copy(
                subtitle = if (exp.subtitle == "预计 12 分钟送达") "骑手距你 1.2 公里" else "预计 12 分钟送达"))
            "read" -> activity.copy(expanded = exp.copy(subtitle = "已读", actions = emptyList()))
            "hangup", "decline", "stop" -> null
            else -> activity
        }
    }

    private fun timerActions(name: String, running: Boolean) = listOf(
        if (name == "recording") action("stop", "结束", "STOP") else action("reset", "重置", "RESET"),
        action("toggle_timer", if (running) "暂停" else "继续", if (running) "PAUSE" else "PLAY", true),
    )

    private fun media(index: Int, playing: Boolean, position: Long, now: Long): SeedlingActivity =
        card("media", SeedlingKind.MEDIA, "MUSIC", tracks[index], now,
            SeedlingExpanded(template = SeedlingTemplate.MEDIA, title = tracks[index], subtitle = "演示歌单",
                playing = playing, durationMs = TRACK_DURATION, positionMs = position.coerceIn(0L, TRACK_DURATION),
                positionAtElapsedMs = now, playbackSpeed = if (playing) 1f else 0f, actions = listOf(
                    action("prev", "上一首", "SKIP_PREV"),
                    action("play_pause", if (playing) "暂停" else "播放", if (playing) "PAUSE" else "PLAY", true),
                    action("next", "下一首", "SKIP_NEXT"),
                ),
            ),
        ).let { it.copy(compact = it.compact.copy(trailing = SeedlingElement.Waveform(playing))) }
}
