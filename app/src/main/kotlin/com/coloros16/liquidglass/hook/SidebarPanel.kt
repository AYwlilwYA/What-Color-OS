package com.coloros16.liquidglass.hook

import android.app.Dialog
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.TextUtils
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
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
    private val timeout = Runnable { finish(this) }
    @Volatile private var closed = false
    private var registered = false
    private var expanded = false
    private var loading = false
    private var loaded = false
    private var editing = false
    private var pinnedNames = emptySet<String>()
    private lateinit var geometry: SidebarWindowLayout.Position
    private lateinit var current: App
    private val recent = AppsAdapter(false)
    private val pins = AppsAdapter(false)
    private val library = AppsAdapter(true)
    private val content = FrameLayout(ui)
    private val drawer = LinearLayout(ui)
    private val pinArea = FrameLayout(ui)
    private val more = GridButton()
    private val add = GridButton(plus = true)
    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish(this@SidebarPanel)
    }
    private val dialog = object : Dialog(ui, android.R.style.Theme_Translucent_NoTitleBar) {
        private var focused = false

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                finish(this@SidebarPanel)
                return true
            }
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) main.removeCallbacks(timeout)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) restartTimeout()
            return super.dispatchTouchEvent(ev)
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode != KeyEvent.KEYCODE_BACK || !expanded) return super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_UP) toggleDrawer(false)
            return true
        }

        override fun onWindowFocusChanged(hasFocus: Boolean) {
            super.onWindowFocusChanged(hasFocus)
            if (focused && !hasFocus && !closed) main.post(timeout)
            focused = hasFocus
        }
    }

    fun open(foreground: App, y: Float, left: Boolean) {
        current = foreground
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
        window.setGravity(geometry.gravity)
        window.attributes = window.attributes.apply {
            title = "RightBackSidebar"
            x = dp(9)
            this.y = geometry.top
            width = geometry.rail
            height = geometry.height
        }
        val blur = runCatching { wm.isCrossWindowBlurEnabled }.getOrDefault(false)
        window.setBackgroundDrawable(GradientDrawable().apply {
            cornerRadius = dp(31).toFloat()
            val alpha = if (blur) 0x99 else 0xdc
            setColor(if (night) Color.argb(alpha, 22, 26, 35) else Color.argb(alpha, 245, 248, 255))
            setStroke(maxOf(1, (density * .7f).roundToInt()), 0x99ffffff.toInt())
        })
        window.decorView.clipToOutline = true
        if (blur) runCatching { window.setBackgroundBlurRadius(dp(24)) }
        buildViews(left)
        dialog.setContentView(content)
        window.setLayout(geometry.rail, geometry.height)
        dialog.setCanceledOnTouchOutside(true)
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
        Lg.i("LgRightSidebar", "shown left=$left blur=$blur night=$night")
    }

    private fun buildViews(left: Boolean) {
        val rail = LinearLayout(ui).apply {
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
        drawer.visibility = View.GONE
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
        content.addView(drawer, FrameLayout.LayoutParams(geometry.full - geometry.rail, -1,
            if (left) Gravity.RIGHT else Gravity.LEFT))
    }

    private fun restartTimeout() {
        main.removeCallbacks(timeout)
        if (!closed) main.postDelayed(timeout, if (expanded) 20000L else 7000L)
    }

    private fun toggleDrawer(show: Boolean) {
        if (closed || show == expanded) return
        expanded = show
        restartTimeout()
        drawer.animate().cancel()
        drawer.visibility = if (show) View.VISIBLE else View.GONE
        dialog.window?.setLayout(if (show) geometry.full else geometry.rail, geometry.height)
        more.invalidate()
        more.contentDescription = if (show) "收起更多应用" else "更多应用"
        if (!show) return
        drawer.alpha = 0f
        drawer.animate().alpha(1f).setDuration(150L).start()
        if (!loaded && !loading) {
            loading = true
            work({ apps.all() }) { rows ->
                loading = false
                loaded = rows != null
                library.replace(rows.orEmpty().distinctBy { it.component.packageName })
                if (library.count == 0) notice("暂无可用应用")
            }
        }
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
        if (closed || editing) return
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
        if (closed) return
        val lock = ui.getSystemService(KeyguardManager::class.java)
        if (lock.isKeyguardLocked || lock.isDeviceLocked || !ui.getSystemService(PowerManager::class.java).isInteractive) {
            finish(this)
            return
        }
        if (runCatching { apps.launch(app) }.getOrDefault(false)) finish(this)
        else notice("该应用暂时无法以小窗打开")
    }

    private fun notice(text: String) {
        runCatching { Toast.makeText(ui.applicationContext, text, Toast.LENGTH_SHORT).show() }
    }

    // 后台加载可展示的应用和图标，窗口关闭后丢弃未交付的结果。
    private fun <T> work(read: () -> T, deliver: (T?) -> Unit) {
        if (closed) return
        io.execute {
            if (closed) return@execute
            val result = runCatching(read).onFailure {
                Lg.w("LgRightSidebar", "read failed ${it.javaClass.simpleName}")
            }.getOrNull()
            if (!closed) main.post {
                if (!closed) runCatching { deliver(result) }.onFailure {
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

    private inner class Cell(private val grid: Boolean) : FrameLayout(ui) {
        private val image = ImageView(ui).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        private val label = if (grid) TextView(ui).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
            setTextColor(ink)
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        } else null
        private val mark = View(ui).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (night) 0xff83cbff.toInt() else 0xff0066c9.toInt()) }
        }
        private var item: App? = null

        init {
            layoutParams = android.widget.AbsListView.LayoutParams(-1, dp(if (grid) 78 else 54))
            addView(image, LayoutParams(dp(42), dp(42), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(6) })
            if (label != null) {
                addView(label, LayoutParams(-1, dp(24), Gravity.BOTTOM))
                addView(mark, LayoutParams(dp(6), dp(6), Gravity.TOP or Gravity.RIGHT).apply {
                    topMargin = dp(5)
                    rightMargin = dp(6)
                })
            }
            setOnClickListener { item?.let { launch(it) } }
            setOnLongClickListener { item?.let { togglePin(it) }; true }
        }

        fun bind(app: App) {
            label?.text = app.title
            val pkg = app.component.packageName
            val pinned = pkg in pinnedNames
            contentDescription = if (pinned) "${app.title}，长按取消固定" else "${app.title}，长按固定"
            mark.visibility = if (pinned) VISIBLE else GONE
            if (item?.component == app.component && item?.taskId == app.taskId) {
                item = app
                return
            }
            item = app
            image.animate().cancel()
            image.setImageDrawable(null)
            val cached = icons.get(pkg)
            if (cached != null) showIcon(cached.newDrawable(resources))
            else work({ apps.icon(app) }) { icon ->
                if (icon != null) {
                    icon.constantState?.let { icons.put(pkg, it) }
                    if (item?.component == app.component && item?.taskId == app.taskId) showIcon(icon)
                }
            }
        }

        private fun showIcon(drawable: Drawable) {
            image.setImageDrawable(drawable)
            image.alpha = 0f
            image.scaleX = .78f
            image.scaleY = .78f
            image.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(160L).start()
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
                val spacing = dp(if (expanded) 7 else 8).toFloat()
                val r = density * 2.5f
                for (i in -1..1) for (j in -1..1) {
                    val cx = x + i * spacing
                    val cy = y + j * spacing
                    canvas.drawRoundRect(cx - r, cy - r, cx + r, cy + r, density, density, brush)
                }
            }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        main.removeCallbacksAndMessages(null)
        io.shutdownNow()
        icons.evictAll()
        if (registered) runCatching { ui.applicationContext.unregisterReceiver(events) }
        runCatching { dialog.dismiss() }
        Lg.i("LgRightSidebar", "dismissed")
    }
}
