package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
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
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlin.math.roundToInt

internal class AodSketchPad(private val context: Context, value: String) {
    private val lines = AodSketch.decode(value).toMutableList()
    private val history = mutableListOf<List<Stroke>>()
    private val redo = mutableListOf<List<Stroke>>()
    private var colorIndex = lines.lastOrNull()?.color ?: 1
    private var widthIndex = lines.lastOrNull()?.width ?: 1
    private val canvas = Board(context)
    private lateinit var save: TextView
    private lateinit var undo: TextView
    private lateinit var forward: TextView
    private lateinit var clear: TextView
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
                dialog.dismiss()
            }
        }.apply { setTextColor(0xFF80F3D3.toInt()) }
        panel.addView(canvas, -1, -2)
        val palette = row()
        val labels = listOf("白色", "薄荷绿", "蓝色", "紫色", "粉色", "金色")
        fun showColor() {
            for (i in labels.indices) {
                val dot = palette.getChildAt(i) as TextView
                dot.isSelected = i == colorIndex
                dot.text = if (dot.isSelected) "◉" else "●"
                dot.textSize = if (dot.isSelected) 30f else 24f
            }
        }
        labels.forEachIndexed { i, label ->
            button(palette, label) { colorIndex = i; showColor() }.apply {
                contentDescription = label
                setTextColor(AodSketch.colors[i])
            }
        }
        showColor()
        val actions = row()
        val widths = listOf("细笔", "中笔", "粗笔")
        button(actions, widths[widthIndex]) {
            widthIndex = (widthIndex + 1) % widths.size
            it.text = widths[widthIndex]
        }
        undo = button(actions, "撤销") { move(history, redo) }
        forward = button(actions, "重做") { move(redo, history) }
        clear = button(actions, "清空") {
            record()
            lines.clear()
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
        refresh()
    }

    private fun refresh() {
        fun TextView.enable(value: Boolean) {
            isEnabled = value
            alpha = if (value) 1f else .38f
        }
        save.enable(lines.isNotEmpty())
        clear.enable(lines.isNotEmpty())
        undo.enable(history.isNotEmpty())
        forward.enable(redo.isNotEmpty())
        canvas.invalidate()
    }

    private inner class Board(context: Context) : View(context) {
        private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()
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

        override fun onDraw(canvas: Canvas) {
            val saved = canvas.save()
            canvas.scale(width.toFloat() / AodSketch.SIDE, height.toFloat() / AodSketch.SIDE)
            fun drawLine(line: Stroke) {
                val first = line.points.firstOrNull() ?: return
                brush.color = AodSketch.colors[line.color]
                brush.strokeWidth = AodSketch.widths[line.width].toFloat()
                path.rewind()
                path.moveTo(first.x.toFloat(), first.y.toFloat())
                for (point in line.points) path.lineTo(point.x.toFloat(), point.y.toFloat())
                if (line.points.size == 1) canvas.drawPoint(first.x.toFloat(), first.y.toFloat(), brush)
                else canvas.drawPath(path, brush)
            }
            lines.forEach { drawLine(it) }
            currentStroke?.let { drawLine(it) }
            canvas.restoreToCount(saved)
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
            remaining--
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                parent.requestDisallowInterceptTouchEvent(true)
                pointer = event.getPointerId(0)
                remaining = if (lines.size >= AodSketch.MAX_STROKES) 0
                else AodSketch.MAX_POINTS - lines.sumOf { it.points.size }
                full = false
                current = mutableListOf()
                currentStroke = Stroke(colorIndex, widthIndex, checkNotNull(current))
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
                }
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
