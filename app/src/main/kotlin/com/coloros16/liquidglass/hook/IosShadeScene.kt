package com.coloros16.liquidglass.hook

import android.app.KeyguardManager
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
import com.coloros16.liquidglass.hook.aod.ExtraPillActions
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.ui.aod.ClockGlassShader
import com.coloros16.liquidglass.ui.aod.ClockGlyphPainter
import com.coloros16.liquidglass.ui.aod.ClockTypefaces
import com.coloros16.liquidglass.ui.aod.PillGlyphPainter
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
    private val backdrop = Curtain(context, api)
    private val torch = Shortcut(context, PillType.FLASHLIGHT)
    private val camera = Shortcut(context, PillType.CAMERA)
    private val nativeTitle = mutableSetOf<View>()
    private val hidden = mutableSetOf<View>()
    private val rowBounds = Rect()
    val wallpaper: Bitmap? get() = backdrop.wallpaper
    private var lastLargeClock: Boolean? = null
    private var original = stack.translationY
    private var written = Float.NaN
    private var originalAlpha = stack.alpha
    private var writtenAlpha = Float.NaN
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
        last?.let { applyFrame(it) }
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
        stack.addOnLayoutChangeListener(layout)
        find(host, "split_shade_status_bar")?.let { header ->
            for (name in listOf("clock", "date")) find(header, name)?.let { nativeTitle.add(it) }
        }
        find(host, "settings_button_container")?.let { header ->
            for (name in listOf("qs_footer_clock", "oplus_date")) find(header, name)?.let { nativeTitle.add(it) }
        }
        context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_SCREEN_OFF)
        }, Context.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
        AodWorldLayer.ensureWallpaper {
            backdrop.postInvalidate()
            torch.postInvalidate()
            camera.postInvalidate()
        }
    }

    private fun find(view: View, name: String): View? {
        val id = view.resources.getIdentifier(name, "id", "com.android.systemui")
        return if (id != 0) view.findViewById(id) else null
    }

    // 只在大钟接管期间隐藏系统标题，恢复时不覆盖系统自己的隐藏状态。
    private fun setLargeClock(show: Boolean) {
        if (show) {
            for (v in nativeTitle) if (v.visibility == View.VISIBLE) {
                hidden.add(v)
                v.visibility = View.INVISIBLE
            }
        } else if (hidden.isNotEmpty()) {
            for (v in hidden) if (v.visibility == View.INVISIBLE) v.visibility = View.VISIBLE
            hidden.clear()
        }
    }

    fun applyFrame(frame: IosNotificationMotion.Frame) {
        if (closed) return
        last = frame
        val dy = host.height * frame.offset
        backdrop.translationY = dy
        backdrop.frame = frame
        if (frame.wallpaper < 1f) backdrop.wallpaper = null
        if (stack.translationY != written) original = stack.translationY
        if (stack.alpha != writtenAlpha) originalAlpha = stack.alpha
        var top = Float.MAX_VALUE
        var bottom = 0f
        var rows = 0
        for (i in 0 until stack.childCount) {
            val row = stack.getChildAt(i) ?: continue
            if (row.visibility != View.VISIBLE || row.height == 0 || row.alpha <= 0f) continue
            // 通知行的绘制矩形已包含位移、实际高度及顶部裁剪。
            row.getDrawingRect(rowBounds)
            if (rowBounds.isEmpty) continue
            val origin = row.top + stack.top + original
            top = minOf(top, origin + rowBounds.top)
            bottom = maxOf(bottom, origin + rowBounds.bottom)
            if (row.javaClass.simpleName.endsWith("NotificationRow")) rows++
        }
        val delta = IosNotificationMotion.notificationOffset(host.height, top, bottom, frame.offset)
        written = original + delta
        writtenAlpha = originalAlpha * frame.notifications
        stack.translationY = written
        stack.alpha = writtenAlpha
        val firstTop = if (bottom > top) top + delta - dy else host.height * 0.48f
        val largeClock = IosNotificationMotion.largeClock(host.height, firstTop, rows)
        backdrop.clockLimit = if (largeClock) firstTop else 0f
        setLargeClock(largeClock && frame.clock > 0f && !backdrop.failed)
        if (frame.interactive && largeClock != lastLargeClock) {
            lastLargeClock = largeClock
            Lg.i(IosNotificationCenterHook.TAG, "layout large=$largeClock rows=$rows first=$firstTop titles=${nativeTitle.size}")
        }
        backdrop.invalidate()
        val controlsFit = bottom <= top || bottom + delta - dy < host.height - 100 * density
        fun sync(button: Shortcut) {
            if (button.reveal != frame.wallpaper) {
                button.reveal = frame.wallpaper
                button.invalidate()
            }
            button.translationY = dy
            button.alpha = IosNotificationMotion.buttonAlpha(frame, controlsFit)
            button.isEnabled = controlsFit && frame.interactive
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
        host.removeOnAttachStateChangeListener(this)
        stack.removeOnLayoutChangeListener(layout)
        if (receiverRegistered) runCatching { context.unregisterReceiver(receiver) }
        if (stack.translationY == written) stack.translationY = original
        if (stack.alpha == writtenAlpha) stack.alpha = originalAlpha
        setLargeClock(false)
        backdrop.wallpaper = null
        for (v in listOf(backdrop, torch, camera)) {
            v.visibility = View.INVISIBLE
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (v.parent === host) host.removeView(v)
            }
        }
    }

    override fun onViewAttachedToWindow(v: View) = Unit
    override fun onViewDetachedFromWindow(v: View) = close()

    private class Curtain(context: Context, api: XposedInterface) : View(context) {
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
            if (failed || f.wallpaper <= 0f) return
            val w = width.toFloat()
            val h = height.toFloat()
            val save = canvas.save()
            try {
                val image = AodWorldLayer.wallpaperOrNull() ?: WallpaperEffectHook.latestFrame()?.takeIf { !it.isRecycled }
                if (image != null) {
                    val z = maxOf(w / image.width, h / image.height)
                    val dx = (w - image.width * z) / 2f
                    val dy = (h - image.height * z) / 2f
                    rect.set(dx, dy, w - dx, h - dy)
                    paint.alpha = (255 * f.wallpaper).toInt()
                    canvas.drawBitmap(image, null, rect, paint)
                }
                canvas.drawARGB(((if (image == null) 96 else 40) * f.wallpaper).toInt(), 0, 0, 0)
                val settled = image?.takeIf { f.wallpaper >= 1f }
                val entering = wallpaper == null && settled != null
                wallpaper = settled
                if (entering) BlurDrawHook.refreshShadeText()
                if (f.clock <= 0f || clockLimit <= 0f) return
                val top = maxOf(h * 0.112f, 52f * resources.displayMetrics.density)
                val limit = minOf(clockLimit - 12f * resources.displayMetrics.density, 0.48f * h)
                val space = limit - top
                if (space < 58f * resources.displayMetrics.density) return
                val sx = settings.clockStretchX
                val sy = settings.clockStretchY
                val measure = ClockGlyphPainter.measureTime(textPaint, 100f, time, face, style.letterSpacing, sx)
                val size = minOf(w * .30f * settings.clockScale, w * 89f / measure[0].coerceAtLeast(1f),
                    (space - .069f * w) * 93f / (measure[1] * sy).coerceAtLeast(1f))
                if (size <= 0f) return
                val half = measure[0] * size / 200f
                val cx = (w * settings.clockX).coerceIn(half, w - half)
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
                wallpaper = null
                Lg.w(IosNotificationCenterHook.TAG, "paint ${failure.javaClass.simpleName}")
            } finally {
                canvas.restoreToCount(save)
            }
        }
    }

    private class Shortcut(context: Context, val type: PillType) : View(context) {
        var reveal = 0f
        private val lens = ShortcutSurface.Lens()
        private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
            strokeCap = Paint.Cap.ROUND
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val rect = RectF()
        init {
            contentDescription = if (type == PillType.CAMERA) "相机" else "手电筒"
            setOnClickListener {
                if (isEnabled && isShown && !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
                    ExtraPillActions.perform(context, type.id)
            }
        }

        override fun onDraw(canvas: Canvas) {
            val r = width / 2f
            val host = parent as? View
            val image = AodWorldLayer.wallpaperOrNull() ?: WallpaperEffectHook.latestFrame()
            val glass = host != null && lens.draw(canvas, image, left, top, width, host.width, host.height, reveal)
            ShortcutSurface.draw(canvas, brush, r, r, r, false, if (isPressed) 1f else 0f, glass = glass)
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            PillGlyphPainter.draw(canvas, rect, type.id, resources.displayMetrics.density, line, fill)
        }
    }
}
