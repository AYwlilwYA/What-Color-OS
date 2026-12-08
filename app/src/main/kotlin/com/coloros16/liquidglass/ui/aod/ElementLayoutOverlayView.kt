package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.coloros16.liquidglass.engine.edit.EditSurface
import com.coloros16.liquidglass.engine.edit.ElementLayout
import com.coloros16.liquidglass.engine.edit.ElementOffset
import com.coloros16.liquidglass.engine.edit.ElementSpec
import kotlin.math.abs

/**
 * 元素布局编辑层：在只读预览上叠元素选框，拖拽只改归一化偏移。
 *
 * 几何取注册表默认中心/尺寸，控件外部可注入真实基值中心（场景锚点），
 * 选框因此与渲染位置对齐；夹取与存储复用 [ElementLayout]，不在 UI 另写一套。
 */
class ElementLayoutOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        fun onElementSelected(id: String)
        fun onElementMoved(id: String, offset: ElementOffset)
        fun onElementMoveEnded(id: String, offset: ElementOffset)
    }

    var listener: Listener? = null

    var surface: EditSurface = EditSurface.AOD

    /** 已接渲染消费的元素；未接的只画灰框不可拖。 */
    var enabledIds: Set<String> = emptySet()

    private var specs: List<ElementSpec> = emptyList()
    private var offsets: Map<String, ElementOffset> = emptyMap()

    /** 真实基值中心（归一化）；缺省回落到注册表默认中心。 */
    var baseCenter: ((String) -> Pair<Float, Float>?)? = null

    /** 手机框像素区域：归一化中心与拖拽位移都以它换算；缺省回落整个控件。 */
    var contentRect: RectF? = null

    var selectedId: String? = null
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12f * density
        textAlign = Paint.Align.LEFT
        color = 0xFFFFFFFF.toInt()
    }
    private val labelPlate = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC1B6BFF.toInt()
    }
    private val blue = context.getColor(com.coloros16.liquidglass.R.color.lg_blued_ink)
    private val rect = RectF()
    private val labelRect = RectF()

    private var dragging = false
    private var pressedId: String? = null
    private var downX = 0f
    private var downY = 0f
    private var startOffset = ElementOffset.ZERO
    private var moved = false

    fun setSpecs(value: List<ElementSpec>, current: Map<String, ElementOffset>) {
        specs = value
        offsets = current
        if (value.none { it.id == selectedId }) selectedId = value.firstOrNull()?.id
        invalidate()
    }

    fun updateOffset(id: String, offset: ElementOffset) {
        offsets = offsets + (id to offset)
        invalidate()
    }

    fun offsetOf(id: String): ElementOffset = offsets[id] ?: ElementOffset.ZERO

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        for (spec in specs) {
            val enabled = spec.id in enabledIds
            val selected = spec.id == selectedId
            val r = rectOf(spec, w, h) ?: continue
            if (selected) {
                fill.color = 0x223D8BFF
                canvas.drawRoundRect(r, dp(10f), dp(10f), fill)
                line.color = blue
                line.strokeWidth = dp(1.6f)
                line.pathEffect = null
                canvas.drawRoundRect(r, dp(10f), dp(10f), line)
                drawLabel(canvas, spec.label + (if (enabled) "" else " · 未接"), r)
            } else {
                line.color = if (enabled) 0x66FFFFFF else 0x26FFFFFF
                line.strokeWidth = dp(1f)
                line.pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(4f)), 0f)
                canvas.drawRoundRect(r, dp(10f), dp(10f), line)
                line.pathEffect = null
            }
        }
    }

    private fun drawLabel(canvas: Canvas, text: String, box: RectF) {
        val padH = dp(7f)
        val padV = dp(4f)
        val tw = labelPaint.measureText(text)
        val fm = labelPaint.fontMetrics
        val th = fm.descent - fm.ascent
        var left = box.left
        var top = box.top - th - padV * 2f - dp(4f)
        if (top < 0f) top = box.top + dp(4f)
        if (left + tw + padH * 2f > width) left = width - tw - padH * 2f
        labelRect.set(left, top, left + tw + padH * 2f, top + th + padV * 2f)
        canvas.drawRoundRect(labelRect, dp(6f), dp(6f), labelPlate)
        canvas.drawText(text, labelRect.left + padH, labelRect.top + padV - fm.ascent, labelPaint)
    }

    private fun rectOf(spec: ElementSpec, w: Float, h: Float): RectF? {
        val base = baseCenter?.invoke(spec.id)
        val cx = (base?.first ?: spec.defaultCx) + offsetOf(spec.id).dx
        val cy = (base?.second ?: spec.defaultCy) + offsetOf(spec.id).dy
        val halfW = spec.defaultW * 0.5f
        val halfH = spec.defaultH * 0.5f
        val a = area(w, h)
        rect.set(
            a.left + (cx - halfW) * a.width(),
            a.top + (cy - halfH) * a.height(),
            a.left + (cx + halfW) * a.width(),
            a.top + (cy + halfH) * a.height(),
        )
        return rect
    }

    /** 归一化换算区域：有手机框就按手机框，没有才回落整个控件。 */
    private fun area(w: Float, h: Float): RectF {
        val c = contentRect
        return if (c != null && c.width() > 0f && c.height() > 0f) c else viewArea.apply { set(0f, 0f, w, h) }
    }

    private val viewArea = RectF()

    /** 选框重叠时优先选中项：chip 选中时钟后，点在重叠区也应拖时钟而不是被大框抢走。 */
    private fun hit(x: Float, y: Float): ElementSpec? {
        val w = width.toFloat()
        val h = height.toFloat()
        val selected = specs.firstOrNull { it.id == selectedId }
        if (selected != null && rectOf(selected, w, h)?.contains(x, y) == true) return selected
        for (spec in specs.asReversed()) {
            val r = rectOf(spec, w, h) ?: continue
            if (r.contains(x, y)) return spec
        }
        return null
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val spec = hit(event.x, event.y) ?: return false
                selectedId = spec.id
                listener?.onElementSelected(spec.id)
                pressedId = spec.id
                dragging = spec.id in enabledIds
                moved = false
                downX = event.x
                downY = event.y
                startOffset = offsetOf(spec.id)
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val id = pressedId ?: return false
                if (!dragging) return true
                val dx = event.x - downX
                val dy = event.y - downY
                if (!moved && abs(dx) + abs(dy) > touchSlop) moved = true
                if (!moved) return true
                val spec = specs.firstOrNull { it.id == id } ?: return true
                val a = area(width.toFloat(), height.toFloat())
                val raw = ElementOffset(
                    startOffset.dx + dx / a.width().coerceAtLeast(1f),
                    startOffset.dy + dy / a.height().coerceAtLeast(1f),
                )
                val fixed = ElementLayout.clampOffset(spec, raw)
                updateOffset(id, fixed)
                listener?.onElementMoved(id, fixed)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val id = pressedId ?: return false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (dragging && moved) listener?.onElementMoveEnded(id, offsetOf(id))
                pressedId = null
                dragging = false
                moved = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun dp(value: Float): Float = value * density
}
