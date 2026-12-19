package com.coloros16.liquidglass.hook

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.coloros16.liquidglass.config.LayoutConfigStore
import com.coloros16.liquidglass.engine.IosNotificationMotion
import com.coloros16.liquidglass.engine.edit.ClockInfo
import com.coloros16.liquidglass.engine.edit.PillType
import com.coloros16.liquidglass.hook.aod.AodWorldLayer
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.ui.aod.ClockGlassShader
import com.coloros16.liquidglass.ui.aod.ClockGlyphPainter
import com.coloros16.liquidglass.ui.aod.ClockTypefaces
import io.github.libxposed.api.XposedInterface
import java.util.Date
import java.util.Locale

internal class IosShadeScene(
    val host: FrameLayout,
    private val stack: ViewGroup,
    api: XposedInterface,
) : View.OnAttachStateChangeListener {
    private val context = host.context
    private val density = host.resources.displayMetrics.density
    val windowRoot = runCatching { View::class.java.getMethod("getViewRootImpl").invoke(host) }.getOrNull()
    var restoreBlur: (() -> Unit)? = null
    private val backdrop = Curtain(context, api) { close() }
    private val torch = IosShadeShortcut(context, PillType.FLASHLIGHT) { backdrop.wallpaper }
    private val camera = IosShadeShortcut(context, PillType.CAMERA) { backdrop.wallpaper }
    private val media = IosShadeMedia(context) { refreshLayout() }
    private val mediaHost = object : FrameLayout(context) {
        var ready = false
        override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean =
            ready && super.dispatchTouchEvent(event)
    }
    private val nativeTitle = mutableSetOf<View>()
    private val hidden = mutableSetOf<View>()
    private val scrims = mutableMapOf<View, Float>()
    private val rowBounds = Rect()
    val wallpaper: Bitmap? get() = backdrop.wallpaper
    private var logged = false
    private var original = stack.translationY
    private var written = Float.NaN
    private val originalAlpha = stack.transitionAlpha
    private var writtenAlpha = Float.NaN
    private val outline = stack.outlineProvider
    private val clip = stack.clipToOutline
    private val margins = stack.layoutParams as? ViewGroup.MarginLayoutParams
    private val topMargin = margins?.topMargin ?: 0
    private val bottomMargin = margins?.bottomMargin ?: 0
    private var topWritten = topMargin
    private var bottomWritten = bottomMargin
    private var layoutHeight = 0
    private var dimensions = IosNotificationMotion.layout(host.height, density, false)
    var closed = false
        private set
    private var receiverRegistered = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) close() else backdrop.refreshTime()
        }
    }
    private var last: IosNotificationMotion.Frame? = null
    private val layout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        if (host.width >= host.height) close()
        else if (host.height != layoutHeight) refreshLayout() else last?.let { applyFrame(it) }
    }

    fun open() {
        host.addOnAttachStateChangeListener(this)
        host.addView(backdrop, 0, FrameLayout.LayoutParams(-1, -1))
        val side = (54f * density).toInt()
        fun button(view: View, gravity: Int) {
            host.addView(view, FrameLayout.LayoutParams(side, side, Gravity.BOTTOM or gravity).apply {
                bottomMargin = (44 * density).toInt()
                leftMargin = (32 * density).toInt()
                rightMargin = leftMargin
            })
        }
        button(torch, Gravity.LEFT)
        button(camera, Gravity.RIGHT)
        mediaHost.addView(media, FrameLayout.LayoutParams(-1, -1))
        host.addView(mediaHost, FrameLayout.LayoutParams(-1, 0, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        for (name in listOf("split_shade_status_bar", "settings_button_container")) {
            find(host, name)?.let { nativeTitle.add(it) }
        }
        for (name in listOf("scrim_behind", "scrim_notifications")) {
            find(host.rootView, name)?.let { scrims[it] = it.transitionAlpha }
        }
        for (name in listOf("clear_all", "close_all", "ai_button")) {
            find(host, name)?.let { actions.add(it) }
        }
        context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_SCREEN_OFF)
        }, Context.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
        stack.outlineProvider = android.view.ViewOutlineProvider.BOUNDS
        stack.clipToOutline = true
        media.open()
        refreshLayout()
        stack.addOnLayoutChangeListener(layout)
        host.addOnLayoutChangeListener(layout)
        AodWorldLayer.ensureWallpaper { backdrop.postInvalidate() }
        BlurDrawHook.prepareShadeDrag()
    }

    private fun find(view: View, name: String): View? {
        val id = view.resources.getIdentifier(name, "id", "com.android.systemui")
        return if (id != 0) view.findViewById(id) else null
    }

    // 仅在尺寸或播放状态改变时为可滚动列表留出空间。
    private fun refreshLayout() {
        if (closed) return
        layoutHeight = host.height
        dimensions = IosNotificationMotion.layout(layoutHeight, density, media.available)
        backdrop.geometry = dimensions
        val radius = host.rootWindowInsets?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_LEFT)?.radius
        backdrop.corner = radius?.takeIf { it > 0 }?.toFloat() ?: 34f * density
        val params = mediaHost.layoutParams as FrameLayout.LayoutParams
        params.height = dimensions.mediaHeight
        params.width = (host.width * .9f).toInt()
        params.topMargin = dimensions.mediaTop
        mediaHost.layoutParams = params
        mediaHost.visibility = if (dimensions.mediaHeight > 0) View.VISIBLE else View.GONE
        if (margins != null && margins === stack.layoutParams) {
            topWritten = maxOf(topMargin, (layoutHeight * .135f).toInt())
            bottomWritten = maxOf(bottomMargin, layoutHeight - dimensions.listEnd)
            margins.topMargin = topWritten
            margins.bottomMargin = bottomWritten
            stack.layoutParams = margins
        }
        last?.let { applyFrame(it) }
    }

    fun onCleanFrame(duplicate: Boolean = false) {
        if (backdrop.needsFrame && (!duplicate || !backdrop.loggedSource)) backdrop.postInvalidateOnAnimation()
    }

    private val actions = mutableSetOf<View>()

    private fun conceal(v: View, hide: Boolean) {
        if (hide && v.visibility == View.VISIBLE) {
            hidden.add(v)
            v.visibility = View.INVISIBLE
        } else if (!hide && hidden.remove(v) && v.visibility == View.INVISIBLE) {
            v.visibility = View.VISIBLE
        }
    }

    private val drag = IosNotificationMotion.Drag()
    private var finger: Float? = null
    internal val scroll = IosShadeScroll(host, stack) { fraction -> finger = fraction }
    fun setClockScale(percent: Int) {
        backdrop.clockPercent = percent
        backdrop.invalidate()
    }

    private val settle = IosNotificationMotion.Settle()
    private var raw: IosNotificationMotion.Frame? = null
    private var tracking = false
    private var collapsing = false
    private var posted = false
    private val tick = Runnable {
        posted = false
        if (!closed) raw?.let { update(it, tracking, collapsing) }
    }

    fun update(frame: IosNotificationMotion.Frame, held: Boolean, closing: Boolean) {
        if (closed) return
        raw = frame
        tracking = held
        collapsing = closing
        val moving = settle.animating
        val now = android.os.SystemClock.uptimeMillis()
        val visual = drag.follow(frame, finger, held && !closing, now, settle.landed)
        val next = settle.resolve(visual, held, closing, now)
        if (!moving && settle.animating)
            Lg.i(IosNotificationCenterHook.TAG, "wall transition offset=${frame.offset} held=$held closing=$closing")
        applyFrame(next)
        if ((settle.animating || drag.settling) && !posted) {
            posted = true
            host.postOnAnimation(tick)
        }
    }

    private fun applyFrame(frame: IosNotificationMotion.Frame) {
        if (closed) return
        last = frame
        val dy = host.height * frame.offset
        backdrop.frame = frame
        backdrop.needsFrame = frame.wallpaper < 1f
        if (frame.wallpaper < 1f) backdrop.wallpaper = null
        for (v in nativeTitle) conceal(v, true)
        for (v in actions) conceal(v, !frame.interactive)
        for (v in scrims.keys) if (v.transitionAlpha != 0f) v.transitionAlpha = 0f
        if (stack.translationY != written) original = stack.translationY
        var top = Float.MAX_VALUE
        var bottom = 0f
        for (i in 0 until stack.childCount) {
            val row = stack.getChildAt(i) ?: continue
            if (row.visibility != View.VISIBLE || row.height == 0 || row.alpha <= 0f) continue
            row.getDrawingRect(rowBounds)
            if (rowBounds.isEmpty) continue
            val origin = row.top + stack.top + original
            top = minOf(top, origin + rowBounds.top)
            bottom = maxOf(bottom, origin + rowBounds.bottom)
        }
        val delta = IosNotificationMotion.notificationOffset(host.height, top, bottom, frame.offset, dimensions.listEnd)
        written = original + delta
        writtenAlpha = originalAlpha * frame.notifications
        stack.translationY = written
        scroll.update(frame.interactive, dimensions.listEnd)
        stack.transitionAlpha = writtenAlpha
        val firstTop = if (bottom > top) top + delta - dy else host.height * .45f
        backdrop.clockLimit = IosNotificationMotion.clockLimit(host.height, firstTop)
        if (frame.interactive && !logged) {
            logged = true
            Lg.i(IosNotificationCenterHook.TAG, "layout first=$firstTop titles=${nativeTitle.size} scrims=${scrims.size} media=${dimensions.mediaHeight}")
        }
        backdrop.invalidate()
        mediaHost.translationY = dy
        mediaHost.alpha = frame.notifications
        mediaHost.ready = frame.interactive
        mediaHost.importantForAccessibility = if (frame.interactive) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        fun sync(button: IosShadeShortcut) {
            button.translationY = dy
            button.alpha = frame.buttons
            button.isEnabled = frame.interactive
            button.isClickable = button.isEnabled
            button.importantForAccessibility = if (button.isEnabled) View.IMPORTANT_FOR_ACCESSIBILITY_YES
                else View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        sync(torch)
        sync(camera)
    }

    fun close() {
        if (closed) return
        closed = true
        scroll.close()
        host.removeCallbacks(tick)
        backdrop.needsFrame = false
        host.removeOnAttachStateChangeListener(this)
        stack.removeOnLayoutChangeListener(layout)
        host.removeOnLayoutChangeListener(layout)
        if (receiverRegistered) runCatching { context.unregisterReceiver(receiver) }
        media.close()
        if (stack.outlineProvider === android.view.ViewOutlineProvider.BOUNDS) {
            stack.outlineProvider = outline
            stack.clipToOutline = clip
        }
        if (stack.translationY == written) stack.translationY = original
        if (stack.transitionAlpha == writtenAlpha) stack.transitionAlpha = originalAlpha
        if (margins != null && margins === stack.layoutParams) {
            if (margins.topMargin == topWritten) margins.topMargin = topMargin
            if (margins.bottomMargin == bottomWritten) margins.bottomMargin = bottomMargin
            stack.layoutParams = margins
        }
        for (v in hidden) if (v.visibility == View.INVISIBLE) v.visibility = View.VISIBLE
        hidden.clear()
        for ((v, alpha) in scrims) if (v.transitionAlpha == 0f) v.transitionAlpha = alpha
        runCatching { restoreBlur?.invoke() }.onFailure {
            Lg.w(IosNotificationCenterHook.TAG, "restore depth ${it.javaClass.simpleName}")
        }
        restoreBlur = null
        backdrop.wallpaper = null
        for (v in listOf(backdrop, torch, camera, mediaHost)) {
            v.visibility = View.INVISIBLE
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (v.parent === host) host.removeView(v)
            }
        }
    }

    override fun onViewAttachedToWindow(v: View) = Unit
    override fun onViewDetachedFromWindow(v: View) = close()

    private class Curtain(context: Context, api: XposedInterface, val onFailure: () -> Unit) : View(context) {
        private val opened = android.os.SystemClock.uptimeMillis()
        private val glassLayer = IosShadeGlass(resources.displayMetrics.density)
        lateinit var geometry: IosNotificationMotion.Layout
        var corner = 0f
            set(value) { field = value; glassLayer.corner = value }
        @Volatile var needsFrame = true
        @Volatile var loggedSource = false
        private val settings = LayoutConfigStore.readLock(api)
        private val style = settings.clock
        private val face = ClockTypefaces.timeOf(context, style)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            color = Color.WHITE
            setShadowLayer(5f, 0f, 1f, 0x66000000)
        }
        private val textPaint = Paint(datePaint)
        private val rect = RectF()
        private var time = ""
        private var date = ""
        var frame: IosNotificationMotion.Frame? = null
        var clockLimit = 0f
        var clockPercent = 100
        private var loggedPercent = -1
        private var fadeSource: Bitmap? = null
        @Volatile var wallpaper: Bitmap? = null
        var failed = false
            private set

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            refreshTime()
        }

        fun refreshTime() {
            val now = Date()
            time = DateFormat.getTimeFormat(context).format(now)
            val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMEd")
            date = DateFormat.format(pattern, now).toString()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val f = frame ?: return
            if (failed || !::geometry.isInitialized) return
            val w = width.toFloat()
            val h = height.toFloat()
            val save = canvas.save()
            try {
                val image = AodWorldLayer.wallpaperOrNull() ?: WallpaperEffectHook.latestFrame()?.takeIf { !it.isRecycled }
                val source = if (f.wallpaper < 1f || image == null) IosNotificationCenterHook.background(width, height, opened) else null
                if (f.wallpaper == 0f) fadeSource = source
                if (f.wallpaper >= 1f) fadeSource = null
                if (f.wallpaper > 0f && f.wallpaper < 1f) {
                    val underlay = fadeSource?.takeUnless { it.isRecycled } ?: source
                    if (underlay != null) {
                        rect.set(0f, 0f, w, h)
                        paint.alpha = (255f * IosNotificationMotion.underlay(f.wallpaper)).toInt()
                        canvas.drawBitmap(underlay, null, rect, paint)
                    }
                }
                if (image != null && f.wallpaper > 0f) {
                    val z = maxOf(w / image.width, h / image.height)
                    val dx = (w - image.width * z) / 2f
                    val dy = (h - image.height * z) / 2f
                    rect.set(dx, dy, w - dx, h - dy)
                    paint.alpha = (255 * f.wallpaper).toInt()
                    canvas.drawBitmap(image, null, rect, paint)
                }
                if (f.wallpaper > 0f) canvas.drawARGB(((if (image == null) 96 else 40) * f.wallpaper).toInt(), 0, 0, 0)
                if (!loggedSource && source != null) {
                    loggedSource = true
                    Lg.i(IosNotificationCenterHook.TAG, "drag source=${source.width}x${source.height} offset=${f.offset}")
                }
                glassLayer.draw(canvas, w, h, f, geometry, source, image)
                val settled = image?.takeIf { f.wallpaper >= 1f }
                val entering = wallpaper == null && settled != null
                wallpaper = settled
                if (entering) BlurDrawHook.refreshShadeText()
                if (f.clock <= 0f || clockLimit <= 0f) return
                canvas.translate(0f, h * f.offset)
                val top = maxOf(minOf(h * .112f, clockLimit * .26f), 34f * resources.displayMetrics.density)
                val limit = minOf(clockLimit - 12f * resources.displayMetrics.density, 0.48f * h)
                val space = limit - top
                if (space < 58f * resources.displayMetrics.density) return
                val sx = settings.clockStretchX
                val sy = settings.clockStretchY
                val measure = ClockGlyphPainter.measureTime(textPaint, 100f, time, face, style.letterSpacing, sx)
                val maxSize = minOf(w * 89f / measure[0].coerceAtLeast(1f),
                    (space - .069f * w) * 93f / (measure[1] * sy).coerceAtLeast(1f))
                val size = IosNotificationMotion.clockSize(w * .30f * settings.clockScale, maxSize, clockPercent)
                if (size <= 0f) return
                if (loggedPercent != clockPercent && f.interactive) {
                    loggedPercent = clockPercent
                    Lg.i(IosNotificationCenterHook.TAG, "clock percent=$clockPercent px=$size limit=$maxSize")
                }
                val cx = w / 2f
                val cy = top + .069f * w + measure[1] * size * sy / 200f
                val layer = canvas.saveLayerAlpha(0f, top - .025f * w, w, limit, (255 * f.clock).toInt())
                datePaint.textSize = .044f * w
                canvas.drawText(date, w / 2f, top + .042f * w, datePaint)
                val tint = ClockGlassShader.tintOf(style.colorArgb, style.glassTint)
                val glass = if (image == null || !canvas.isHardwareAccelerated) null
                    else ClockGlassShader.glassOf(image, w, h, tint, size)
                ClockGlyphPainter.draw(canvas, cx, cy, size, time, "", style.colorArgb, Color.WHITE, face,
                    ClockTypefaces.date(), style.letterSpacing, ClockInfo.NONE, textPaint, datePaint, rect, 0f,
                    sx, sy, glass = glass)
                canvas.restoreToCount(layer)
            } catch (failure: Throwable) {
                failed = true
                post { onFailure() }
                wallpaper = null
                Lg.w(IosNotificationCenterHook.TAG, "paint ${failure.javaClass.simpleName}")
            } finally {
                canvas.restoreToCount(save)
            }
        }
    }

}
