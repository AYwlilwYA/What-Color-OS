package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.coloros16.liquidglass.R
import com.coloros16.liquidglass.engine.effect.SubjectMask
import com.coloros16.liquidglass.log.Lg
import java.util.ArrayDeque
import kotlin.math.max

/**
 * 特殊效果「自定义蒙版」画笔页。
 *
 * 白 = 效果生效、黑 = 排除；导出时按 alpha 当强度转成不透明灰度 PNG，
 * 经 [SpecialAssetRepository] 写 prefs 供 hook 读取。
 */
object EffectMaskEditor {

    private const val TAG = "LgMaskEditor"

    /** 编辑画布宽度：与蒙版上限一致，避免二次缩放。 */
    private const val EDIT_WIDTH = SpecialAssetRepository.MASK_MAX_WIDTH

    fun show(context: Context, onSaved: (name: String) -> Unit) {
        val canvas = MaskCanvas(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(
            canvas,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        val hint = TextView(context).apply {
            text = context.getString(R.string.settings_aod_mask_hint)
            textSize = 12f
            setTextColor(0x99FFFFFF.toInt())
            setPadding(dp(context, 16f), dp(context, 6f), dp(context, 16f), 0)
        }
        root.addView(hint)
        val sizeBar = SeekBar(context).apply {
            max = 36
            progress = 10
        }
        root.addView(sizeBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        sizeBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                canvas.brushRadius = dp(context, 4f + progress).toFloat()
            }

            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })
        canvas.brushRadius = dp(context, 14f).toFloat()

        val modeRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val actionRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(modeRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(actionRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.settings_aod_mask_edit)
            .setView(root)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        fun addButton(row: LinearLayout, textRes: Int, onClick: () -> Unit) {
            row.addView(
                TextView(context).apply {
                    text = context.getString(textRes)
                    textSize = 13.5f
                    gravity = Gravity.CENTER
                    setTextColor(0xFFE7EDF4.toInt())
                    setPadding(dp(context, 4f), dp(context, 12f), dp(context, 4f), dp(context, 12f))
                    isClickable = true
                    setOnClickListener { onClick() }
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
        }

        addButton(modeRow, R.string.settings_aod_mask_brush) { canvas.mode = MaskCanvas.Mode.BRUSH }
        addButton(modeRow, R.string.settings_aod_mask_erase) { canvas.mode = MaskCanvas.Mode.ERASE }
        addButton(modeRow, R.string.settings_aod_mask_box) { canvas.mode = MaskCanvas.Mode.BOX }
        addButton(modeRow, R.string.settings_aod_mask_auto) { applySubject(context, canvas, null) }
        addButton(actionRow, R.string.settings_aod_mask_undo) { canvas.undo() }
        addButton(actionRow, R.string.settings_aod_mask_clear) { canvas.clear() }
        addButton(actionRow, R.string.settings_aod_mask_save) {
            val mask = canvas.exportMask() ?: return@addButton
            val name = "mask-${System.currentTimeMillis()}"
            val asset = SpecialAssetRepository.writeMask(context, name, mask)
            mask.recycle()
            if (asset == null) {
                Toast.makeText(context, R.string.settings_aod_mask_save_failed, Toast.LENGTH_SHORT).show()
                Lg.w(TAG, "mask save failed")
            } else {
                Lg.i(TAG, "mask saved name=${asset.name} rev=${asset.rev}")
                onSaved(asset.name)
                dialog.dismiss()
            }
        }

        canvas.onBoxSelected = { rect ->
            applySubject(context, canvas, rect)
        }

        dialog.setOnShowListener {
            loadBackground(context, canvas)
        }
        dialog.show()
    }

    private fun loadBackground(context: Context, canvas: MaskCanvas) {
        Thread {
            val bitmap = try {
                val wm = android.app.WallpaperManager.getInstance(context)
                val lockId = runCatching { wm.getWallpaperId(android.app.WallpaperManager.FLAG_LOCK) }.getOrDefault(-1)
                val flag = if (lockId > 0) android.app.WallpaperManager.FLAG_LOCK else android.app.WallpaperManager.FLAG_SYSTEM
                wm.getDrawable(flag)?.let { drawable ->
                    val w = drawable.intrinsicWidth.coerceAtLeast(1)
                    val h = drawable.intrinsicHeight.coerceAtLeast(1)
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                        drawable.setBounds(0, 0, w, h)
                        drawable.draw(Canvas(it))
                    }
                }
            } catch (t: Throwable) {
                Lg.w(TAG, "mask background load failed", t)
                null
            }
            if (bitmap != null) {
                canvas.post {
                    canvas.setBackground(bitmap, EDIT_WIDTH)
                    loadInitialMask(context, canvas)
                }
            }
        }.apply { name = "mask-editor-bg"; isDaemon = true }.start()
    }

    private fun loadInitialMask(context: Context, canvas: MaskCanvas) {
        val asset = SpecialAssetRepository.readMask(context) ?: return
        try {
            val bytes = Base64.decode(asset.png, Base64.NO_WRAP)
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
            canvas.setInitialMask(bitmap)
            bitmap.recycle()
        } catch (t: Throwable) {
            Lg.w(TAG, "mask initial decode failed", t)
        }
    }

    /** 自动识别 / 框选识别：跑设备抠图，把主体写成白色。 */
    private fun applySubject(context: Context, canvas: MaskCanvas, rect: RectF?) {
        val base = canvas.editSource() ?: run {
            Toast.makeText(context, R.string.settings_aod_mask_bg_missing, Toast.LENGTH_SHORT).show()
            return
        }
        val size = canvas.editSize()
        AiunitMattingSource.ensureInstalled(context)
        if (!SubjectMaskProvider.installed()) {
            Toast.makeText(context, R.string.settings_aod_mask_auto_unavailable, Toast.LENGTH_SHORT).show()
            Lg.i(TAG, "subject mask source absent")
            return
        }
        Toast.makeText(context, R.string.settings_aod_mask_recognizing, Toast.LENGTH_SHORT).show()
        val handler = Handler(Looper.getMainLooper())
        Thread {
            val mask = runCatching { SubjectMaskProvider.maskFor(base, size.first, size.second) }.getOrElse {
                Lg.w(TAG, "subject mask failed ${it.javaClass.simpleName}:${it.message}")
                null
            }
            handler.post {
                if (mask == null) {
                    Toast.makeText(context, R.string.settings_aod_mask_auto_unavailable, Toast.LENGTH_SHORT).show()
                } else {
                    canvas.applySubjectMask(mask, rect)
                    Lg.i(TAG, "subject mask applied ${mask.width}x${mask.height} rect=$rect")
                }
            }
        }.apply { name = "mask-subject"; isDaemon = true }.start()
    }

    private fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density).toInt()

    /**
     * 蒙版画布：底图 + 半透明白色蒙版；画笔/擦除/框选三种模式。
     */
    class MaskCanvas(context: Context) : View(context) {

        enum class Mode { BRUSH, ERASE, BOX }

        var mode: Mode = Mode.BRUSH
        var brushRadius: Float = 24f
        var onBoxSelected: ((RectF) -> Unit)? = null

        private var source: Bitmap? = null
        private var editW = 0
        private var editH = 0
        private var mask: Bitmap? = null
        private val imageRect = RectF()
        private val undoStack = ArrayDeque<Bitmap>()
        private val snapshotPaint = Paint()
        private val brushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
        private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = 110 }
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * context.resources.displayMetrics.density
            color = 0xFFFFC46B.toInt()
        }

        private var lastX = 0f
        private var lastY = 0f
        private var downX = 0f
        private var downY = 0f
        private var drawing = false

        fun setBackground(bitmap: Bitmap, maxWidth: Int) {
            source?.recycle()
            val w = bitmap.width.coerceAtMost(maxWidth)
            val h = (bitmap.height.toFloat() * w / bitmap.width).toInt().coerceAtLeast(1)
            val scaled = if (w != bitmap.width || h != bitmap.height) {
                Bitmap.createScaledBitmap(bitmap, w, h, true)
            } else {
                bitmap
            }
            if (scaled !== bitmap) bitmap.recycle()
            source = scaled
            editW = scaled.width
            editH = scaled.height
            mask?.recycle()
            mask = Bitmap.createBitmap(editW, editH, Bitmap.Config.ARGB_8888)
            undoStack.clear()
            computeImageRect()
            invalidate()
        }

        fun editSource(): Bitmap? = source
        fun editSize(): Pair<Int, Int> = editW to editH

        fun setInitialMask(opaque: Bitmap) {
            if (editW <= 0 || editH <= 0) return
            val scaled = Bitmap.createScaledBitmap(opaque, editW, editH, true)
            val pixels = IntArray(editW * editH)
            scaled.getPixels(pixels, 0, editW, 0, 0, editW, editH)
            if (scaled !== opaque) scaled.recycle()
            for (i in pixels.indices) {
                val c = pixels[i]
                val lum = ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
                pixels[i] = (lum shl 24) or 0x00FFFFFF
            }
            mask?.recycle()
            mask = Bitmap.createBitmap(pixels, editW, editH, Bitmap.Config.ARGB_8888)
            undoStack.clear()
            invalidate()
        }

        fun applySubjectMask(subject: SubjectMask, rect: RectF?) {
            val m = mask ?: return
            pushUndo()
            val fitted = subject.resampled(editW, editH)
            val pixels = IntArray(editW * editH)
            m.getPixels(pixels, 0, editW, 0, 0, editW, editH)
            val left = rect?.left?.times(editW)?.toInt()?.coerceIn(0, editW) ?: 0
            val top = rect?.top?.times(editH)?.toInt()?.coerceIn(0, editH) ?: 0
            val right = rect?.right?.times(editW)?.toInt()?.coerceIn(0, editW) ?: editW
            val bottom = rect?.bottom?.times(editH)?.toInt()?.coerceIn(0, editH) ?: editH
            for (y in top until bottom) {
                for (x in left until right) {
                    val i = y * editW + x
                    val a = fitted.alpha[i].toInt() and 0xFF
                    if (a > pixels[i] ushr 24) {
                        pixels[i] = (a shl 24) or 0x00FFFFFF
                    }
                }
            }
            mask?.recycle()
            mask = Bitmap.createBitmap(pixels, editW, editH, Bitmap.Config.ARGB_8888)
            invalidate()
        }

        fun clear() {
            pushUndo()
            mask?.eraseColor(Color.TRANSPARENT)
            invalidate()
        }

        fun undo() {
            val last = undoStack.pollLast() ?: return
            mask?.recycle()
            mask = last
            invalidate()
        }

        /** 导出：alpha 当强度，RGB=强度、alpha=255 的不透明灰度图。 */
        fun exportMask(): Bitmap? {
            val m = mask ?: return null
            val pixels = IntArray(editW * editH)
            m.getPixels(pixels, 0, editW, 0, 0, editW, editH)
            for (i in pixels.indices) {
                val lum = pixels[i] ushr 24
                pixels[i] = (0xFF shl 24) or (lum shl 16) or (lum shl 8) or lum
            }
            return Bitmap.createBitmap(pixels, editW, editH, Bitmap.Config.ARGB_8888)
        }

        private fun computeImageRect() {
            if (editW <= 0 || editH <= 0 || width <= 0 || height <= 0) return
            val scale = minOf(width.toFloat() / editW, height.toFloat() / editH)
            val w = editW * scale
            val h = editH * scale
            imageRect.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
        }

        private fun toEditX(x: Float): Float =
            if (imageRect.width() <= 0f) 0f else (x - imageRect.left) / imageRect.width() * editW

        private fun toEditY(y: Float): Float =
            if (imageRect.height() <= 0f) 0f else (y - imageRect.top) / imageRect.height() * editH

        private fun pushUndo() {
            val m = mask ?: return
            undoStack.addLast(m.copy(Bitmap.Config.ARGB_8888, true))
            while (undoStack.size > 4) undoStack.pollFirst()?.recycle()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            computeImageRect()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawColor(0xFF14171C.toInt())
            val bg = source ?: return
            if (imageRect.width() <= 0f) return
            canvas.drawBitmap(bg, null, imageRect, bgPaint)
            mask?.let { canvas.drawBitmap(it, null, imageRect, overlayPaint) }
            if (drawing && mode == Mode.BOX) {
                canvas.drawRect(
                    minOf(downX, lastX),
                    minOf(downY, lastY),
                    max(downX, lastX),
                    max(downY, lastY),
                    boxPaint,
                )
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (source == null || mask == null || imageRect.width() <= 0f) return false
            val x = event.x
            val y = event.y
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = x
                    downY = y
                    lastX = x
                    lastY = y
                    if (mode == Mode.BOX) {
                        drawing = true
                    } else {
                        pushUndo()
                        drawing = true
                        drawSegment(x, y, x, y)
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!drawing) return false
                    when (mode) {
                        Mode.BOX -> {
                            lastX = x
                            lastY = y
                            invalidate()
                        }
                        else -> {
                            drawSegment(lastX, lastY, x, y)
                            lastX = x
                            lastY = y
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!drawing) return false
                    drawing = false
                    if (mode == Mode.BOX) {
                        val l = minOf(downX, x)
                        val t = minOf(downY, y)
                        val r = max(downX, x)
                        val b = max(downY, y)
                        invalidate()
                        if (r - l > 8f && b - t > 8f) {
                            onBoxSelected?.invoke(
                                RectF(
                                    ((l - imageRect.left) / imageRect.width()).coerceIn(0f, 1f),
                                    ((t - imageRect.top) / imageRect.height()).coerceIn(0f, 1f),
                                    ((r - imageRect.left) / imageRect.width()).coerceIn(0f, 1f),
                                    ((b - imageRect.top) / imageRect.height()).coerceIn(0f, 1f),
                                ),
                            )
                        }
                    }
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        private fun drawSegment(fromX: Float, fromY: Float, toX: Float, toY: Float) {
            val m = mask ?: return
            val paint = if (mode == Mode.ERASE) erasePaint else brushPaint
            paint.strokeWidth = brushRadius * 2f / imageRect.width() * editW
            val c = Canvas(m)
            c.drawLine(toEditX(fromX), toEditY(fromY), toEditX(toX), toEditY(toY), paint)
            invalidate()
        }
    }
}
