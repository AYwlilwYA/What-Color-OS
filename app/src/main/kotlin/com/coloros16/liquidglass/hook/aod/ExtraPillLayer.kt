package com.coloros16.liquidglass.hook.aod

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import com.coloros16.liquidglass.engine.edit.EditLayoutSolver
import com.coloros16.liquidglass.engine.edit.ExtraPillMath
import com.coloros16.liquidglass.engine.edit.LockLayoutSettings
import com.coloros16.liquidglass.engine.edit.PillPlacement
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.ui.aod.PillGlyphPainter

/**
 * 大丸自绘层：系统底部只有 start/end 两槽，第 3 个起的快捷入口由本层补画并接管点击。
 *
 * 视觉与系统两槽对齐（深色玻璃圆盘 + 白色图标），命中只认圆内，圆外一律返回 false
 * 让事件继续落到下层系统按钮。
 */
class ExtraPillLayer(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    private val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = PLATE_COLOR
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = RING_COLOR
    }
    private val glyphStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
        strokeCap = Paint.Cap.ROUND
        color = GLYPH_COLOR
    }
    private val glyphFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = GLYPH_COLOR
    }

    private val rect = EditLayoutSolver.Rect()
    private val box = RectF()
    private var pills: List<PillPlacement> = emptyList()
    private var contentKey: List<String> = emptyList()
    private var contentOf: (String) -> String = { it }
    private var downPill: PillPlacement? = null
    private var lastLogAt = 0L

    /** 点击回调：动作分派在调用方。 */
    var onTap: ((PillPlacement) -> Unit)? = null

    init {
        isClickable = true
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    /** 由挂载方写入自绘槽位；空列表即整层不画也不吃事件。 */
    fun bind(settings: LockLayoutSettings?, contentOf: (String) -> String = { it }) {
        val next = if (settings == null) emptyList() else ExtraPillMath.extras(settings.pills())
        this.contentOf = contentOf
        // 只换内容不换槽位时也要重画，否则图标停在旧内容
        val key = next.map { contentOf(it.typeId) }
        if (next == pills && key == contentKey) return
        pills = next
        contentKey = key
        downPill = null
        invalidate()
    }

    fun release() {
        if (pills.isEmpty()) return
        pills = emptyList()
        contentKey = emptyList()
        downPill = null
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val host = parent as? View
        val w = host?.width?.takeIf { it > 0 } ?: MeasureSpec.getSize(widthMeasureSpec)
        val h = host?.height?.takeIf { it > 0 } ?: MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        if (pills.isEmpty()) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val traced = StringBuilder()
        for (pill in pills) {
            if (!EditLayoutSolver.pillRect(pill, w, h, rect)) continue
            val r = rect.width / 2f
            canvas.drawCircle(rect.centerX, rect.centerY, r, plate)
            canvas.drawCircle(rect.centerX, rect.centerY, r, ring)
            box.set(rect.left, rect.top, rect.right, rect.bottom)
            PillGlyphPainter.draw(canvas, box, contentOf(pill.typeId), density, glyphStroke, glyphFill)
            traced.append(pill.typeId).append('=').append(contentOf(pill.typeId)).append('@')
                .append(rect.centerX.toInt()).append(',').append(rect.centerY.toInt()).append(' ')
        }
        if (traced.isNotEmpty()) logThrottled("pill-extra-slots", traced.toString())
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.toFloat()
        val h = height.toFloat()
        if (pills.isEmpty() || w <= 0f || h <= 0f) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = ExtraPillMath.hit(pills, event.x, event.y, w, h, rect) ?: return false
                downPill = hit
                return true
            }
            MotionEvent.ACTION_MOVE -> return downPill != null
            MotionEvent.ACTION_UP -> {
                val down = downPill ?: return false
                downPill = null
                val up = ExtraPillMath.hit(pills, event.x, event.y, w, h, rect)
                if (up === down) onTap?.invoke(down)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                downPill = null
                return false
            }
        }
        return false
    }

    private fun logThrottled(key: String, msg: String) {
        val now = SystemClock.uptimeMillis()
        if (now - lastLogAt < THROTTLE_MS) return
        lastLogAt = now
        Lg.i(TAG, "$key: $msg")
    }

    private companion object {
        const val TAG = "LgExtraPill"
        const val PLATE_COLOR = 0x33000000
        const val RING_COLOR = 0x1FFFFFFF
        const val GLYPH_COLOR = 0xE6FFFFFF.toInt()
        const val THROTTLE_MS = 2000L
    }
}
