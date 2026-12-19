package com.coloros16.liquidglass.hook

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.TaskInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageItemInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import com.coloros16.liquidglass.log.Lg
import kotlin.math.roundToInt

internal object SidebarWindowLayout {
    data class Position(val gravity: Int, val count: Int, val height: Int, val top: Int, val reverse: Boolean = false)

    // 靠近底部时向上展开，保留当前应用图标的中心。
    fun expandFrom(left: Boolean, y: Float, count: Int, top: Int, available: Int, density: Float): Position? {
        val anchor = place(left, y, 1, top, available, density) ?: return null
        val edge = (8 * density).roundToInt()
        val above = anchor.top - edge
        val below = available - anchor.top - anchor.height - edge
        val room = anchor.height + maxOf(above, below) + edge * 2
        val full = place(left, y, count, top, room, density) ?: return null
        val reverse = full.height - anchor.height > below
        return full.copy(top = if (reverse) anchor.top + anchor.height - full.height else anchor.top, reverse = reverse)
    }

    fun place(left: Boolean, y: Float, count: Int, top: Int, available: Int, density: Float): Position? {
        if (!y.isFinite() || !density.isFinite() || density <= 0f || count < 1) return null
        fun dp(n: Int) = (density * n).roundToInt()
        val edge = dp(8)
        val size = dp(58)
        val single = size + 2 * dp(7)
        val divider = dp(1) + 2 * dp(5)
        val room = available - 2 * edge
        if (size <= 0 || room < single) return null
        val slots = minOf(count, 6, 1 + (room - single - divider).coerceAtLeast(0) / size)
        val height = single + (slots - 1) * size + if (slots > 1) divider else 0
        val offset = (y - top - size / 2 - dp(7)).roundToInt().coerceIn(edge, available - height - edge)
        return Position(Gravity.TOP or (if (left) Gravity.LEFT else Gravity.RIGHT), slots, height, offset)
    }
}

internal class SidebarPreviewSlot<T : Any> {
    private var owner: Any? = null
    private var value: T? = null

    fun store(token: Any, item: T) {
        owner = token
        value = item
    }

    fun take(token: Any): T? {
        if (owner !== token) return null
        val result = value
        clear()
        return result
    }

    fun clear() {
        owner = null
        value = null
    }
}

@Suppress("DEPRECATION")
internal object RightBackSidebarSurface {
    private const val TAG = "LgRightSidebar"
    private const val TYPE = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    private val main = Handler(Looper.getMainLooper())
    private var shown: Panel? = null
    private data class Pending(val context: Context, val id: Int, val app: ComponentName, val y: Float, val left: Boolean)
    private val pending = SidebarPreviewSlot<Pending>()

    private data class Item(val id: Int, val app: ComponentName, val info: PackageItemInfo, val home: Boolean = false)

    private class Unavailable(val reason: String) : IllegalStateException()
    private fun homeIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    // 仅接收当前解锁用户的任务，无法核验时放行原返回。
    private class Tasks(private val context: Context) {
        val am = context.getSystemService(ActivityManager::class.java)
        private val pm = context.packageManager
        private val user = ActivityManager::class.java.getMethod("getCurrentUser").invoke(null) as Int
        private val taskUser = TaskInfo::class.java.getField("userId")
        private val display = TaskInfo::class.java.getField("displayId")
        private val blocked: Set<String>
        private val desktop by lazy {
            pm.resolveActivity(homeIntent(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        }

        init {
            val users = context.getSystemService(UserManager::class.java)
            val session = UserHandle::class.java.getMethod("getIdentifier").invoke(Process.myUserHandle())
            if (session != user || !users.isUserUnlocked || users.isManagedProfile) throw Unavailable("profile")
            if (am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE) throw Unavailable("pinned")
            val type = Class.forName("com.oplus.app.OPlusAccessControlManager")
            val access = type.getMethod("getInstance").invoke(null)
            val current = user
            val args = arrayOf(String::class.java, Integer.TYPE)
            val enabled = type.getMethod("getAccessControlEnabled", *args)
            val list = type.getMethod("getAccessControlAppsInfo", *args)
            blocked = buildSet {
                for (mode in listOf("type_encrypt", "type_hide")) {
                    if (enabled.invoke(access, mode, current) != true) continue
                    val map = list.invoke(access, mode, current) as Map<*, *>
                    for (key in map.keys) add(key as String)
                }
            }
        }

        private fun eligible(info: ActivityInfo): Boolean {
            val app = info.applicationInfo
            return info.enabled && app.enabled && app.packageName != context.packageName &&
                app.packageName !in blocked && UserHandle.getUserHandleForUid(app.uid) == Process.myUserHandle() &&
                app.flags and ApplicationInfo.FLAG_SUSPENDED == 0 &&
                info.flags and (ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS or ActivityInfo.FLAG_NO_HISTORY) == 0
        }

        fun item(task: TaskInfo, foreground: Boolean = false): Item? {
            if (taskUser.getInt(task) != user || display.getInt(task) != Display.DEFAULT_DISPLAY ||
                task.taskId < 0 || !task.isRunning ||
                task.baseIntent.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS != 0) return null
            val top = task.topActivity ?: return null
            val pkg = top.packageName
            if ((task.baseActivity ?: task.baseIntent.component)?.packageName != pkg) return null
            val info = pm.getActivityInfo(top, 0)
            if (!eligible(info)) return null
            val launch = pm.getLaunchIntentForPackage(pkg)?.component
            val entry = if (launch != null) pm.getActivityInfo(launch, 0)
                else if (foreground) desktop else null
            if (entry == null || !entry.exported || !eligible(entry) || entry.packageName != pkg) return null
            val app = info.applicationInfo
            return Item(task.taskId, top, app)
        }

        fun home(current: Item): Item? {
            val info = desktop ?: return null
            if (info.packageName == current.app.packageName || info.packageName == "android" ||
                !info.exported || !eligible(info)) return null
            return Item(-1, ComponentName(info.packageName, info.name), info, true)
        }

        // 只使用主屏最前任务，取不到时仅允许唯一可见的最近任务。
        fun current(): Item? {
            val primary = runCatching { am.getRunningTasks(8) }.getOrNull()
                ?.firstOrNull { display.getInt(it) == Display.DEFAULT_DISPLAY }
            val task = primary ?: recent().singleOrNull {
                display.getInt(it) == Display.DEFAULT_DISPLAY && it.isVisible
            } ?: throw Unavailable("no-visible-task")
            return item(task, foreground = true)
        }

        fun recent(): List<ActivityManager.RecentTaskInfo> = am.getRecentTasks(18, 0)
    }

    private fun unlocked(c: Context): Boolean {
        val lock = c.getSystemService(KeyguardManager::class.java)
        return c.getSystemService(PowerManager::class.java).isInteractive &&
            !lock.isKeyguardLocked && !lock.isDeviceLocked
    }

    // 仅校验系统指示条能否展示四格，松手展开时再加载应用图标。
    fun preview(token: Any, context: Context, yPx: Float, left: Boolean): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper() || !yPx.isFinite() || shown != null) return false
        pending.clear()
        return try {
            if (!unlocked(context)) return declined("locked")
            if (!Settings.canDrawOverlays(context)) return declined("overlay-permission")
            val current = Tasks(context).current() ?: return declined("current-ineligible")
            if (!unlocked(context)) return declined("locked")
            pending.store(token, Pending(context, current.id, current.app, yPx, left))
            Lg.i(TAG, "preview grid left=$left")
            true
        } catch (error: Throwable) {
            declined((error as? Unavailable)?.reason ?: "preview-${error.javaClass.simpleName}")
        }
    }

    fun hidePreview(token: Any) {
        pending.take(token)
    }

    fun expand(token: Any): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) return declined("thread")
        val original = pending.take(token) ?: return declined("preview-mismatch")
        if (shown != null) return declined("already-visible")
        val context = original.context
        var stage = "display"
        return try {
            if (!unlocked(context)) return declined("locked")
            if (!Settings.canDrawOverlays(context)) return declined("overlay-permission")
            val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
                ?: return declined("display")
            val ui = context.createWindowContext(display, TYPE, null)
            stage = "user-or-app-lock"
            val tasks = Tasks(ui)
            stage = "foreground"
            val current = tasks.current() ?: return declined("current-ineligible")
            if (current.id != original.id || current.app != original.app) return declined("foreground-changed")
            val items = arrayListOf(current)
            val seen = hashSetOf(current.app.packageName)
            val recent = runCatching { tasks.recent() }.getOrElse {
                Lg.i(TAG, "recent unavailable ${it.javaClass.simpleName}")
                emptyList()
            }
            for (task in recent) {
                val name = task.topActivity?.packageName ?: continue
                if (name in seen) continue
                val item = runCatching { tasks.item(task) }.getOrNull() ?: continue
                seen.add(name)
                items.add(item)
                if (items.size >= 6) break
            }
            if (items.size == 1) runCatching { tasks.home(current) }.getOrNull()?.let { items.add(it) }
            stage = "window"
            if (!unlocked(ui)) return declined("locked")
            val panel = Panel(ui)
            shown = panel
            panel.open(items, original.y, original.left)
            true
        } catch (error: Throwable) {
            dismiss()
            declined((error as? Unavailable)?.reason ?: "$stage-${error.javaClass.simpleName}")
        }
    }

    private fun declined(reason: String): Boolean {
        Lg.i(TAG, "skipped reason=$reason")
        return false
    }

    fun dismiss() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { dismiss() }
            return
        }
        pending.clear()
        val panel = shown ?: return
        shown = null
        panel.close()
    }

    private class Panel(private val ui: Context) {
        private val wm = ui.getSystemService(WindowManager::class.java)
        private val density = ui.resources.displayMetrics.density
        private fun dp(n: Int) = (n * density).roundToInt()
        private var registered = false
        private val hide = Runnable { if (shown === this) dismiss() }
        private val events = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = hide.run()
        }
        private val strip = object : LinearLayout(ui) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE ||
                    (event.actionMasked == MotionEvent.ACTION_DOWN &&
                        (event.x < 0 || event.x >= width || event.y < 0 || event.y >= height))) {
                    hide.run()
                    return true
                }
                return super.dispatchTouchEvent(event)
            }

            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
                if (event.action == KeyEvent.ACTION_UP) hide.run()
                return true
            }

            override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
                super.onWindowFocusChanged(hasWindowFocus)
                if (!hasWindowFocus) post(hide)
            }

            override fun onDetachedFromWindow() {
                super.onDetachedFromWindow()
                if (shown === this@Panel) main.post(hide)
            }
        }

        fun open(items: List<Item>, gestureY: Float, left: Boolean) {
            val bounds = wm.currentWindowMetrics
            val insets = bounds.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val position = SidebarWindowLayout.expandFrom(left, gestureY, items.size, insets.top,
                bounds.bounds.height() - insets.top - insets.bottom, density) ?: throw Unavailable("size")
            val size = dp(58)
            val count = position.count
            strip.orientation = LinearLayout.VERTICAL
            strip.gravity = Gravity.CENTER_HORIZONTAL
            strip.setPadding(dp(6), dp(7), dp(6), dp(7))
            strip.elevation = dp(12).toFloat()
            strip.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xee424650.toInt(), 0xef17191f.toInt())).apply {
                cornerRadius = dp(30).toFloat()
                setStroke(dp(1), 0x55ffffff)
            }
            for (index in 0 until count) {
                val item = items[index]
                val icon = ImageView(ui).apply {
                    setImageDrawable(item.info.loadIcon(ui.packageManager))
                    val label = if (item.home) "返回桌面" else item.info.loadLabel(ui.packageManager)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    val pad = dp(if (index == 0) 6 else 9)
                    setPadding(pad, pad, pad, pad)
                    contentDescription = if (index == 0) "$label，收起侧栏" else label
                    isFocusable = true
                    background = android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(0x55ffffff), null,
                        GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
                    setOnClickListener {
                        if (shown === this@Panel) {
                            hide.run()
                            if (index != 0) switchTo(item)
                        }
                    }
                }
                strip.addView(icon, if (position.reverse) 0 else -1, LinearLayout.LayoutParams(size, size))
                if (index == 0 && count > 1) {
                    val divider = View(ui).apply { setBackgroundColor(0x40ffffff) }
                    strip.addView(divider, if (position.reverse) 0 else -1, LinearLayout.LayoutParams(dp(34), dp(1)).apply {
                        topMargin = dp(5)
                        bottomMargin = dp(5)
                    })
                }
            }
            val lp = WindowManager.LayoutParams(dp(70), position.height, TYPE,
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM, PixelFormat.TRANSLUCENT).apply {
                gravity = position.gravity
                x = dp(8)
                y = position.top
                title = "RightBackSidebar"
            }
            ui.applicationContext.registerReceiver(events, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
                addAction(Intent.ACTION_USER_BACKGROUND)
                addAction(Intent.ACTION_CONFIGURATION_CHANGED)
            }, Context.RECEIVER_NOT_EXPORTED)
            registered = true
            wm.addView(strip, lp)
            check(strip.parent != null)
            main.postDelayed(hide, 7000L)
            Lg.i(TAG, "shown count=$count left=$left home=${count > 1 && items[1].home}")
        }

        private fun switchTo(item: Item) {
            if (!unlocked(ui)) return
            runCatching {
                val tasks = Tasks(ui)
                if (item.home) {
                    val foreground = tasks.current() ?: return
                    if (tasks.home(foreground)?.app != item.app || !unlocked(ui)) return
                    ui.startActivity(homeIntent().setComponent(item.app))
                    Lg.i(TAG, "home selected")
                    return
                }
                val target = tasks.recent().firstOrNull { it.taskId == item.id } ?: return
                val current = tasks.item(target) ?: return
                if (current.app != item.app || !unlocked(ui)) return
                tasks.am.moveTaskToFront(item.id, 0)
                Lg.i(TAG, "task selected")
            }.onFailure { Lg.w(TAG, "task unavailable ${it.javaClass.simpleName}") }
        }

        fun close() {
            main.removeCallbacks(hide)
            if (registered) runCatching { ui.applicationContext.unregisterReceiver(events) }
            if (strip.parent != null) runCatching { wm.removeViewImmediate(strip) }
            Lg.i(TAG, "dismissed")
        }
    }
}
