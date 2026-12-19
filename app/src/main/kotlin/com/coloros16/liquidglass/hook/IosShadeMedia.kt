package com.coloros16.liquidglass.hook

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.coloros16.liquidglass.log.Lg
import kotlin.math.roundToInt

// 卡片只承载会话内容和控制，玻璃由面板统一绘制。
internal class IosShadeMedia(context: Context, val changed: () -> Unit) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).roundToInt()
    private val main = Handler(Looper.getMainLooper())
    private val sessions = LinkedHashMap<MediaSession.Token, Session>()
    private var manager: MediaSessionManager? = null
    private var selected: Session? = null
    val available: Boolean get() = selected != null
    private var duration = 0L
    private var aggregated = false
    private var artworkSource: MediaMetadata? = null
    private val listener = MediaSessionManager.OnActiveSessionsChangedListener { sync(it.orEmpty()) }

    private val cover = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dp(9).toFloat())
            }
        }
    }
    private val source = ImageView(context)
    private val title = label(15, 255).apply { typeface = Typeface.DEFAULT_BOLD }
    private val artist = label(12, 202)
    private val total = label(10, 215).apply { gravity = Gravity.CENTER }
    private val elapsed = Chronometer(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10f)
        setTextColor(0xd7ffffff.toInt())
        gravity = Gravity.CENTER
        setOnChronometerTickListener { updateProgress() }
    }
    private val track = object : View(context) {
        val brush = Paint(Paint.ANTI_ALIAS_FLAG)
        var progress = 0f
        override fun onDraw(canvas: Canvas) {
            val r = height / 2f
            brush.color = 0x52ffffff
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, brush)
            brush.color = Color.WHITE
            canvas.drawRoundRect(0f, 0f, width * progress, height.toFloat(), r, r, brush)
        }
    }
    private val previous = Control(-1)
    private val toggle = Control(0)
    private val next = Control(1)

    init {
        fun place(view: View, width: Int, height: Int, x: Int, y: Int, end: Int = 0) {
            addView(view, LayoutParams(if (width < 0) -1 else dp(width), dp(height),
                Gravity.LEFT or Gravity.TOP).apply {
                leftMargin = dp(x)
                topMargin = dp(y)
                rightMargin = dp(end)
            })
        }
        place(cover, 44, 44, 16, 12)
        place(title, -1, 23, 71, 12, 48)
        place(artist, -1, 19, 71, 34, 48)
        addView(source, LayoutParams(dp(23), dp(23), Gravity.RIGHT or Gravity.TOP).apply {
            rightMargin = dp(16)
            topMargin = dp(19)
        })
        place(elapsed, 50, 20, 6, 61)
        addView(total, LayoutParams(dp(50), dp(20), Gravity.RIGHT or Gravity.TOP).apply {
            topMargin = dp(61)
            rightMargin = dp(6)
        })
        place(track, -1, 4, 57, 69, 57)
        for (button in listOf(previous, toggle, next)) {
            addView(button, LayoutParams(dp(48), dp(48), Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply {
                bottomMargin = dp(3)
            })
        }
    }

    private fun label(size: Int, alpha: Int) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size.toFloat())
        setTextColor(Color.argb(alpha, 255, 255, 255))
        gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }

    fun open() {
        if (manager != null) return
        runCatching {
            val service = context.getSystemService(MediaSessionManager::class.java)
            manager = service
            service.addOnActiveSessionsChangedListener(listener, null, main)
            sync(service.getActiveSessions(null))
        }.onFailure {
            close()
            Lg.w(IosNotificationCenterHook.TAG, "media unavailable ${it.javaClass.simpleName}")
        }
    }

    fun close() {
        val service = manager
        manager = null
        runCatching { service?.removeOnActiveSessionsChangedListener(listener) }
        for (session in sessions.values) session.release()
        sessions.clear()
        selected = null
        clearMedia()
    }

    private fun clearMedia() {
        elapsed.stop()
        artworkSource = null
        cover.setImageDrawable(null)
        source.setImageDrawable(null)
        title.text = null
        artist.text = null
        duration = 0L
    }

    private fun sync(controllers: List<MediaController>) {
        if (manager == null) return
        val old = LinkedHashMap(sessions)
        sessions.clear()
        for (controller in controllers) {
            val token = controller.sessionToken
            if (sessions.containsKey(token)) continue
            val existing = old.remove(token)
            val session = existing ?: Session(controller)
            if (existing == null) {
                try {
                    session.attach()
                } catch (_: Throwable) {
                    session.release()
                    continue
                }
            }
            sessions[token] = session
        }
        old.values.forEach { it.release() }
        render()
    }

    private inner class Session(val controller: MediaController) : MediaController.Callback() {
        var state: PlaybackState? = null
        var metadata: MediaMetadata? = null
        var local = false

        fun attach() {
            controller.registerCallback(this, main)
            state = controller.playbackState
            metadata = controller.metadata
            local = controller.playbackInfo?.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL
        }

        fun release() { runCatching { controller.unregisterCallback(this) } }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            this.state = state
            render()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            this.metadata = metadata
            render()
        }

        override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) {
            local = info.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL
            render()
        }

        override fun onSessionDestroyed() {
            if (sessions[controller.sessionToken] !== this) return
            sessions.remove(controller.sessionToken)
            release()
            render()
        }

        fun name() = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            ?: metadata?.description?.title?.toString()?.takeIf { it.isNotBlank() }
    }

    // 会话切换按系统顺序选择，优先正在本机播放的曲目。
    private fun render() {
        if (manager == null) return
        val hadMedia = available
        runCatching {
            val visible = sessions.values.filter { it.local && it.name() != null }
            selected = visible.firstOrNull { it.state?.state == PlaybackState.STATE_PLAYING }
                ?: visible.firstOrNull { it.state?.state == PlaybackState.STATE_PAUSED }
            val session = selected
            if (session == null) clearMedia() else bind(session)
        }.onFailure {
            selected = null
            clearMedia()
            Lg.w(IosNotificationCenterHook.TAG, "media bind failed ${it.javaClass.simpleName}")
        }
        if (available != hadMedia) {
            Lg.i(IosNotificationCenterHook.TAG, "media available=$available")
            changed()
        }
    }

    private fun bind(session: Session) {
        val metadata = session.metadata ?: return
        val state = session.state ?: return
        if (artworkSource !== metadata) {
            artworkSource = metadata
            title.text = session.name()
            artist.text = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: metadata.description.subtitle
            val art = metadata.description.iconBitmap?.takeIf { !it.isRecycled && it.width <= 4096 && it.height <= 4096 }
            val icon = runCatching { context.packageManager.getApplicationIcon(session.controller.packageName) }.getOrNull()
            if (art != null) cover.setImageBitmap(art) else cover.setImageDrawable(icon)
            source.setImageDrawable(if (art == null) null else icon)
        }
        val playing = state.state == PlaybackState.STATE_PLAYING
        toggle.contentDescription = if (playing) "暂停" else "播放"
        toggle.playing = playing
        previous.allow(state.actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L)
        next.allow(state.actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L)
        val primary = if (playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY
        toggle.allow(state.actions and (primary or PlaybackState.ACTION_PLAY_PAUSE) != 0L)
        duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val showProgress = duration > 0 && state.position >= 0
        val visible = if (showProgress) VISIBLE else INVISIBLE
        elapsed.visibility = visible
        total.visibility = visible
        track.visibility = visible
        if (showProgress) {
            total.text = DateUtils.formatElapsedTime(duration / 1000)
            updateProgress()
        }
        syncClock()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        aggregated = isVisible
        syncClock()
    }

    private fun syncClock() {
        val state = selected?.state
        if (aggregated && elapsed.visibility == VISIBLE && state?.state == PlaybackState.STATE_PLAYING) {
            elapsed.base = SystemClock.elapsedRealtime() - state.position
            elapsed.start()
        } else elapsed.stop()
    }

    // 只用会话事件缓存的播放锚点更新进度，不重复查询媒体服务。
    private fun updateProgress() {
        val state = selected?.state ?: return
        if (duration <= 0 || state.position < 0L) return
        val delta = if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0)
            (SystemClock.elapsedRealtime() - state.lastPositionUpdateTime).coerceAtLeast(0) else 0L
        val now = (state.position + (delta * state.playbackSpeed.toDouble()).toLong()).coerceIn(0L, duration)
        elapsed.text = DateUtils.formatElapsedTime(now / 1000)
        track.progress = now.toFloat() / duration
        track.invalidate()
    }

    private inner class Control(private val direction: Int) : View(this@IosShadeMedia.context) {
        private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
        private val triangle = Path().apply {
            moveTo(-6f, -8f)
            lineTo(7f, 0f)
            lineTo(-6f, 8f)
            close()
        }
        var playing = false

        init {
            translationX = dp(66) * direction.toFloat()
            contentDescription = when (direction) { -1 -> "上一首"; 1 -> "下一首"; else -> "播放" }
            isFocusable = true
            setOnClickListener {
                val session = selected ?: return@setOnClickListener
                if (!isEnabled || !session.local || !isShown) return@setOnClickListener
                runCatching {
                    val transport = session.controller.transportControls
                    when (direction) {
                        -1 -> transport.skipToPrevious()
                        1 -> transport.skipToNext()
                        else -> if (playing) transport.pause() else transport.play()
                    }
                }.onFailure { Lg.w(IosNotificationCenterHook.TAG, "media command unavailable ${it.javaClass.simpleName}") }
            }
        }

        fun allow(supported: Boolean) {
            isEnabled = supported
            alpha = if (supported) 1f else .36f
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.translate(width / 2f, height / 2f)
            val scale = density * if (isPressed) .91f else 1f
            canvas.scale(if (direction < 0) -scale else scale, scale)
            brush.color = Color.WHITE
            if (direction != 0) {
                canvas.translate(-2f, 0f)
                canvas.drawPath(triangle, brush)
                canvas.drawRoundRect(6f, -8f, 9f, 8f, 1f, 1f, brush)
            } else {
                brush.color = 0x47ffffff
                canvas.drawCircle(0f, 0f, 19f, brush)
                brush.color = Color.WHITE
                if (playing) {
                    canvas.drawRoundRect(-7f, -8f, -2f, 8f, 1.5f, 1.5f, brush)
                    canvas.drawRoundRect(2f, -8f, 7f, 8f, 1.5f, 1.5f, brush)
                } else canvas.drawPath(triangle, brush)
            }
        }
    }
}
