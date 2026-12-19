package com.coloros16.liquidglass.hook.aod

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.View.MeasureSpec
import com.coloros16.liquidglass.engine.PaintOccupancy
import com.coloros16.liquidglass.engine.LockHeaderLayout
import com.coloros16.liquidglass.engine.edit.EditLayoutSolver
import com.coloros16.liquidglass.engine.edit.LockLayoutSettings
import com.coloros16.liquidglass.engine.edit.LockWidget
import com.coloros16.liquidglass.engine.edit.WidgetCatalog
import com.coloros16.liquidglass.engine.edit.WidgetFace
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.ui.aod.WidgetPlatePainter

/**
 * 锁屏小组件自绘层：按编辑配置画真实内容（图标 + 主值 + 副行 + 进度）。
 *
 * 卡片排版统一走 `WidgetPlatePainter`（预览与 hook 同一份实现，防漂移）；
 * 数据走事件驱动真值源（电池广播 / 步数传感器 / 媒体会话 / 天气库）。
 * 不可点击、不拦触摸；配置为空时整层透明。
 */
class LockWidgetLayer(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val plateGradient = HashMap<Pair<Float, Float>, LinearGradient>()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.argb(72, 255, 255, 255)
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 255, 255, 255)
        isSubpixelText = true
    }

    private val rect = EditLayoutSolver.Rect()
    private val grid = EditLayoutSolver.Grid()
    private val drawRect = RectF()
    private var widgets: List<LockWidget> = emptyList()
    private var names: Map<String, String> = emptyMap()
    private var feedsBound = false
    private var lockFace = false
    private var boxes = emptyList<PaintOccupancy.Box>()
    private var header: LockHeaderLayout.Layout? = null
    private var clockEdge = 0f
    private var notificationEdge = 0f
    private var idealBottom = 0f
    private var superScene = false
    private var gridWidth = 0f
    private var gridHeight = 0f

    internal var aodOwner: View? = null

    private val onFeedChange: () -> Unit = {
        if (isAttachedToWindow) invalidate() else aodOwner?.invalidate()
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    /** 由挂载方写入；空列表即整层不画。 */
    fun bind(settings: LockLayoutSettings, onLock: Boolean, nameOf: (String) -> String): Boolean {
        val next = EditLayoutSolver.enabledWidgets(settings)
        if (next == widgets && lockFace == onLock) return false
        if (next.map { it.typeId } != widgets.map { it.typeId }) unbindFeeds()
        lockFace = onLock
        header = null
        gridWidth = 0f
        widgets = next
        names = next.associate { it.typeId to nameOf(it.typeId) }
        if (widgets.isNotEmpty()) bindFeeds()
        invalidate()
        return true
    }

    fun release() {
        aodOwner = null
        if (widgets.isEmpty() && !feedsBound) return
        widgets = emptyList()
        header = null
        boxes = emptyList()
        gridWidth = 0f
        names = emptyMap()
        unbindFeeds()
        invalidate()
    }

    private fun bindFeeds() {
        if (feedsBound) return
        feedsBound = true
        if (widgets.any { it.typeId == WidgetCatalog.BATTERY }) {
            AodBatteryState.changes.add(onFeedChange)
            AodBatteryState.ensure(context)
        }
        if (widgets.any { it.typeId == WidgetCatalog.STEPS }) {
            AodStepState.changes.add(onFeedChange)
            AodStepState.ensure(context)
        }
        if (widgets.any { it.typeId == WidgetCatalog.MUSIC }) {
            AodMediaState.changes.add(onFeedChange)
            AodMediaState.ensure(context)
        }
        if (widgets.any { it.typeId == WidgetCatalog.WEATHER }) {
            AodInfoFeed.observe(context, onFeedChange)
        }
    }

    private fun unbindFeeds() {
        if (!feedsBound) return
        feedsBound = false
        AodBatteryState.changes.remove(onFeedChange)
        if (AodStepState.changes.remove(onFeedChange)) AodStepState.release()
        if (AodMediaState.changes.remove(onFeedChange)) AodMediaState.release()
        AodInfoFeed.unobserve(onFeedChange)
    }

    /** 按父容器实尺寸自量：宿主是 ConstraintLayout，无约束的 MATCH_PARENT 子项会量成 0 宽。 */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val host = parent as? View
        val w = host?.width?.takeIf { it > 0 } ?: MeasureSpec.getSize(widthMeasureSpec)
        val h = host?.height?.takeIf { it > 0 } ?: MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    private fun solveGrid(w: Float, h: Float) {
        if (w == gridWidth && h == gridHeight) return
        gridWidth = w
        gridHeight = h
        header = null
        val boxes = ArrayList<PaintOccupancy.Box>(widgets.size)
        for (widget in widgets) {
            if (!EditLayoutSolver.widgetRect(widget, w, h, EditLayoutSolver.widgetGridTop(w, h, superScene), grid, rect)) {
                boxes.add(PaintOccupancy.Box(0f, 0f, 0f, 0f))
                continue
            }
            EditLayoutSolver.clampInto(rect, w, h)
            boxes.add(PaintOccupancy.Box(rect.left, rect.top, rect.width, rect.height))
        }
        this.boxes = boxes
    }

    // 布局与绘制复用同一组矩形，时钟优先于小组件。
    fun arrange(w: Float, h: Float, clockBottom: Float, safeTop: Float): Float {
        if (widgets.isEmpty()) return clockBottom
        solveGrid(w, h)
        if (clockEdge == clockBottom && notificationEdge == safeTop && header != null) return idealBottom
        clockEdge = clockBottom
        notificationEdge = safeTop
        val next = LockHeaderLayout.solve(boxes, w, h, clockBottom, safeTop, superScene)
        idealBottom = if (lockFace && safeTop > 0f) LockHeaderLayout.solve(boxes, w, h, clockBottom).bottom else next.bottom
        val old = header
        header = next
        if (old == null || old.slots.size != next.slots.size || (lockFace && old.bottom != next.bottom)) {
            Lg.i(TAG, "widget-layout clock=$clockBottom safe=$safeTop bottom=${next.bottom} kept=${next.slots.size}")
        }
        if (lockFace) invalidate()
        return idealBottom
    }

    // 息屏直接复用舞台画布，避免附着到透明的锁屏根。
    internal fun drawAod(canvas: Canvas, w: Float, h: Float, clockBottom: Float, safeTop: Float, superWallpaper: Boolean) {
        if (lockFace || widgets.isEmpty() || w <= 0f || h <= 0f) return
        if (superScene != superWallpaper) {
            superScene = superWallpaper
            gridWidth = 0f
        }
        arrange(w, h, clockBottom, safeTop)
        drawSlots(canvas)
    }

    override fun onDraw(canvas: Canvas) {
        if (!lockFace || widgets.isEmpty() || width <= 0 || height <= 0) return
        drawSlots(canvas)
    }

    private fun drawSlots(canvas: Canvas) {
        val slots = header?.slots ?: return
        plate.shader = null
        for ((i, box) in slots) {
            val widget = widgets[i]
            drawRect.set(box.left, box.top, box.right, box.bottom)
            plate.shader = gradientFor(drawRect)
            WidgetPlatePainter.draw(
                canvas, drawRect, names[widget.typeId] ?: widget.typeId, density,
                plate, stroke, label, faceOf(widget.typeId),
            )
        }
    }

    private fun faceOf(typeId: String): WidgetFace = when (typeId) {
        WidgetCatalog.BATTERY -> WidgetFace.battery(AodBatteryState.percent, AodBatteryState.charging)
        WidgetCatalog.MUSIC -> WidgetFace.music(AodMediaState.title, AodMediaState.artist, AodMediaState.playing)
        WidgetCatalog.STEPS -> WidgetFace.steps(AodStepState.steps)
        WidgetCatalog.WEATHER -> WidgetFace.weather(AodInfoFeed.weather())
        else -> WidgetFace(typeId, names[typeId] ?: typeId, null, -1f, false, "")
    }

    /** 每张卡片一根等高渐变（上 0x40 白 → 下 0x26 白），按「高度 + 顶边」缓存复用。 */
    private fun gradientFor(box: RectF): Shader {
        val height = box.height()
        val key = height to box.top
        plateGradient[key]?.let { return it }
        if (plateGradient.size > MAX_GRADIENT_CACHE) plateGradient.clear()
        val made = LinearGradient(
            0f, box.top, 0f, box.bottom,
            Color.argb(64, 255, 255, 255),
            Color.argb(38, 255, 255, 255),
            Shader.TileMode.CLAMP,
        )
        plateGradient[key] = made
        return made
    }

    private companion object {
        const val TAG = "LgLockWidget"
        const val MAX_GRADIENT_CACHE = 8
    }
}
