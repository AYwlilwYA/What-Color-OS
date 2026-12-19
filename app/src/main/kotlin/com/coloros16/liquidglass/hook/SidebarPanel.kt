package com.coloros16.liquidglass.hook

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Dialog
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.TextPaint
import android.text.TextUtils
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.coloros16.liquidglass.engine.SidebarMotion
import com.coloros16.liquidglass.hook.SidebarApps.App
import com.coloros16.liquidglass.log.Lg
import java.util.concurrent.Executors
import kotlin.math.roundToInt

// 同一个圆角窗口容纳侧栏和应用抽屉，收起时释放图标及会话回调。
internal class SidebarPanel(
    private val ui: Context,
    private val apps: SidebarApps,
    private val finish: (SidebarPanel) -> Unit,
) {
    private val density = ui.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).roundToInt()
    private val night = ui.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val ink = if (night) Color.WHITE else 0xff161a22.toInt()
    private val secondary = if (night) 0xe6ffffff.toInt() else 0xdd232833.toInt()
    private val dividerColor = if (night) 0x55ffffff else 0x330e1827
    private var candidates = emptyList<App>()
    private val wm = ui.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { Thread(it, "lg-sidebar") }
    private val icons = LruCache<String, Drawable.ConstantState>(48)
    private val timeout = Runnable { hide() }
    private val exitGuard = Runnable { if (!closed && exiting) finish(this) }
    private var pose = SidebarMotion.Pose()
    private var motion: ValueAnimator? = null
    private var leftEdge = false
    private var releaseY = 0f
    private var useBlur = false
    private var lastBlur = 0
    private val plate = GradientDrawable()
    private var visibleWidth = 0
    @Volatile private var closed = false
    @Volatile var exiting = false
        private set
    private var registered = false
    private var expanded = false
    private var pendingLibrary: List<App>? = null
    private var loading = false
    private var loaded = false
    private var editing = false
    private var pinnedNames = emptySet<String>()
    private lateinit var geometry: SidebarWindowLayout.Position
    private lateinit var current: App
    private val recent = AppsAdapter(false)
    private val pins = AppsAdapter(false)
    private val library = AppsAdapter(true)
    private val content = object : FrameLayout(ui) {
        init {
            setWillNotDraw(false)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(plate.bounds, dp(31).toFloat())
                }
            }
        }

        override fun onDraw(canvas: Canvas) = plate.draw(canvas)

        // 背景与触摸区跟随同一条可见边界。
        fun reveal(span: Int) {
            if (span == visibleWidth) return
            visibleWidth = span
            val x = if (leftEdge) 0 else width - span
            plate.setBounds(x, 0, x + span, height)
            invalidateOutline()
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            visibleWidth = 0
            reveal(frame().width)
        }
    }
    private val rail = LinearLayout(ui)
    private val drawer = object : LinearLayout(ui) {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (!expanded || pose.drawer < .55f) return true
            return super.dispatchTouchEvent(event)
        }
    }
    private val pinArea = FrameLayout(ui)
    private val more = GridButton()
    private val add = GridButton(plus = true)
    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish(this@SidebarPanel)
    }
    private val dialog = object : Dialog(ui, android.R.style.Theme_Translucent_NoTitleBar) {
        private var focused = false

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (closed || exiting) return true
            if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE ||
                ev.actionMasked == MotionEvent.ACTION_DOWN &&
                !plate.bounds.contains(ev.x.toInt(), ev.y.toInt())) {
                this@SidebarPanel.hide()
                return true
            }
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) main.removeCallbacks(timeout)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) restartTimeout()
            return super.dispatchTouchEvent(ev)
        }

        override fun cancel() {
            if (expanded) toggleDrawer(false) else this@SidebarPanel.hide()
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) cancel()
            return true
        }

        override fun onWindowFocusChanged(hasFocus: Boolean) {
            super.onWindowFocusChanged(hasFocus)
            if (focused && !hasFocus && !closed && !exiting) main.post { if (!focused) this@SidebarPanel.hide() }
            focused = hasFocus
        }
    }

    fun open(foreground: App, y: Float, left: Boolean) {
        current = foreground
        leftEdge = left
        releaseY = y
        val metrics = wm.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        geometry = checkNotNull(SidebarWindowLayout.place(left, y, insets.top,
            metrics.bounds.width() - insets.left - insets.right,
            metrics.bounds.height() - insets.top - insets.bottom, density))
        val window = checkNotNull(dialog.window)
        window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        window.setDimAmount(0f)
        window.setWindowAnimations(0)
        content.alpha = 0f
        window.setGravity(geometry.gravity)
        window.attributes = window.attributes.apply {
            title = "RightBackSidebar"
            // 在屏幕坐标系中只扣一次系统栏和挖孔安全区。
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            x = dp(9) + if (left) insets.left else insets.right
            this.y = geometry.top
            width = geometry.rail
            height = geometry.height
        }
        val blur = runCatching { wm.isCrossWindowBlurEnabled }.getOrDefault(false)
        window.setBackgroundDrawable(GradientDrawable().apply {
            cornerRadius = dp(31).toFloat()
            setColor(Color.TRANSPARENT)
        })
        plate.apply {
            cornerRadius = dp(31).toFloat()
            val alpha = if (blur) 0x99 else 0xdc
            setColor(if (night) Color.argb(alpha, 22, 26, 35) else Color.argb(alpha, 245, 248, 255))
            setStroke(maxOf(1, (density * .7f).roundToInt()), 0x99ffffff.toInt())
        }
        window.decorView.clipToOutline = true
        useBlur = blur
        buildViews(left)
        dialog.setContentView(content)
        window.setLayout(geometry.rail, geometry.height)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnDismissListener { if (!closed) finish(this) }
        ui.applicationContext.registerReceiver(events, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
            addAction(Intent.ACTION_USER_BACKGROUND)
            addAction(Intent.ACTION_CONFIGURATION_CHANGED)
        }, Context.RECEIVER_NOT_EXPORTED)
        registered = true
        dialog.show()
        check(window.decorView.parent != null && dialog.isShowing)
        content.postOnAnimation {
            if (!closed && !exiting && motion == null) transition()
        }
        check(!closed)
        restartTimeout()
        candidates = listOf(current)
        refreshRecent()
        work({ apps.recent() }) { rows ->
            val items = rows.orEmpty()
            val first = items.firstOrNull()
            if (first != null && (first.taskId != current.taskId || first.component != current.component)) {
                finish(this)
                return@work
            }
            if (items.isNotEmpty()) {
                candidates = items
                refreshRecent()
            }
        }
        work({ apps.pinned() }) { updatePins(it.orEmpty()) }
        Lg.i("LgRightSidebar", "shown left=$left blur=$blur night=$night y=$y targetCenter=${geometry.top + geometry.height / 2}")
    }

    private fun buildViews(left: Boolean) {
        rail.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(8), 0, dp(6))
        }
        fun list(rows: AppsAdapter) = ListView(ui).apply {
            divider = null
            dividerHeight = 0
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setSelector(android.R.color.transparent)
            adapter = rows
        }
        fun rule() {
            rail.addView(View(ui).apply { setBackgroundColor(dividerColor) },
                LinearLayout.LayoutParams(dp(32), maxOf(1, dp(1))).apply {
                    topMargin = dp(4)
                    bottomMargin = dp(4)
                })
        }
        rail.addView(list(recent), -1, dp(54) * geometry.recentSlots)
        rule()
        pinArea.addView(list(pins), -1, -1)
        add.visibility = View.GONE
        pinArea.addView(add, FrameLayout.LayoutParams(-1, dp(54), Gravity.CENTER))
        rail.addView(pinArea, LinearLayout.LayoutParams(-1, 0, 1f))
        rule()
        rail.addView(more, -1, dp(54))
        content.addView(rail, FrameLayout.LayoutParams(geometry.rail, -1, if (left) Gravity.LEFT else Gravity.RIGHT))
        drawer.orientation = LinearLayout.VERTICAL
        drawer.visibility = View.INVISIBLE
        drawer.setPadding(dp(6), dp(14), dp(6), dp(8))
        drawer.addView(TextView(ui).apply {
            text = "更多应用"
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
            setTextColor(ink)
            gravity = Gravity.CENTER
        }, -1, dp(28))
        drawer.addView(TextView(ui).apply {
            text = "轻点小窗打开 · 长按固定或移除"
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
            setTextColor(secondary)
            gravity = Gravity.CENTER
            isSingleLine = true
        }, -1, dp(26))
        val grid = GridView(ui).apply {
            numColumns = if (geometry.full - geometry.rail >= dp(270)) 4 else 3
            gravity = Gravity.CENTER
            setSelector(android.R.color.transparent)
            isVerticalScrollBarEnabled = false
            adapter = library
        }
        drawer.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        drawer.pivotX = if (left) 0f else (geometry.full - geometry.rail).toFloat()
        drawer.pivotY = geometry.height - dp(33).toFloat()
        val viewport = FrameLayout(ui).apply { addView(drawer, -1, -1) }
        content.addView(viewport, FrameLayout.LayoutParams(geometry.full - geometry.rail, -1,
            if (left) Gravity.LEFT else Gravity.RIGHT).apply {
            if (left) leftMargin = geometry.rail else rightMargin = geometry.rail
        })
    }

    private fun restartTimeout() {
        main.removeCallbacks(timeout)
        if (!closed && !exiting) main.postDelayed(timeout, if (expanded) 20000L else 7000L)
    }

    private fun frame() = SidebarMotion.frame(pose, leftEdge, geometry.rail, geometry.full, dp(9))

    // 仅在面板完全填满窗口后启用局部模糊。
    private fun blur(enabled: Boolean) {
        val window = dialog.window ?: return
        val radius = if (enabled) dp(24) else 0
        if (useBlur && radius != lastBlur) {
            useBlur = runCatching { window.setBackgroundBlurRadius(radius) }.isSuccess
            lastBlur = radius
        }
    }

    // 动画只在视图内裁切和位移，保持窗口缓冲区尺寸稳定。
    private fun present(value: SidebarMotion.Pose) {
        if (closed) return
        pose = value
        val state = frame()
        content.alpha = state.alpha
        content.reveal(state.width)
        rail.translationX = state.railShift
        drawer.translationX = state.drawerShift
        drawer.scaleX = state.drawerScale
        drawer.scaleY = state.drawerScale
        drawer.alpha = state.drawerAlpha
        if (drawer.visibility == View.VISIBLE) more.invalidate()
    }

    private fun stopMotion() {
        val running = motion ?: return
        motion = null
        running.removeAllUpdateListeners()
        running.removeAllListeners()
        running.cancel()
    }

    private fun transition() {
        stopMotion()
        val plan = SidebarMotion.Transition(pose, !exiting, expanded)
        val window = dialog.window ?: return finish(this)
        blur(false)
        if (expanded && !exiting && window.attributes.width != geometry.full) {
            window.setLayout(geometry.full, geometry.height)
        }
        fun update(value: SidebarMotion.Pose) {
            runCatching { present(value) }.onFailure {
                Lg.w("LgRightSidebar", "animation failed ${it.javaClass.simpleName}")
                finish(this)
            }
        }
        fun settle() {
            if (closed) return
            if (exiting) return finish(this)
            if (pose != plan.end) update(plan.end)
            if (!expanded) {
                drawer.visibility = View.INVISIBLE
                if (window.attributes.width != geometry.rail) window.setLayout(geometry.rail, geometry.height)
            }
            blur(true)
            bindLibraryIfIdle()
            if (!loaded && !loading) {
                loading = true
                work({ apps.all() }) { rows ->
                    loading = false
                    loaded = rows != null
                    pendingLibrary = rows.orEmpty()
                    bindLibraryIfIdle()
                }
            }
            val origin = IntArray(2)
            content.getLocationOnScreen(origin)
            Lg.i("LgRightSidebar", "settled expanded=$expanded width=${window.attributes.width} blur=$lastBlur release=$releaseY center=${origin[1] + content.height / 2}")
        }
        if (plan.durationMs == 0L || !ValueAnimator.areAnimatorsEnabled()) return settle()
        val animator = ValueAnimator.ofFloat(0f, 1f)
        motion = animator
        animator.duration = plan.durationMs
        animator.interpolator = LinearInterpolator()
        animator.addUpdateListener { running ->
            if (motion === running) update(plan.at(running.animatedFraction))
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (animation !== motion) return
                motion = null
                settle()
            }
        })
        animator.start()
    }

    private fun hide() {
        if (closed || exiting) return
        exiting = true
        main.removeCallbacks(timeout)
        content.cancelPendingInputEvents()
        val window = dialog.window ?: return finish(this)
        if (!dialog.isShowing || !window.decorView.isAttachedToWindow) return finish(this)
        main.postDelayed(exitGuard, 420L)
        runCatching {
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            transition()
        }.onFailure {
            Lg.w("LgRightSidebar", "exit failed ${it.javaClass.simpleName}")
            finish(this)
        }
    }

    private fun toggleDrawer(show: Boolean) {
        if (closed || exiting || show == expanded) return
        expanded = show
        restartTimeout()
        if (show) drawer.visibility = View.VISIBLE else drawer.cancelPendingInputEvents()
        more.contentDescription = if (show) "收起更多应用" else "更多应用"
        transition()
        if (show && loaded && library.count == 0 && pendingLibrary == null) notice("暂无可用应用")
    }

    // 侧栏入场后预排首屏网格，避免在抽屉展开帧创建整屏图标。
    private fun bindLibraryIfIdle() {
        if (closed || exiting || motion != null) return
        val rows = pendingLibrary ?: return
        pendingLibrary = null
        library.replace(rows)
        if (expanded && library.count == 0) notice("暂无可用应用")
    }

    private fun refreshRecent() {
        val rows = SidebarPins.recentSlots(candidates, pinnedNames, geometry.recentSlots) { it.component.packageName }
        recent.replace(rows)
    }

    private fun updatePins(items: List<App>) {
        val unique = items.distinctBy { it.component.packageName }
        pinnedNames = unique.map { it.component.packageName }.toSet()
        refreshRecent()
        pins.replace(unique)
        add.visibility = if (unique.isEmpty()) View.VISIBLE else View.GONE
        library.notifyDataSetChanged()
    }

    private fun togglePin(app: App) {
        if (closed || exiting || editing) return
        val name = app.component.packageName
        val pin = name !in pinnedNames
        editing = true
        work({
            apps.setPinned(app, pin)
            apps.pinned()
        }) { updated ->
            editing = false
            if (updated != null) updatePins(updated)
            if ((name in pinnedNames) != pin) notice("固定列表更新失败")
            restartTimeout()
        }
    }

    private fun launch(app: App) {
        if (closed || exiting) return
        val lock = ui.getSystemService(KeyguardManager::class.java)
        if (lock.isKeyguardLocked || lock.isDeviceLocked || !ui.getSystemService(PowerManager::class.java).isInteractive) {
            finish(this)
            return
        }
        if (runCatching { apps.launch(app) }.getOrDefault(false)) hide()
        else notice("该应用暂时无法以小窗打开")
    }

    private fun notice(text: String) {
        runCatching { Toast.makeText(ui.applicationContext, text, Toast.LENGTH_SHORT).show() }
    }

    // 后台加载可展示的应用和图标，窗口关闭后丢弃未交付的结果。
    private fun <T> work(read: () -> T, deliver: (T?) -> Unit) {
        if (closed || exiting) return
        io.execute {
            if (closed || exiting) return@execute
            val result = runCatching(read).onFailure {
                Lg.w("LgRightSidebar", "read failed ${it.javaClass.simpleName}")
            }.getOrNull()
            if (!closed && !exiting) main.post {
                if (!closed && !exiting) runCatching { deliver(result) }.onFailure {
                    Lg.w("LgRightSidebar", "bind failed ${it.javaClass.simpleName}")
                }
            }
        }
    }

    private inner class AppsAdapter(private val grid: Boolean) : BaseAdapter() {
        private var items = emptyList<App>()
        fun replace(value: List<App>) {
            items = value
            notifyDataSetChanged()
        }
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
            val cell = recycled as? Cell ?: Cell(grid)
            cell.bind(items[position])
            return cell
        }
    }

    // 在工作线程按显示尺寸绘制图标，首帧只合成位图。
    private fun prepareIcon(app: App): Drawable? {
        val source = apps.icon(app) ?: return null
        val side = dp(42)
        val bounds = source.copyBounds()
        return try {
            val bitmap = Bitmap.createBitmap(ui.resources.displayMetrics, side, side, Bitmap.Config.ARGB_8888)
            source.setBounds(0, 0, side, side)
            source.draw(Canvas(bitmap))
            bitmap.prepareToDraw()
            BitmapDrawable(ui.resources, bitmap)
        } catch (error: RuntimeException) {
            Lg.w("LgRightSidebar", "icon fallback ${error.javaClass.simpleName}")
            source
        } finally {
            source.bounds = bounds
        }
    }

    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        textAlign = Paint.Align.CENTER
        density = this@SidebarPanel.density
        textSize = 11f * density
    }
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0xff83cbff.toInt() else 0xff0066c9.toInt()
    }

    // 图标、标题和固定标记共用一个视图，复用网格单元时只更新内容。
    private inner class Cell(private val grid: Boolean) : ImageView(ui) {
        private var item: App? = null
        private var pinned = false
        private var label = ""

        init {
            layoutParams = android.widget.AbsListView.LayoutParams(-1, dp(if (grid) 78 else 54))
            scaleType = ScaleType.FIT_CENTER
            setPadding(0, dp(6), 0, dp(if (grid) 30 else 6))
            setOnClickListener { if (!grid || expanded) item?.let { launch(it) } }
            setOnLongClickListener {
                if (!grid || expanded) item?.let { togglePin(it) }
                true
            }
        }

        private fun updateLabel() {
            if (!grid || width <= 0) return
            label = TextUtils.ellipsize(item?.title.orEmpty(), labelPaint, width.toFloat(), TextUtils.TruncateAt.END).toString()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            updateLabel()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!grid) return
            val baseline = height - dp(12) - (labelPaint.ascent() + labelPaint.descent()) * .5f
            canvas.drawText(label, width * .5f, baseline, labelPaint)
            if (pinned) canvas.drawCircle(width - 9f * density, 8f * density, 3f * density, pinPaint)
        }

        fun bind(app: App) {
            val pkg = app.component.packageName
            pinned = pkg in pinnedNames
            contentDescription = if (pinned) "${app.title}，长按取消固定" else "${app.title}，长按固定"
            val previous = item
            item = app
            updateLabel()
            invalidate()
            if (previous?.component == app.component && previous.taskId == app.taskId) return
            resetMotion()
            setImageDrawable(null)
            val cached = icons.get(pkg)
            if (cached != null) showIcon(cached.newDrawable(resources))
            else work({ prepareIcon(app) }) { icon ->
                if (icon != null) {
                    icon.constantState?.let { icons.put(pkg, it) }
                    if (item?.component == app.component && item?.taskId == app.taskId) showIcon(icon)
                }
            }
        }

        private fun resetMotion() {
            animate().cancel()
            alpha = 1f
            scaleX = 1f
            scaleY = 1f
        }

        override fun onDetachedFromWindow() {
            resetMotion()
            super.onDetachedFromWindow()
        }

        private fun showIcon(drawable: Drawable) {
            setImageDrawable(drawable)
            if (grid || motion != null) return
            alpha = 0f
            scaleX = .78f
            scaleY = .78f
            animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(160L).start()
        }
    }

    private inner class GridButton(private val plus: Boolean = false) : View(ui) {
        private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }

        init {
            contentDescription = if (plus) "添加固定应用" else "更多应用"
            isFocusable = true
            setOnClickListener { toggleDrawer(plus || !expanded) }
        }

        override fun onDraw(canvas: Canvas) {
            val x = width * .5f
            val y = height * .5f
            if (plus) {
                val t = dp(1).toFloat()
                val r = dp(9).toFloat()
                canvas.drawRoundRect(x - t, y - r, x + t, y + r, t, t, brush)
                canvas.drawRoundRect(x - r, y - t, x + r, y + t, t, t, brush)
            } else {
                val t = pose.drawer
                val spacing = density * (8f - 4f * t)
                val r = density * 2.5f * (1f - t)
                val save = canvas.save()
                canvas.rotate(t * 45f, x, y)
                brush.alpha = ((1f - t) * 255f).roundToInt()
                for (i in -1..1) for (j in -1..1) {
                    val cx = x + i * spacing
                    val cy = y + j * spacing
                    canvas.drawRoundRect(cx - r, cy - r, cx + r, cy + r, density, density, brush)
                }
                if (t > 0f) {
                    brush.alpha = (255f * t).roundToInt()
                    val arm = density * 11f * t
                    val stroke = density * 1.3f
                    canvas.drawRoundRect(x - stroke, y - arm, x + stroke, y + arm, stroke, stroke, brush)
                    canvas.drawRoundRect(x - arm, y - stroke, x + arm, y + stroke, stroke, stroke, brush)
                }
                brush.alpha = 255
                canvas.restoreToCount(save)
            }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        stopMotion()
        content.cancelPendingInputEvents()
        main.removeCallbacksAndMessages(null)
        io.shutdownNow()
        icons.evictAll()
        if (registered) runCatching { ui.applicationContext.unregisterReceiver(events) }
        runCatching { dialog.dismiss() }
        Lg.i("LgRightSidebar", "dismissed")
    }
}
