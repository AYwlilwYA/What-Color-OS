package com.coloros16.liquidglass.ui.aod

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.coloros16.liquidglass.R
import com.coloros16.liquidglass.engine.effect.RasterMediaSlots
import com.coloros16.liquidglass.log.Lg
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 光栅图片独立设置页：封面 / 光栅图 1 / 光栅图 2 三个槽位，各自可选图、裁剪、旋转 90°、清除。
 *
 * 数据经 [RasterMediaRepository] 落本地并同步框架存储，hook 侧按同一份文本取图。
 */
class AodRasterMediaBinder(
    private val activity: Activity,
    private val root: View,
    private val pick: (slot: String) -> Unit,
) {

    private companion object {
        const val TAG = "LgRasterMedia"
    }

    private val density = activity.resources.displayMetrics.density
    private val ink100 = activity.getColor(R.color.lg_ink_100)
    private val ink300 = activity.getColor(R.color.lg_ink_300)
    private val ink400 = activity.getColor(R.color.lg_ink_400)
    private val brass = activity.getColor(R.color.lg_brass)

    private var container: LinearLayout? = null
    private var media = RasterMediaSlots.Media()

    fun bind() {
        val box = root.findViewById<LinearLayout>(R.id.aodSettingsContainer)
        if (box == null) {
            Lg.w(TAG, "media page missing container")
            return
        }
        container = box
        media = RasterMediaRepository.read(activity)
        rebuild()
        Lg.i(TAG, "media page cover=${!media.cover.isNullOrEmpty()} img1=${!media.img1.isNullOrEmpty()} img2=${!media.img2.isNullOrEmpty()}")
    }

    fun refresh() = bind()

    /** 相册导入并裁剪完成后回填一个槽位。 */
    fun put(slot: String, base64: String?) {
        media = RasterMediaRepository.withSlot(media, slot, base64)
        persist()
    }

    /** 外部裁剪结果：编码后落到该槽位，位图由本方法回收。 */
    fun accept(slot: String, bitmap: Bitmap) = saveBitmap(slot, bitmap)

    private fun rebuild() {
        val box = container ?: return
        box.removeAllViews()
        box.addView(groupHead(R.string.settings_aod_raster_media))
        val plate = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_plate)
        }
        plate.addView(noteRow(R.string.settings_aod_raster_note))
        for (slot in listOf(
            RasterMediaSlots.SLOT_COVER,
            RasterMediaSlots.SLOT_IMG1,
            RasterMediaSlots.SLOT_IMG2,
        )) {
            plate.addView(slotCard(slot))
        }
        box.addView(
            plate,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
    }

    private fun slotCard(slot: String): View {
        val value = RasterMediaRepository.valueOf(media, slot)
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val title = TextView(activity).apply {
            text = activity.getString(slotTitle(slot))
            setTextColor(ink100)
            textSize = 15f
        }
        card.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val thumb = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0x1FFFFFFF)
        }
        body.addView(
            thumb,
            LinearLayout.LayoutParams(dp(64), dp(112)).apply { marginEnd = dp(14) },
        )
        val side = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val status = TextView(activity).apply {
            text = activity.getString(
                if (value.isNullOrEmpty()) R.string.settings_aod_raster_empty else R.string.settings_aod_raster_set,
            )
            setTextColor(ink400)
            textSize = 13f
        }
        side.addView(status)
        val actions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        actions.addView(
            actionText(R.string.settings_aod_raster_pick, accent = true) { pick(slot) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(4) },
        )
        if (!value.isNullOrEmpty()) {
            actions.addView(actionText(R.string.settings_aod_raster_crop) { startCrop(slot) })
            actions.addView(actionText(R.string.settings_aod_raster_rotate) { rotate(slot) })
            actions.addView(actionText(R.string.settings_aod_raster_clear) { put(slot, null) })
        }
        side.addView(actions)
        body.addView(side, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        if (!value.isNullOrEmpty()) loadThumb(thumb, value)
        return card
    }

    /** 缩略图后台解码，避免三张大图卡住页面。 */
    private fun loadThumb(view: ImageView, base64: String) {
        Thread({
            val bitmap = RasterMediaRepository.decode(base64)
            activity.runOnUiThread {
                if (bitmap != null) view.setImageBitmap(bitmap)
            }
        }, "raster-thumb").apply { isDaemon = true }.start()
    }

    private fun startCrop(slot: String) {
        val value = RasterMediaRepository.valueOf(media, slot)
        if (value.isNullOrEmpty()) {
            toast(R.string.settings_aod_raster_pick_first)
            return
        }
        Thread({
            val bitmap = RasterMediaRepository.decode(value)
            activity.runOnUiThread {
                if (bitmap == null) {
                    toast(R.string.settings_aod_raster_failed)
                    return@runOnUiThread
                }
                RasterCropDialog.show(activity, bitmap, screenAspect()) { cropped ->
                    saveBitmap(slot, cropped)
                }
            }
        }, "raster-crop-open").apply { isDaemon = true }.start()
    }

    private fun rotate(slot: String) {
        val value = RasterMediaRepository.valueOf(media, slot)
        if (value.isNullOrEmpty()) {
            toast(R.string.settings_aod_raster_pick_first)
            return
        }
        Thread({
            val bitmap = RasterMediaRepository.decode(value)
            val encoded = if (bitmap == null) null else
                RasterMediaRepository.encode(RasterMediaRepository.rotate(bitmap))
            activity.runOnUiThread {
                if (encoded == null) toast(R.string.settings_aod_raster_failed) else put(slot, encoded)
            }
        }, "raster-rotate").apply { isDaemon = true }.start()
    }

    /** 裁剪结果编码落盘：编码在后台线程做，写完再刷新卡片。 */
    private fun saveBitmap(slot: String, bitmap: Bitmap) {
        Thread({
            val encoded = RasterMediaRepository.encode(bitmap)
            bitmap.recycle()
            activity.runOnUiThread {
                if (encoded == null) toast(R.string.settings_aod_raster_failed) else put(slot, encoded)
            }
        }, "raster-encode").apply { isDaemon = true }.start()
    }

    private fun persist() {
        val target = media
        Thread({
            val synced = RasterMediaRepository.write(activity, target)
            activity.runOnUiThread {
                toast(if (synced) R.string.settings_aod_raster_saved else R.string.settings_aod_raster_local_only)
                rebuild()
            }
        }, "raster-save").apply { isDaemon = true }.start()
    }

    private fun slotTitle(slot: String): Int = when (slot) {
        RasterMediaSlots.SLOT_COVER -> R.string.settings_aod_raster_slot_cover
        RasterMediaSlots.SLOT_IMG1 -> R.string.settings_aod_raster_slot_img1
        else -> R.string.settings_aod_raster_slot_img2
    }

    /** 裁剪框与锁屏同比例：取当前屏幕宽高比。 */
    private fun screenAspect(): Float {
        val metrics = activity.resources.displayMetrics
        if (metrics.widthPixels <= 0 || metrics.heightPixels <= 0) return 1080f / 2376f
        return metrics.widthPixels.toFloat() / metrics.heightPixels.toFloat()
    }

    private fun groupHead(res: Int): TextView = TextView(activity).apply {
        text = activity.getString(res)
        setTextColor(ink400)
        textSize = 13f
        setPadding(dp(4), dp(16), dp(4), dp(8))
    }

    private fun noteRow(res: Int): TextView = TextView(activity).apply {
        text = activity.getString(res)
        setTextColor(ink400)
        textSize = 13f
        setPadding(dp(16), dp(12), dp(16), dp(12))
    }

    private fun actionText(res: Int, accent: Boolean = false, onClick: () -> Unit): TextView =
        TextView(activity).apply {
            text = activity.getString(res)
            setTextColor(if (accent) brass else ink300)
            textSize = 14f
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener { onClick() }
        }

    private fun toast(res: Int) {
        Toast.makeText(activity, res, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * density).roundToInt()
}

/** 光栅裁剪对话框：固定屏幕比例框，拖动/双指缩放，可旋转 90°。 */
object RasterCropDialog {

    fun show(activity: Activity, source: Bitmap, aspect: Float, onDone: (Bitmap) -> Unit) {
        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        var current = source
        var taken = false

        val crop = RasterCropView(activity, aspect)
        crop.setSource(current)

        val rootView = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12))
        }
        rootView.addView(
            crop,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(activity, 12), 0, 0)
        }
        bar.addView(button(activity, R.string.settings_aod_raster_rotate) {
            current = RasterMediaRepository.rotate(current)
            crop.setSource(current)
        })
        bar.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(button(activity, R.string.settings_aod_raster_crop_cancel) { dialog.dismiss() })
        bar.addView(button(activity, R.string.settings_aod_raster_crop_confirm, accent = true) {
            val cropped = crop.crop(RasterMediaRepository.MAX_WIDTH)
            if (cropped != null) {
                taken = true
                dialog.dismiss()
                onDone(cropped)
            }
        })
        rootView.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialog.setOnDismissListener {
            if (!taken && !current.isRecycled) current.recycle()
        }
        dialog.setContentView(rootView)
        dialog.show()
    }

    private fun button(activity: Activity, res: Int, accent: Boolean = false, onClick: () -> Unit): TextView =
        TextView(activity).apply {
            text = activity.getString(res)
            setTextColor(if (accent) activity.getColor(R.color.lg_brass) else Color.WHITE)
            textSize = 15f
            setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8))
            setOnClickListener { onClick() }
        }

    private fun dp(activity: Activity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).roundToInt()
}

/**
 * 裁剪画布：固定比例取景框内拖动/缩放图片，确认时按取景框像素产出一张裁剪图。
 */
class RasterCropView(context: Context, private val cropAspect: Float) : View(context) {

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
        color = 0x66FFFFFF
    }
    private val matrix = Matrix()

    private var source: Bitmap? = null
    private var scale = 1f
    private var minScale = 1f
    private var dx = 0f
    private var dy = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val bmp = source ?: return false
            val next = (scale * detector.scaleFactor).coerceAtLeast(minScale)
            val factor = next / scale
            dx = detector.focusX - (detector.focusX - dx) * factor
            dy = detector.focusY - (detector.focusY - dy) * factor
            scale = next
            clamp(bmp)
            invalidate()
            return true
        }
    })

    fun setSource(bitmap: Bitmap) {
        source = bitmap
        resetTransform()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val availW = MeasureSpec.getSize(widthMeasureSpec)
        val availH = MeasureSpec.getSize(heightMeasureSpec)
        var w = availW
        var h = (w / cropAspect).roundToInt()
        if (h > availH) {
            h = availH
            w = (h * cropAspect).roundToInt()
        }
        setMeasuredDimension(w.coerceAtLeast(1), h.coerceAtLeast(1))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        resetTransform()
    }

    private fun resetTransform() {
        val bmp = source ?: return
        if (width <= 0 || height <= 0 || bmp.width <= 0 || bmp.height <= 0) return
        minScale = max(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
        scale = minScale
        dx = (width - bmp.width * scale) / 2f
        dy = (height - bmp.height * scale) / 2f
        clamp(bmp)
    }

    private fun clamp(bmp: Bitmap) {
        minScale = max(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
        scale = scale.coerceAtLeast(minScale)
        val dispW = bmp.width * scale
        val dispH = bmp.height * scale
        dx = dx.coerceIn(width - dispW, 0f)
        dy = dy.coerceIn(height - dispH, 0f)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaler.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                dragging = true
            }
            MotionEvent.ACTION_MOVE -> if (dragging && !scaler.isInProgress && event.pointerCount == 1) {
                dx += event.x - lastX
                dy += event.y - lastY
                lastX = event.x
                lastY = event.y
                source?.let { clamp(it) }
                invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN -> dragging = false
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL,
            -> dragging = false
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = source ?: return
        matrix.setScale(scale, scale)
        matrix.postTranslate(dx, dy)
        canvas.drawBitmap(bmp, matrix, paint)
        canvas.drawRect(0.5f, 0.5f, width - 0.5f, height - 0.5f, border)
    }

    /** 取景框内像素裁剪并缩到 [maxWidth]；无图或失败返回 null。 */
    fun crop(maxWidth: Int): Bitmap? {
        val bmp = source ?: return null
        if (width <= 0 || height <= 0 || scale <= 0f) return null
        val display = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        val inverse = Matrix()
        if (!display.invert(inverse)) return null
        val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        inverse.mapRect(rect)
        val left = rect.left.roundToInt().coerceIn(0, bmp.width - 1)
        val top = rect.top.roundToInt().coerceIn(0, bmp.height - 1)
        val right = rect.right.roundToInt().coerceIn(left + 1, bmp.width)
        val bottom = rect.bottom.roundToInt().coerceIn(top + 1, bmp.height)
        val cropW = right - left
        val cropH = bottom - top
        val targetW = min(maxWidth, cropW).coerceAtLeast(1)
        val targetH = (cropH.toFloat() * targetW / cropW).roundToInt().coerceAtLeast(1)
        return try {
            val cropped = Bitmap.createBitmap(bmp, left, top, cropW, cropH)
            val scaled = Bitmap.createScaledBitmap(cropped, targetW, targetH, true)
            if (scaled !== cropped) cropped.recycle()
            scaled
        } catch (t: Throwable) {
            Lg.w("LgRasterMedia", "crop failed", t)
            null
        }
    }
}
