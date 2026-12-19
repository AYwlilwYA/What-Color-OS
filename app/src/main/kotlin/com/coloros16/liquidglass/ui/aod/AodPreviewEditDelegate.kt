package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.coloros16.liquidglass.R
import com.coloros16.liquidglass.engine.AodInfoRow
import com.coloros16.liquidglass.engine.ClockPerspective
import com.coloros16.liquidglass.engine.HandPaintLayout
import com.coloros16.liquidglass.engine.SceneSkyMath
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.from
import com.coloros16.liquidglass.engine.to
import com.coloros16.liquidglass.engine.edit.AodSceneCapsule
import com.coloros16.liquidglass.engine.edit.ClockFonts
import com.coloros16.liquidglass.engine.edit.ClockInfo
import com.coloros16.liquidglass.engine.edit.ClockLayout
import com.coloros16.liquidglass.engine.edit.ClockStyle
import com.coloros16.liquidglass.engine.edit.EditAxis
import com.coloros16.liquidglass.engine.edit.EditLayoutSolver
import com.coloros16.liquidglass.engine.edit.EditSurface
import com.coloros16.liquidglass.engine.edit.LockLayoutSettings
import com.coloros16.liquidglass.engine.edit.LockWidget
import com.coloros16.liquidglass.engine.edit.PillPlacement
import com.coloros16.liquidglass.engine.edit.SnapEngine
import com.coloros16.liquidglass.engine.edit.WidgetCatalog
import com.coloros16.liquidglass.log.Lg
import kotlin.math.abs
import kotlin.math.min

/**
 * 预览页内联编辑：在手机预览框内长按选中时钟/小组件/大丸并拖动缩放，
 * 点时钟出字体面板、长按小组件出尺寸菜单、点大丸出内容面板；空白触摸交回外层。
 */
class AodPreviewEditDelegate(private val host: View) {

    interface Listener {
        fun onClockTapped()
        fun onWidgetHold(typeId: String)
        fun onWidgetTapped(typeId: String)
        fun onPillTapped(typeId: String)

        /** 点大丸横带空位：在该位置新增一个图标（归一化坐标，位置由用户点决定）。 */
        fun onPillSlotTapped(xFrac: Float, yFrac: Float)
        fun onLayoutEdited()
        fun onSelectionChanged(selected: Boolean)
    }

    var listener: Listener? = null

    var lockSettings: LockLayoutSettings? = null
    var aodSettings: LockLayoutSettings? = null

    fun contentOf(slotId: String): String =
        settings?.pillContent(slotId) ?: slotId

    /** 手机预览框（host 视图坐标系）。 */
    val phoneRect = RectF()

    var state: SceneState = SceneState.AOD
    var interactive: Boolean = false

    /** 玻璃字取样底图：预览视图按当前底图给，null = 不启用玻璃；只在息屏面生效。 */
    var glassBackdrop: Bitmap? = null

    /** 已选中元素即处于编辑态：此时防烧屏漂移必须停，否则手柄锚点跟着漂。 */
    val editing: Boolean get() = interactive && selection != null

    private enum class Kind { CLOCK, WIDGET, PILL }

    private var selection: Kind? = null
    private var selectionId: String? = null

    private var target: Kind? = null
    private var targetId: String? = null
    private var armed = false
    private var resizing = false
    private var moved = false
    private var holdFired = false
    private var tracking = false

    private var downX = 0f
    private var downY = 0f
    private var startX = 0f
    private var startY = 0f
    private var startVX = 0f
    private var startVY = 0f
    private var startStretchX = 1f
    private var startStretchY = 1f
    private var resizeAnchorLeft = 0f
    private var resizeAnchorTop = 0f
    private var resizeAnchorHalfW = 0f
    private var resizeAnchorHalfH = 0f
    private var lastTimeText = "10:08"
    private var guideX = -1f
    private var guideY = -1f

    private val handler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(host.context).scaledTouchSlop
    private val density = host.resources.displayMetrics.density
    private val clockEdgeMargin = 0.05f

    private companion object {
        const val TAG = "LgAodEdit"
        const val AOD_DEFAULT_Y = 0.435f
        const val LOCK_DEFAULT_Y = 0.155f
        const val DOCK_BAND_TOP = 0.74f
        const val DOCK_BAND_BOTTOM = 0.99f
    }

    private val clockBounds = RectF()
    private var lastPlaceLogAt = 0L
    private var lastOversizeLogAt = 0L
    private var clockTextSize = 0f
    private val widgetRects = ArrayList<Pair<String, RectF>>()
    private val pillRects = ArrayList<Pair<String, RectF>>()
    private val tmpRect = RectF()
    private val solverGrid = EditLayoutSolver.Grid()
    private val solverRect = EditLayoutSolver.Rect()
    private val pillSolverRect = EditLayoutSolver.Rect()

    private val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = 0xFFFFFFFF.toInt()
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = 0x99FFFFFF.toInt()
    }
    private val platePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = EditChromePainter.PLATE_COLOR
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0x40FFFFFF
    }
    private val selectPaint = EditChromePainter.selectPaint(density, 0xFF9FC2FF.toInt())
    private val guidePaint = EditChromePainter.guidePaint(density, 0xFF9FC2FF.toInt())
    private val notifPaint = EditChromePainter.guidePaint(density, 0x80FFB86B.toInt())
    private val notifTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10f * density
        color = 0xCCFFB86B.toInt()
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFF2F6FB.toInt()
    }
    private val handleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0x66000000
    }
    private val widgetTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10.5f * density
        color = 0xE6FFFFFF.toInt()
        textAlign = Paint.Align.CENTER
    }

    private val surface: EditSurface
        get() = if (state == SceneState.AOD) EditSurface.AOD else EditSurface.LOCK

    private val settings: LockLayoutSettings?
        get() = settingsOf(state)

    /** 指定静止态的编辑布局；转场期两层各取自己的，不看当前态。 */
    private fun settingsOf(s: SceneState): LockLayoutSettings? = when (s) {
        SceneState.AOD -> aodSettings
        SceneState.LOCK -> lockSettings
        SceneState.HOME -> null
    }

    private val editable: Boolean
        get() = interactive && phoneRect.width() > 2f &&
            (state == SceneState.AOD || state == SceneState.LOCK) && settings != null

    private val holdClock = Runnable {
        if (target == Kind.CLOCK) {
            armed = true
            holdFired = true
            select(Kind.CLOCK, null)
            host.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            host.invalidate()
        }
    }

    private val holdWidget = Runnable {
        val id = targetId
        if (target == Kind.WIDGET && id != null) {
            holdFired = true
            armed = false
            moved = false
            host.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            listener?.onWidgetHold(id)
        }
    }

    /** 从设置行进来时直接选中时钟，手柄立刻可见可拖。 */
    fun selectClock() {
        if (settings == null) {
            Lg.w(TAG, "select clock skipped no layout state=$state")
            return
        }
        cancelTouch()
        select(Kind.CLOCK, null)
        host.invalidate()
        Lg.i(TAG, "select clock inline state=$state")
    }

    fun clearSelection() {
        if (selection != null) {
            selection = null
            selectionId = null
            listener?.onSelectionChanged(false)
            host.invalidate()
        }
    }

    fun cancelTouch() {
        handler.removeCallbacks(holdClock)
        handler.removeCallbacks(holdWidget)
        tracking = false
        armed = false
        resizing = false
        guideX = -1f
        guideY = -1f
    }

    /** 命中可编辑元素或已在拖拽时接管触摸；否则交回外层。 */
    fun onTouchEvent(event: MotionEvent): Boolean {
        if (!editable) {
            cancelTouch()
            return false
        }
        val s = settings ?: return false
        val x = event.x - phoneRect.left
        val y = event.y - phoneRect.top
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!phoneRect.contains(event.x, event.y)) return false
                downX = x
                downY = y
                moved = false
                holdFired = false
                armed = false
                resizing = false
                guideX = -1f
                guideY = -1f
                target = null
                targetId = null
                if (selection == Kind.CLOCK) logHandleHit(x, y)
                if (selection == Kind.CLOCK && nearHandle(x, y, clockBounds)) {
                    resizing = true
                    target = Kind.CLOCK
                    tracking = true
                    startStretchX = s.clockStretchX
                    startStretchY = s.clockStretchY
                    resizeAnchorLeft = clockBounds.left
                    resizeAnchorTop = clockBounds.top
                    resizeAnchorHalfW = clockBounds.width() / 2f
                    resizeAnchorHalfH = clockBounds.height() / 2f
                    return true
                }
                if (!pick(x, y, s)) {
                    if (selection != null) {
                        clearSelection()
                        tracking = true
                        return true
                    }
                    return false
                }
                tracking = true
                when (target) {
                    Kind.CLOCK -> {
                        val c = clockCenterPx(s, phoneRect.width(), phoneRect.height())
                        startX = c.first / phoneRect.width()
                        startY = c.second / phoneRect.height()
                        handler.postDelayed(holdClock, ViewConfiguration.getLongPressTimeout().toLong())
                    }
                    Kind.WIDGET -> {
                        s.widget(targetId ?: "")?.let {
                            startX = it.x
                            startY = it.y
                            val r = widgetRect(it, phoneRect.width(), phoneRect.height())
                            startVX = r.centerX()
                            startVY = r.centerY()
                        }
                        armed = true
                        select(Kind.WIDGET, targetId)
                        handler.postDelayed(holdWidget, ViewConfiguration.getLongPressTimeout().toLong())
                    }
                    Kind.PILL -> {
                        s.pill(targetId ?: "")?.let {
                            startX = it.x
                            startY = it.y
                        }
                        armed = true
                        select(Kind.PILL, targetId)
                    }
                    null -> Unit
                }
                host.invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                val dx = x - downX
                val dy = y - downY
                if (!moved && dx * dx + dy * dy > touchSlop.toFloat() * touchSlop) {
                    moved = true
                    handler.removeCallbacks(holdClock)
                    handler.removeCallbacks(holdWidget)
                }
                if (resizing) {
                    if (moved) resizeClock(s, dx, dy)
                    host.invalidate()
                    return true
                }
                if (moved && armed) {
                    dragTo(s, x, y)
                    host.invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!tracking) return false
                handler.removeCallbacks(holdClock)
                handler.removeCallbacks(holdWidget)
                val wasResizing = resizing
                val edited = moved && (resizing || armed)
                if (resizing && moved && event.actionMasked == MotionEvent.ACTION_UP) {
                    resizeClock(s, x - downX, y - downY)
                }
                resizing = false
                armed = false
                tracking = false
                guideX = -1f
                guideY = -1f
                val tapped = !wasResizing && !moved && !holdFired && event.actionMasked == MotionEvent.ACTION_UP
                when {
                    edited -> listener?.onLayoutEdited()
                    tapped && target == Kind.CLOCK -> listener?.onClockTapped()
                    tapped && target == Kind.WIDGET -> targetId?.let { listener?.onWidgetTapped(it) }
                    tapped && target == Kind.PILL -> targetId?.let { listener?.onPillTapped(it) }
                    // 大丸横带内的空白处：在该位置新增图标（横带外不响应，避免画布空白处误弹面板）
                    tapped && target == null && inDockBand(y, phoneRect.height()) ->
                        listener?.onPillSlotTapped(
                            (x / phoneRect.width()).coerceIn(0f, 1f),
                            (y / phoneRect.height()).coerceIn(0f, 1f),
                        )
                }
                target = null
                targetId = null
                host.invalidate()
                return true
            }
        }
        return false
    }

    /**
     * 画某个静止态的可编辑内容（小组件与大丸）。
     *
     * 由该态图层在自己的变换与可见度内调用：内容跟着层一起位移淡出，
     * 交接落位时不会与目标态错位。命中框只记当前态那一份。
     */
    fun drawContent(canvas: Canvas, w: Float, h: Float, surfaceState: SceneState) {
        if (surfaceState != SceneState.AOD && surfaceState != SceneState.LOCK) return
        val s = settingsOf(surfaceState) ?: return
        val current = surfaceState == state
        if (current) {
            widgetRects.clear()
            pillRects.clear()
        }
        drawWidgets(canvas, s, w, h, surfaceState, record = current)
        if (surfaceState == SceneState.LOCK) drawPills(canvas, s, w, h, record = current)
    }

    /** 编辑层：选中框、手柄与参考线；内容已由各态图层自己画。 */
    fun drawEditing(canvas: Canvas, w: Float, h: Float) {
        val s = settings ?: return
        if (state != SceneState.AOD && state != SceneState.LOCK) return
        // 选框/手柄与时钟同源：clockBounds 只在拉伸里更新，冷启或拖动后会落后一步
        measureClockBounds(s, w, h)
        // 只读预览页画这些辅助线会被当成原生画面的一部分（锁屏多出一条虚线）
        if (!interactive) return
        if (selection != null) drawSelection(canvas, s, w, h)
        drawGuides(canvas, w, h)
    }

    /** 编辑模式下接管时钟绘制：用布局配置的位置/字体/颜色画预览时钟。 */
    fun drawClockOverride(
        canvas: Canvas,
        w: Float,
        h: Float,
        time: String,
        date: String,
        sceneColor: Int = 0,
        surfaceState: SceneState = state,
        infoBatteryPercent: Int? = null,
        infoBatteryEnabled: Boolean = false,
        sceneCapsule: AodSceneCapsule? = null,
    ): Boolean {
        if (surfaceState != SceneState.AOD && surfaceState != SceneState.LOCK) return false
        val s = settingsOf(surfaceState) ?: return false
        lastTimeText = time
        drawClock(
            canvas, s, w, h, time, date, sceneColor, surfaceState,
            infoBatteryPercent, infoBatteryEnabled, sceneCapsule,
        )
        return true
    }

    /**
     * 布局位置相对默认锚点的偏移；静止态取当前态，转场期按边插值。
     *
     * 进度必须与状态机 pose 同曲线：播放走该边系统曲线，拖动走线性。
     */
    fun clockOffset(
        edge: com.coloros16.liquidglass.engine.TransitionEdge?,
        t: Float,
        direct: Boolean = false,
    ): Pair<Float, Float> {
        if (edge == null) return offsetOf(state)
        val from = offsetOf(edge.from)
        val to = offsetOf(edge.to)
        val e = clockProgress(edge, t, direct)
        return (from.first + (to.first - from.first) * e) to
            (from.second + (to.second - from.second) * e)
    }

    /** 时钟专用进度：与 `ClockStateMachine.onTransition` 同一条曲线，拖动时 1:1。 */
    fun clockProgress(
        edge: com.coloros16.liquidglass.engine.TransitionEdge?,
        t: Float,
        direct: Boolean,
    ): Float {
        val q = t.coerceIn(0f, 1f)
        if (direct || edge == null) return q
        return com.coloros16.liquidglass.engine.SystemSceneMotion.clockCurve(edge).map(q)
    }

    /** 场景锚点（预览时钟默认位）由外部注入；布局偏移=用户位-锚点位。 */
    var anchorOf: ((SceneState) -> Pair<Float, Float>)? = null

    /**
     * 锚点自身缩放（锁屏系统锚点 0.62）由外部注入，与用户缩放相乘。
     *
     * 真机自绘钟走状态机 pose.scale，预览静态面不走状态机，须显式取同一份锚点缩放；
     * 不乘会让非场景锁屏预览钟比真机大 1.6 倍。
     */
    var anchorScaleOf: ((SceneState) -> Float)? = null

    private fun clockScaleOf(s: LockLayoutSettings, surfaceState: SceneState): Float =
        s.clockScale * (anchorScaleOf?.invoke(surfaceState) ?: 1f)

    private fun offsetOf(state: SceneState): Pair<Float, Float> {
        val s = when (state) {
            SceneState.AOD -> aodSettings
            SceneState.LOCK -> lockSettings
            SceneState.HOME -> null
        } ?: return 0f to 0f
        val overlay = com.coloros16.liquidglass.engine.edit.EditAnchorOverlay
        val def = anchorOf?.invoke(state)
        val defX = def?.first ?: overlay.defaultX()
        val defY = def?.second ?: overlay.defaultYOf(surfaceOf(state))
        val dx = ClockLayout.configToVisual(s.clockX, defX, overlay.defaultX()) - defX
        val dy = ClockLayout.configToVisual(s.clockY, defY, overlay.defaultYOf(surfaceOf(state))) - defY
        return dx to dy
    }

    private fun surfaceOf(state: SceneState): EditSurface =
        if (state == SceneState.AOD) EditSurface.AOD else EditSurface.LOCK

    /** 时钟当前实际绘制中心（手机框局部 px）：场景锚点 + 逐轴布局偏移。 */
    private fun clockCenterPx(
        s: LockLayoutSettings,
        w: Float,
        h: Float,
        surfaceState: SceneState = state,
    ): Pair<Float, Float> {
        val surf = surfaceOf(surfaceState)
        val anchor = anchorOf?.invoke(surfaceState)
        val overlay = com.coloros16.liquidglass.engine.edit.EditAnchorOverlay
        val ax = anchor?.first ?: overlay.defaultX()
        val ay = anchor?.second ?: overlay.defaultYOf(surf)
        return ClockLayout.configToVisual(s.clockX, ax, overlay.defaultX()) * w to
            ClockLayout.configToVisual(s.clockY, ay, overlay.defaultYOf(surf)) * h
    }

    /** 当前布局配置下的时钟基值中心（手机框归一化），供元素布局选框与绘制同源对齐。 */
    fun clockBaseCenter(state: SceneState): Pair<Float, Float>? {
        val s = settingsOf(state) ?: return null
        val w = phoneRect.width()
        val h = phoneRect.height()
        if (w <= 0f || h <= 0f) return null
        val c = clockCenterPx(s, w, h, state)
        return c.first / w to c.second / h
    }

    private fun drawClock(
        canvas: Canvas,
        s: LockLayoutSettings,
        w: Float,
        h: Float,
        time: String,
        date: String,
        sceneColor: Int = 0,
        surfaceState: SceneState = state,
        infoBatteryPercent: Int? = null,
        infoBatteryEnabled: Boolean = false,
        sceneCapsule: AodSceneCapsule? = null,
    ) {
        val center = clockCenterPx(s, w, h, surfaceState)
        drawClockAt(
            canvas, w, h,
            center.first, center.second,
            clockScaleOf(s, surfaceState), colorOf(s, sceneColor), typefaceOf(s), s.clock.letterSpacing, s.clock.info,
            time, date, 1f, 0f, s.clockStretchX, s.clockStretchY,
            infoBatteryPercent, infoBatteryEnabled,
            ClockPerspective.Tilt(s.clockTiltX, s.clockTiltY, s.clockPerspective),
            s.clock.glassTint,
            sceneCapsule,
        )
    }

    /** 转场期时钟：位置/字号/颜色由调用方插值，命中框同步写回，静态与转场同源不跳变。 */
    fun drawSceneClockAt(
        canvas: Canvas,
        w: Float,
        h: Float,
        cx: Float,
        cy: Float,
        alpha: Float,
        rotationDeg: Float,
        edge: com.coloros16.liquidglass.engine.TransitionEdge?,
        t: Float,
        time: String,
        date: String,
        poseScale: Float = 1f,
        sceneColor: Int = 0,
        direct: Boolean = false,
        infoBatteryPercent: Int? = null,
        infoBatteryEnabled: Boolean = false,
        sceneCapsule: AodSceneCapsule? = null,
        handPaint: Boolean = false,
    ): Boolean {
        lastTimeText = time
        val fromState = edge?.from ?: state
        val toState = edge?.to ?: state
        if (fromState == SceneState.HOME && toState == SceneState.HOME) return false
        val base = layoutOf(fromState) ?: layoutOf(toState) ?: return false
        val e = clockProgress(edge, t, direct)
        val fromSettings = layoutOf(fromState) ?: base
        val toSettings = layoutOf(toState) ?: base
        val scale = poseScale * lerp(fromSettings.clockScale, toSettings.clockScale, e)
        val stretchX = lerp(fromSettings.clockStretchX, toSettings.clockStretchX, e)
        val stretchY = lerp(fromSettings.clockStretchY, toSettings.clockStretchY, e)
        val tilt = ClockPerspective.Tilt(
            rotateXDeg = lerp(fromSettings.clockTiltX, toSettings.clockTiltX, e),
            rotateYDeg = lerp(fromSettings.clockTiltY, toSettings.clockTiltY, e),
            distance = lerp(fromSettings.clockPerspective, toSettings.clockPerspective, e),
        )
        val color = lerpColor(colorOf(fromSettings, sceneColor), colorOf(toSettings, sceneColor), e)
        val dom = if (e < 0.5f) fromSettings else toSettings
        val layer = if (alpha < 0.999f) {
            canvas.saveLayerAlpha(0f, 0f, w, h, (alpha.coerceIn(0f, 1f) * 255f).toInt())
        } else {
            -1
        }
        val rotated = if (rotationDeg != 0f) {
            canvas.save().also { canvas.rotate(rotationDeg, cx, cy) }
        } else {
            -1
        }
        drawClockAt(
            canvas, w, h, cx, cy, scale, color,
            if (handPaint) ClockTypefaces.handPaint(host.context) else typefaceOf(dom),
            dom.clock.letterSpacing,
            dom.clock.info, time, date, alpha, rotationDeg, stretchX, stretchY,
            infoBatteryPercent, infoBatteryEnabled, tilt, dom.clock.glassTint, sceneCapsule, handPaint,
        )
        if (rotated >= 0) canvas.restoreToCount(rotated)
        if (layer >= 0) canvas.restoreToCount(layer)
        return true
    }

    /** 未自定义颜色（默认白）时用调用方给的三态色，自定义过则尊重用户值。 */
    private fun colorOf(s: LockLayoutSettings, sceneColor: Int): Int =
        if (sceneColor != 0 && s.clock.colorArgb == ClockStyle.WHITE) sceneColor else s.clock.colorArgb

    /** 当前姿态里息屏端的权重：静止态取端值，转场期按边与进度线性插值。 */
    fun aodWeight(edge: com.coloros16.liquidglass.engine.TransitionEdge?, t: Float): Float =
        com.coloros16.liquidglass.engine.AodClockEntry.weightOf(edge, t, state)

    private fun layoutOf(state: SceneState): LockLayoutSettings? = when (state) {
        SceneState.AOD -> aodSettings
        SceneState.LOCK -> lockSettings
        SceneState.HOME -> null
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t


    private fun lerpColor(a: Int, b: Int, t: Float): Int = SceneSkyMath.lerpColor(a, b, t)

    private fun drawClockAt(
        canvas: Canvas,
        w: Float,
        h: Float,
        cx: Float,
        cy: Float,
        scale: Float,
        color: Int,
        typeface: Typeface,
        letterSpacing: Float,
        info: ClockInfo,
        time: String,
        date: String,
        alpha: Float,
        rotationDeg: Float,
        stretchX: Float = 1f,
        stretchY: Float = 1f,
        infoBatteryPercent: Int? = null,
        infoBatteryEnabled: Boolean = false,
        tilt: ClockPerspective.Tilt? = null,
        glassTint: Boolean = false,
        sceneCapsule: AodSceneCapsule? = null,
        handPaint: Boolean = false,
    ) {
        val infoOverride = if (infoBatteryEnabled) {
            AodInfoRow.text(infoBatteryPercent, ClockGlyphPainter.infoText(info))
        } else {
            null
        }
        val fontPx = ClockLayout.fontPx(w, h, scale)
        val backdrop = glassBackdrop?.takeIf { !it.isRecycled }
        val glass = if (state == SceneState.AOD && backdrop != null) {
            val tint = ClockGlassShader.tintOf(color, glassTint)
            ClockGlassShader.glassOf(backdrop, w, h, tint, fontPx)
        } else {
            null
        }
        ClockGlyphPainter.draw(
            canvas, cx, cy, fontPx,
            time, date, color, EditChromePainter.DATE_COLOR,
            typeface, dateTypeface(), letterSpacing, info,
            clockPaint, subPaint, clockBounds, EditChromePainter.CLOCK_PAD_DP * density,
            stretchX, stretchY, infoOverride, sceneCapsule = sceneCapsule, tilt = tilt, glass = glass,
            handPaint = if (handPaint) {
                ClockGlyphPainter.HandPaintRows(
                    dateSizeRatio = HandPaintLayout.DATE_FONT_RATIO,
                    dateCenterOffset = HandPaintLayout.DATE_CENTER_DELTA,
                    infoCenterOffset = HandPaintLayout.INFO_CENTER_DELTA,
                    colorStart = HandPaintLayout.GRADIENT_START,
                    colorEnd = HandPaintLayout.GRADIENT_END,
                )
            } else {
                null
            },
        )
    }

    private fun drawWidgets(canvas: Canvas, s: LockLayoutSettings, w: Float, h: Float, surface: SceneState, record: Boolean = true) {
        for (widget in s.widgets()) {
            if (!widget.enabled) continue
            val rect = widgetRect(widget, w, h, surface)
            if (record) widgetRects.add(widget.typeId to RectF(rect))
            WidgetPlatePainter.draw(
                canvas, rect, widgetName(widget.typeId), density, platePaint, strokePaint, widgetTextPaint,
                WidgetFacePreview.faceOf(host.context, widget.typeId),
            )
        }
    }

    private fun drawPills(canvas: Canvas, s: LockLayoutSettings, w: Float, h: Float, record: Boolean = true) {
        // 大丸每个槽的 typeId 与矩形必须能取证：只数图元分不清「八种都画对」与「全画成同一个」
        val traced = StringBuilder()
        for (pill in s.pills()) {
            if (!pill.enabled) continue
            val rect = pillRect(pill, w, h)
            if (record) pillRects.add(pill.typeId to RectF(rect))
            traced.append(pill.typeId).append('@')
                .append(rect.centerX().toInt()).append(',').append(rect.centerY().toInt()).append(' ')
            canvas.drawCircle(rect.centerX(), rect.centerY(), rect.width() / 2f, platePaint)
            canvas.drawCircle(rect.centerX(), rect.centerY(), rect.width() / 2f, strokePaint)
            PillGlyphPainter.draw(canvas, rect, contentOf(pill.typeId), density, strokePaint, widgetTextPaint)
        }
        if (traced.isNotEmpty()) Lg.i(TAG, "pill-slots $traced")
    }

    private fun drawSelection(canvas: Canvas, s: LockLayoutSettings, w: Float, h: Float) {
        val rect: RectF = when (selection) {
            Kind.CLOCK -> { tmpRect.set(clockBounds); tmpRect }
            Kind.WIDGET -> findRect(widgetRects, selectionId) ?: return
            Kind.PILL -> findRect(pillRects, selectionId) ?: return
            null -> return
        }
        EditChromePainter.drawSelection(canvas, rect, selection == Kind.PILL, density, selectPaint)
        if (selection == Kind.CLOCK) {
            EditChromePainter.drawClockHandles(canvas, rect, density, handlePaint, handleStroke, w, h)
        }
    }

    private fun drawGuides(canvas: Canvas, w: Float, h: Float) {
        if (guideX >= 0f) canvas.drawLine(guideX * w, 0f, guideX * w, h, guidePaint)
        if (guideY >= 0f) canvas.drawLine(0f, guideY * h, w, guideY * h, guidePaint)
        if (state == SceneState.LOCK) drawNotifSafeLine(canvas, w, h)
    }

    /**
     * 锁屏通知区顶部（近似）：C15 原生布局跟随自绘钟底边，C16 再叠一个原生底部边距。
     * 预览画在时钟框底边，拖动时钟时线跟着走（通知区随钟下移，不再夹紧时钟）。
     */
    private fun drawNotifSafeLine(canvas: Canvas, w: Float, h: Float) {
        val fraction = notifSafeLineFraction(h)
        if (fraction <= 0f || fraction >= 1f) return
        val y = fraction * h
        canvas.drawLine(0f, y, w, y, notifPaint)
        val label = host.context.getString(R.string.settings_aod_notif_safe_line)
        canvas.drawText(
            label,
            w - notifTextPaint.measureText(label) - 8f * density,
            y - 4f * density,
            notifTextPaint,
        )
    }

    /** 通知区顶部占屏高比例：自绘钟底边（C16 叠原生锁屏底部边距）。 */
    private fun notifSafeLineFraction(h: Float): Float {
        if (h <= 0f || clockBounds.height() <= 0f) return -1f
        val margin = if (Build.VERSION.SDK_INT >= 36) keyguardBottomMarginPx() else 0f
        return ((clockBounds.bottom + margin) / h).coerceIn(0f, 1f)
    }

    /** 系统锁屏底部边距；取不到时按 0 处理。 */
    private fun keyguardBottomMarginPx(): Float {
        val id = host.resources.getIdentifier(
            "keyguard_status_view_bottom_margin", "dimen", "android",
        )
        return if (id != 0) host.resources.getDimension(id) else 0f
    }

    private fun findRect(list: List<Pair<String, RectF>>, id: String?): RectF? =
        list.firstOrNull { it.first == id }?.second

    private fun select(kind: Kind, id: String?) {
        selection = kind
        selectionId = id
        listener?.onSelectionChanged(true)
    }

    private fun pick(x: Float, y: Float, s: LockLayoutSettings): Boolean {
        if (selection == Kind.WIDGET) {
            findRect(widgetRects, selectionId)?.let { rect ->
                val r = 14f * density
                if (abs(x - rect.left) <= r && abs(y - rect.top) <= r) {
                    target = Kind.WIDGET
                    targetId = selectionId
                    holdFired = true
                    handler.post { selectionId?.let { listener?.onWidgetHold(it) } }
                    return true
                }
            }
        }
        for ((id, rect) in widgetRects.asReversed()) {
            if (rect.contains(x, y)) {
                target = Kind.WIDGET
                targetId = id
                return true
            }
        }
        if (state == SceneState.LOCK) {
            for ((id, rect) in pillRects.asReversed()) {
                if (rect.contains(x, y)) {
                    target = Kind.PILL
                    targetId = id
                    return true
                }
            }
        }
        if (clockBounds.contains(x, y)) {
            target = Kind.CLOCK
            return true
        }
        return false
    }

    private fun dragTo(s: LockLayoutSettings, x: Float, y: Float) {
        val w = phoneRect.width()
        val h = phoneRect.height()
        val nx = (startX + (x - downX) / w).coerceIn(0f, 1f)
        val ny = (startY + (y - downY) / h).coerceIn(0f, 1f)
        val axis = surface.axis
        when (target) {
            Kind.CLOCK -> {
                val overlay = com.coloros16.liquidglass.engine.edit.EditAnchorOverlay
                val anchor = anchorOf?.invoke(state)
                val ax = anchor?.first ?: overlay.defaultX()
                val ay = anchor?.second ?: overlay.defaultYOf(surface)
                val visualCx = clampVisualCenter(nx, clockBounds.width() / 2f, w)
                val visualCy = if (axis == EditAxis.HORIZONTAL_ONLY) {
                    clockBounds.centerY() / h
                } else {
                    clampVisualCenter(ny, clockBounds.height() / 2f, h)
                }
                val result = ClockLayout.snapVisualCenter(
                    visualCx, visualCy, surface, s.snapEnabled,
                    fitsX = { clampVisualCenter(it, clockBounds.width() / 2f, w) == it },
                    fitsY = { clampVisualCenter(it, clockBounds.height() / 2f, h) == it },
                )
                s.clockX = ClockLayout.visualToConfig(result.x, ax, overlay.defaultX())
                if (axis == EditAxis.FREE) {
                    s.clockY = ClockLayout.visualToConfig(result.y, ay, overlay.defaultYOf(surface))
                }
                val logCx = ClockLayout.configToVisual(s.clockX, ax, overlay.defaultX()) * w
                val logCy = ClockLayout.configToVisual(s.clockY, ay, overlay.defaultYOf(surface)) * h
                logPlace(logCx - clockBounds.width() / 2f, logCy - clockBounds.height() / 2f, logCx, logCy, s)
                guideX = result.guideXPosition
                guideY = result.guideYPosition
            }
            Kind.WIDGET -> {
                val widget = s.widget(targetId ?: "") ?: return
                solverGrid.solve(w, h, widgetTop(w, h, state))
                val vx = startVX + (x - downX)
                val vy = if (axis == EditAxis.HORIZONTAL_ONLY) startVY else startVY + (y - downY)
                val cell = EditLayoutSolver.cellFromVisual(vx, vy, widget.size, solverGrid) ?: return
                val config = EditLayoutSolver.configOf(cell[0], cell[1])
                val moved = widget.copy(x = config[0], y = config[1])
                s.setWidget(moved)
                val r = widgetRect(moved, w, h)
                guideX = if (r.width() > 0f) r.centerX() / w else -1f
                guideY = if (r.height() > 0f) r.centerY() / h else -1f
            }
            Kind.PILL -> {
                val pill = s.pill(targetId ?: "") ?: return
                val half = EditLayoutSolver.pillDiameterPx(w, h, pill.scale) / 2f
                val result = SnapEngine.snap(
                    clampCenterX(nx, half, w),
                    clampCenterY(ny, half, h),
                    SnapEngine.guides(surface), axis,
                    if (s.snapEnabled) SnapEngine.DEFAULT_THRESHOLD else 0f,
                )
                s.setPill(pill.copy(x = result.x, y = result.y))
                guideX = result.guideXPosition
                guideY = result.guideYPosition
            }
            null -> Unit
        }
    }

    /** 右下角手柄自由变形：横向位移拉宽、纵向位移拉高，左上角钉死。 */
    private fun resizeClock(s: LockLayoutSettings, dx: Float, dy: Float) {
        val w = phoneRect.width()
        val h = phoneRect.height()
        if (w <= 0f || h <= 0f) return
        val next = ClockLayout.resizeStretch(
            startStretchX, startStretchY, dx, dy, resizeAnchorHalfW, resizeAnchorHalfH,
        )
        s.clockStretchX = next[0]
        s.clockStretchY = next[1]
        measureClockBounds(s, w, h)
        // 钩心出屏才是真自锁：手柄是唯一收窄入口，超手机框但钩心仍在屏内时不动，
        // 否则用户放大时钟后随便点一下就被压窄（框超框不一定是拉伸造成的）。
        val hookPad = EditChromePainter.HOOK_CENTER_PAD_DP * density
        val fit = ClockLayout.fitStretch(
            s.clockStretchX, s.clockStretchY, clockBounds.width(), clockBounds.height(),
            2f * EditChromePainter.CLOCK_PAD_DP * density,
            maxOf(resizeAnchorHalfW * 2f, hookReachW(w) - resizeAnchorLeft),
            maxOf(resizeAnchorHalfH * 2f, h - hookPad - resizeAnchorTop),
        )
        if (fit[0] != s.clockStretchX || fit[1] != s.clockStretchY) {
            s.clockStretchX = fit[0]
            s.clockStretchY = fit[1]
            measureClockBounds(s, w, h)
        }
        placeClockTopLeft(s, resizeAnchorLeft, resizeAnchorTop, w, h)
    }

    /**
     * 按「框左上角落在该点」反算并写回配置中心。
     *
     * 绘制中心 = 场景锚点 + 逐轴布局偏移，故配置中心须减掉锚点再加回默认值；
     * 直接用框中心当归一化坐标会让时钟跳到别处（锚点不在 0.5/默认 Y 时）。
     */
    private fun placeClockTopLeft(s: LockLayoutSettings, left: Float, top: Float, w: Float, h: Float) {
        val overlay = com.coloros16.liquidglass.engine.edit.EditAnchorOverlay
        val anchor = anchorOf?.invoke(state)
        val ax = anchor?.first ?: overlay.defaultX()
        val ay = anchor?.second ?: overlay.defaultYOf(surface)
        val cx = left + clockBounds.width() / 2f
        val cy = top + clockBounds.height() / 2f
        s.clockX = ClockLayout.visualToConfig(cx / w, ax, overlay.defaultX())
        s.clockY = ClockLayout.visualToConfig(cy / h, ay, overlay.defaultYOf(surface))
        logPlace(left, top, cx, cy, s)
    }

    /** 反算链路值：锚点、框左上、写回的配置中心，用于定位跳位。 */
    private fun logPlace(left: Float, top: Float, cx: Float, cy: Float, s: LockLayoutSettings) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastPlaceLogAt < 800L) return
        lastPlaceLogAt = now
        Lg.i(
            TAG,
            "clock-place state=$state anchorL=${"%.1f".format(left)} anchorT=${"%.1f".format(top)} " +
                "center=(${"%.1f".format(cx)},${"%.1f".format(cy)}) " +
                "cfg=(${"%.4f".format(s.clockX)},${"%.4f".format(s.clockY)}) " +
                "stretch=(${"%.3f".format(s.clockStretchX)},${"%.3f".format(s.clockStretchY)})",
        )
    }

    /**
     * 只量框不绘制：中心取「实际绘制中心」而非配置值，命中框与画面才同源。
     *
     * 场景锚点不在 (0.5, 默认Y) 时，配置中心与绘制中心相差一个锚点偏移；
     * 用配置值量框会让手柄与选框画在时钟之外。
     */
    /**
     * 框宽的可达上限：钩心（框右 + 3.2dp）不越过屏幕右沿时，框能有多宽。
     *
     * 预览页画布只有手机框宽，但屏幕比手机框宽，钩心在手机框外仍可点 ⇒
     * 用屏幕右沿而不是手机框右沿做上限，用户才能把时钟拉得足够长。
     */
    private fun hookReachW(phoneW: Float): Float {
        val screenW = host.width.toFloat()
        if (screenW <= 0f) return phoneW
        val reach = screenW - phoneRect.left - EditChromePainter.HOOK_CENTER_PAD_DP * density
        return maxOf(phoneW, reach)
    }

    private fun measureClockBounds(s: LockLayoutSettings, w: Float, h: Float) {
        val size = ClockLayout.fontPx(w, h, clockScaleOf(s, state))
        clockPaint.textSize = size
        clockPaint.typeface = typefaceOf(s)
        clockPaint.letterSpacing = s.clock.letterSpacing
        clockPaint.textScaleX = s.clockStretchX
        val textW = clockPaint.measureText(lastTimeText)
        val halfW = textW / 2f + EditChromePainter.CLOCK_PAD_DP * density
        val halfH = size * ClockGlyphPainter.BOUNDS_HALF_HEIGHT_RATIO * s.clockStretchY
        val center = clockCenterPx(s, w, h)
        val cx = center.first
        val cy = center.second
        val box = ClockPerspective.bounds(
            cx, cy, halfW, halfH, textW, size * 2f,
            ClockPerspective.Tilt(s.clockTiltX, s.clockTiltY, s.clockPerspective),
        )
        clockBounds.set(box[0], box[1], box[2], box[3])
    }

    private fun fitMaxScale(s: LockLayoutSettings): Float {
        val w = phoneRect.width()
        val drawn = clockBounds.width() - 2f * EditChromePainter.CLOCK_PAD_DP * density
        if (w <= 0f || s.clockScale <= 0f || drawn <= 0f) return LockLayoutSettings.MAX_CLOCK_SCALE
        return ClockLayout.fitScale(drawn, s.clockScale, w * (1f - 2f * clockEdgeMargin))
    }

    /**
     * 拉伸后框比屏还宽时不做边界钳位：钳位会把中心拍回 0.5，左上锚点当场跳走。
     *
     * 只有框还装得下（半宽 + 边距 < 半屏）才钳；装不下就保留用户拖出的中心，
     * 允许溢出屏幕——「拉成非常长」本来就要求能超出屏宽。
     */
    private fun clampVisualCenter(visual: Float, halfPx: Float, sizePx: Float): Float {
        if (sizePx <= 0f || halfPx <= 0f) return visual
        val half = halfPx / sizePx + clockEdgeMargin
        if (half * 2f >= 1f) {
            logOversize(half, visual)
            return visual
        }
        return visual.coerceIn(half, 1f - half)
    }

    private fun logOversize(half: Float, visual: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastOversizeLogAt < 1500L) return
        lastOversizeLogAt = now
        Lg.i(TAG, "clock-clamp skipped oversize half=${"%.3f".format(half)} visual=${"%.3f".format(visual)}")
    }

    private fun clampCenterX(value: Float, halfPx: Float, w: Float, margin: Float = 0f): Float {
        if (w <= 0f || halfPx <= 0f) return value
        val half = halfPx / w + margin
        return if (half * 2f >= 1f) 0.5f else value.coerceIn(half, 1f - half)
    }

    private fun clampCenterY(value: Float, halfPx: Float, h: Float, margin: Float = 0f): Float {
        if (h <= 0f || halfPx <= 0f) return value
        val half = halfPx / h + margin
        return if (half * 2f >= 1f) 0.5f else value.coerceIn(half, 1f - half)
    }

    private var handleHitLogAt = 0L

    /** 手柄命中诊断：报画面坐标与框内坐标，定位点不中时不用猜。 */
    private fun logHandleHit(x: Float, y: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - handleHitLogAt < 500L) return
        handleHitLogAt = now
        Lg.i(
            TAG,
            "clock-hit x=${"%.1f".format(x)} y=${"%.1f".format(y)} " +
                "box=(${"%.1f".format(clockBounds.left)},${"%.1f".format(clockBounds.top)}," +
                "${"%.1f".format(clockBounds.right)},${"%.1f".format(clockBounds.bottom)}) " +
                "near=${nearHandle(x, y, clockBounds)} " +
                "phone=(${"%.1f".format(phoneRect.left)},${"%.1f".format(phoneRect.top)}," +
                "${"%.1f".format(phoneRect.width())},${"%.1f".format(phoneRect.height())})",
        )
    }

    private fun nearHandle(x: Float, y: Float, rect: RectF): Boolean =
        EditChromePainter.nearHook(x, y, rect, density, phoneRect.width(), phoneRect.height())

    private fun widgetTop(w: Float, h: Float, surface: SceneState): Float {
        val style = (host as? AodPreviewView)?.style?.id
        val fixed = surface == SceneState.AOD && com.coloros16.liquidglass.engine.Scene3DKind.fromStyle(style) != null
        return EditLayoutSolver.widgetGridTop(w, h, fixed)
    }

    private fun widgetRect(widget: LockWidget, w: Float, h: Float, surface: SceneState = state): RectF {
        if (!EditLayoutSolver.widgetRect(widget, w, h, widgetTop(w, h, surface), solverGrid, solverRect)) {
            return RectF()
        }
        EditLayoutSolver.clampInto(solverRect, w, h)
        return RectF(solverRect.left, solverRect.top, solverRect.right, solverRect.bottom)
    }

    /** 大丸横带：默认两个槽在 y=0.88，取上下各留一档余量。 */
    private fun inDockBand(y: Float, h: Float): Boolean =
        h > 0f && y / h in DOCK_BAND_TOP..DOCK_BAND_BOTTOM

    private fun pillRect(pill: PillPlacement, w: Float, h: Float): RectF {
        if (!EditLayoutSolver.pillRect(pill, w, h, pillSolverRect)) return RectF()
        return RectF(
            pillSolverRect.left,
            pillSolverRect.top,
            pillSolverRect.right,
            pillSolverRect.bottom,
        )
    }

    private fun widgetName(typeId: String): String {
        val key = WidgetCatalog.find(typeId)?.nameKey ?: return typeId
        val res = host.resources.getIdentifier(key, "string", host.context.packageName)
        return if (res != 0) host.context.getString(res) else typeId
    }

    private fun typefaceOf(s: LockLayoutSettings): Typeface =
        ClockTypefaces.timeOf(host.context, s.clock)

    private fun dateTypeface(): Typeface = ClockTypefaces.date()
}