package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.coloros16.liquidglass.engine.AodSketch
import com.coloros16.liquidglass.engine.AodSketch.Dot
import com.coloros16.liquidglass.engine.AodSketch.Stroke
import com.coloros16.liquidglass.engine.AodSketchInk
import com.coloros16.liquidglass.engine.HandPaintGeometry
import com.coloros16.liquidglass.engine.HandPaintSilk
import com.coloros16.liquidglass.engine.HandPaintTimeline
import com.coloros16.liquidglass.log.Lg
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlin.math.roundToInt

internal class AodSketchPad(private val context: Context, value: String) {
    private val lines = AodSketch.decode(value).toMutableList()
    private val history = mutableListOf<List<Stroke>>()
    private val redo = mutableListOf<List<Stroke>>()
    private val lastInk = lines.lastOrNull()?.takeIf { it.pattern != 0 }
    private var patternIndex = lastInk?.pattern ?: 1
    private var colorIndex = lastInk?.color ?: 4
    private var widthIndex = lastInk?.width ?: 0
    private val canvas = Board(context)
    private lateinit var save: TextView
    private lateinit var undo: TextView
    private lateinit var forward: TextView
    private lateinit var clear: TextView
    private lateinit var replay: TextView
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()

    fun show(onSave: (String) -> Unit) {
        val dialog = BottomSheetDialog(context)
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
            setBackgroundColor(0xFF17181C.toInt())
        }
        fun row() = LinearLayout(context).also { panel.addView(it, -1, dp(48)) }
        fun button(parent: LinearLayout, label: String, press: (TextView) -> Unit) =
            TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 15f
                setTextColor(0xFFF6F8FF.toInt())
                isFocusable = true
                setOnClickListener { press(this) }
                parent.addView(this, LinearLayout.LayoutParams(0, -1, 1f))
            }
        val title = row()
        button(title, "取消") { dialog.dismiss() }
        button(title, "手绘息屏") {}.apply { isClickable = false; isFocusable = false }
        save = button(title, "保存") {
            if (lines.isNotEmpty()) {
                onSave(AodSketch.encode(lines))
                Lg.i("AodPreview", "handpaint saved strokes=${lines.size} pattern=$patternIndex")
                dialog.dismiss()
            }
        }.apply { setTextColor(0xFF80F3D3.toInt()) }
        panel.addView(canvas, -1, -2)
        val palette = row().apply { gravity = Gravity.CENTER }
        val labels = listOf("白色", "粉橙", "橙金", "金黄", "黄绿", "青蓝", "蓝紫", "紫灰", "银灰")
        fun showColor() {
            for (i in labels.indices) {
                val dot = palette.getChildAt(i) as TextView
                dot.isSelected = i == colorIndex
                val tint = AodSketchInk.palette[i]
                val size = dp(if (dot.isSelected) 28 else 22)
                val swatch = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(tint.base or 0xFF000000.toInt(), tint.light or 0xFF000000.toInt())).apply {
                    shape = GradientDrawable.OVAL
                    setSize(size, size)
                    if (dot.isSelected) setStroke(dp(2), 0xFFFFFFFF.toInt())
                }
                dot.setCompoundDrawablesWithIntrinsicBounds(null, swatch, null, null)
            }
        }
        labels.forEachIndexed { i, label ->
            button(palette, "") { colorIndex = i; showColor() }.apply {
                contentDescription = label
                textSize = 0f
            }
        }
        showColor()
        val shapes = listOf("五瓣", "六芒", "三角", "镜像", "自由", "双环", "四叠", "三瓣", "旋花", "万花筒")
        val choices = mutableListOf<TextView>()
        fun showShape() {
            choices.forEachIndexed { i, item ->
                item.isSelected = i + 1 == patternIndex
                item.setTextColor(if (item.isSelected) 0xFF80F3D3.toInt() else 0xFFC8CAD2.toInt())
                item.background = if (item.isSelected) GradientDrawable().apply {
                    setColor(0x243CE2AE)
                    cornerRadius = dp(16).toFloat()
                } else null
            }
        }
        for (group in shapes.chunked(5)) {
            val strip = row()
            group.forEach { name ->
                val pattern = choices.size + 1
                choices.add(button(strip, name) { patternIndex = pattern; showShape() })
            }
        }
        showShape()
        val actions = row()
        val widths = listOf("细笔", "中笔", "粗笔")
        button(actions, widths[widthIndex]) {
            widthIndex = (widthIndex + 1) % widths.size
            it.text = widths[widthIndex]
        }
        undo = button(actions, "撤销") { move(history, redo) }
        forward = button(actions, "重做") { move(redo, history) }
        replay = button(actions, "回放") { canvas.replay() }
        clear = button(actions, "清空") {
            record()
            lines.clear()
            canvas.reset()
            refresh()
        }
        refresh()
        dialog.setContentView(ScrollView(context).apply { addView(panel) })
        dialog.behavior.isDraggable = false
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.show()
    }

    private fun record() {
        if (history.size >= 48) history.removeAt(0)
        history.add(lines.toList())
        redo.clear()
    }

    private fun move(source: MutableList<List<Stroke>>, dest: MutableList<List<Stroke>>) {
        if (source.isEmpty()) return
        dest.add(lines.toList())
        lines.clear()
        lines.addAll(source.removeAt(source.lastIndex))
        canvas.reset()
        refresh()
    }

    private fun refresh() {
        fun TextView.enable(value: Boolean) {
            isEnabled = value
            alpha = if (value) 1f else .38f
        }
        save.enable(lines.isNotEmpty())
        clear.enable(lines.isNotEmpty())
        replay.enable(lines.isNotEmpty())
        undo.enable(history.isNotEmpty())
        forward.enable(redo.isNotEmpty())
        canvas.invalidate()
    }

    private inner class Board(context: Context) : View(context) {
        private var renderer: HandPaintRenderer? = null
        private val play = HandPaintTimeline.Play()
        private var base = emptyList<HandPaintSilk>()
        private var pen: AodSketchInk.Pen? = null
        private var drawn = 0
        private val finished = mutableListOf<Pair<HandPaintSilk, Int>>()
        private var current: MutableList<Dot>? = null
        private var pointer = -1
        private var remaining = 0
        private var full = false
        private var currentStroke: Stroke? = null

        init {
            contentDescription = "手绘画板"
            background = GradientDrawable().apply {
                setColor(0xFF000000.toInt())
                cornerRadius = dp(18).toFloat()
            }
            clipToOutline = true
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val side = MeasureSpec.getSize(widthMeasureSpec)
            setMeasuredDimension(side, side)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            reset()
        }

        fun reset() {
            play.reset()
            renderer?.clearEditor()
            base = AodSketch.silks(lines)
            finished.clear()
            drawn = 0
            invalidate()
        }

        fun replay() {
            reset()
            HandPaintTimeline.start(play, 1, SystemClock.uptimeMillis(),
                base.sumOf { it.points.size }, HandPaintGeometry.totalFrames(base))
            Lg.i("AodPreview", "handpaint editor replay strokes=${base.size} dur=${play.durationMs}ms")
        }

        override fun onDraw(canvas: Canvas) {
            val r = renderer ?: HandPaintRenderer(HandPaintRenderer.sideFor(width, height)).also { renderer = it }
            if (base.isNotEmpty()) {
                val t = if (play.running) HandPaintTimeline.progressAt(play, SystemClock.uptimeMillis()) else 1f
                r.advance(1, base, t)
                if (t < 1f || r.pending() > 0) postInvalidateOnAnimation()
                else {
                    base = emptyList()
                    play.reset()
                }
            }
            for ((silk, from) in finished) r.appendStroke(silk, from)
            finished.clear()
            pen?.let { drawn = r.appendStroke(it.current(), drawn) }
            r.present(canvas, 0f, 0f, width.toFloat(), 1f)
        }

        override fun onDetachedFromWindow() {
            play.reset()
            pen = null
            current = null
            currentStroke = null
            pointer = -1
            finished.clear()
            base = emptyList()
            renderer?.close()
            renderer = null
            super.onDetachedFromWindow()
        }

        private fun point(x: Float, y: Float) {
            val points = current ?: return
            val dot = Dot((x * AodSketch.SIDE / width).roundToInt().coerceIn(0, AodSketch.SIDE),
                (y * AodSketch.SIDE / height).roundToInt().coerceIn(0, AodSketch.SIDE))
            val last = points.lastOrNull()
            if (last != null && (dot.x - last.x) * (dot.x - last.x) +
                (dot.y - last.y) * (dot.y - last.y) < 9) return
            if (remaining == 0) {
                if (!full) Toast.makeText(context, "画板已满，可撤销后继续", Toast.LENGTH_SHORT).show()
                full = true
                return
            }
            points.add(dot)
            pen?.add(dot)
            remaining--
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                if (play.running) reset()
                parent.requestDisallowInterceptTouchEvent(true)
                pointer = event.getPointerId(0)
                remaining = if (lines.size >= AodSketch.MAX_STROKES) 0
                else AodSketch.MAX_POINTS - lines.sumOf { it.points.size }
                full = false
                current = mutableListOf()
                currentStroke = Stroke(colorIndex, widthIndex, checkNotNull(current), patternIndex)
                pen = AodSketchInk.Pen(patternIndex, colorIndex, widthIndex)
                drawn = 0
            }
            val index = event.findPointerIndex(pointer)
            val finish = action == MotionEvent.ACTION_UP ||
                (action == MotionEvent.ACTION_POINTER_UP && event.actionIndex == index)
            if (index >= 0 && (finish || action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_DOWN)) {
                for (h in 0 until event.historySize) point(event.getHistoricalX(index, h), event.getHistoricalY(index, h))
                point(event.getX(index), event.getY(index))
                invalidate()
            }
            if (finish || action == MotionEvent.ACTION_CANCEL) {
                if (finish) currentStroke?.takeIf { it.points.isNotEmpty() }?.let {
                    record()
                    lines.add(it)
                    pen?.let { brush -> finished.add(brush.finish(lines.lastIndex, 3) to drawn) }
                }
                pen = null
                if (!finish) reset()
                current = null
                currentStroke = null
                pointer = -1
                parent.requestDisallowInterceptTouchEvent(false)
                refresh()
            }
            return true
        }
    }
}
