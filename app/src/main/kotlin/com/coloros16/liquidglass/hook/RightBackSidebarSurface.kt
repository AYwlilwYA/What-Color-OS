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
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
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

@Suppress("DEPRECATION")
internal object RightBackSidebarSurface {
    private const val TAG = "LgRightSidebar"
    private const val TYPE = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    private val main = Handler(Looper.getMainLooper())
    private var shown: Panel? = null

    private data class Item(val id: Int, val app: ComponentName, val label: CharSequence, val icon: Drawable)

    // 仅接收当前解锁用户的任务，无法核验时放行原返回。
    private class Tasks(private val context: Context) {
        val am = context.getSystemService(ActivityManager::class.java)
        private val pm = context.packageManager
        private val user = ActivityManager::class.java.getMethod("getCurrentUser").invoke(null) as Int
        private val taskUser = TaskInfo::class.java.getField("userId")
        private val blocked: Set<String>

        init {
            val users = context.getSystemService(UserManager::class.java)
            val session = UserHandle::class.java.getMethod("getIdentifier").invoke(Process.myUserHandle())
            check(session == user && users.isUserUnlocked && !users.isManagedProfile)
            check(am.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE)
            val type = Class.forName("com.oplus.app.OPlusAccessControlManager")
            val access = type.getMethod("getInstance").invoke(null)
            val current = type.getField("USER_CURRENT").getInt(null)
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

        fun item(task: TaskInfo): Item? {
            if (taskUser.getInt(task) != user || task.taskId < 0 || !task.isRunning ||
                task.baseIntent.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS != 0) return null
            val top = task.topActivity ?: return null
            val pkg = top.packageName
            if (pkg == context.packageName || pkg in blocked || task.baseActivity?.packageName != pkg) return null
            val info = pm.getActivityInfo(top, 0)
            val app = info.applicationInfo
            if (!app.enabled || !info.enabled || UserHandle.getUserHandleForUid(app.uid) != Process.myUserHandle() ||
                app.flags and ApplicationInfo.FLAG_SUSPENDED != 0 ||
                info.flags and (ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS or ActivityInfo.FLAG_NO_HISTORY) != 0) return null
            val launch = pm.getLaunchIntentForPackage(pkg)?.component ?: return null
            val entry = pm.getActivityInfo(launch, 0)
            if (!entry.exported || !entry.enabled || entry.packageName != pkg) return null
            return Item(task.taskId, top, app.loadLabel(pm), app.loadIcon(pm))
        }

        fun current(): Item? = am.getRunningTasks(1).firstOrNull()?.let { item(it) }

        fun recent(): List<ActivityManager.RecentTaskInfo> = am.getRecentTasks(18, 0)
    }

    private fun unlocked(c: Context): Boolean {
        val lock = c.getSystemService(KeyguardManager::class.java)
        return c.getSystemService(PowerManager::class.java).isInteractive &&
            !lock.isKeyguardLocked && !lock.isDeviceLocked
    }

    fun show(context: Context, yPx: Float): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper() || !yPx.isFinite() || shown != null) return false
        return try {
            if (!unlocked(context) || !Settings.canDrawOverlays(context)) return declined("window")
            val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
                ?: return declined("display")
            val ui = context.createWindowContext(display, TYPE, null)
            val tasks = Tasks(ui)
            val current = tasks.current() ?: return declined("current")
            val items = arrayListOf(current)
            val seen = hashSetOf(current.app.packageName)
            for (task in tasks.recent()) {
                val name = task.topActivity?.packageName ?: continue
                if (name in seen) continue
                val item = runCatching { tasks.item(task) }.getOrNull() ?: continue
                seen.add(name)
                items.add(item)
                if (items.size >= 6) break
            }
            if (items.size < 2) return declined("empty")
            if (!unlocked(ui)) return declined("locked")
            val panel = Panel(ui)
            shown = panel
            panel.open(items, yPx)
            true
        } catch (error: Throwable) {
            dismiss()
            declined(error.javaClass.simpleName)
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

        fun open(items: List<Item>, gestureY: Float) {
            val bounds = wm.currentWindowMetrics
            val insets = bounds.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val safeHeight = bounds.bounds.height() - insets.top - insets.bottom - dp(16)
            val size = dp(58)
            val count = minOf(items.size, (safeHeight - dp(25)) / size)
            check(count >= 2)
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
                    setImageDrawable(item.icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    val pad = dp(if (index == 0) 6 else 9)
                    setPadding(pad, pad, pad, pad)
                    contentDescription = item.label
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
                strip.addView(icon, size, size)
                if (index == 0) {
                    val divider = View(ui).apply { setBackgroundColor(0x40ffffff) }
                    strip.addView(divider, LinearLayout.LayoutParams(dp(34), dp(1)).apply {
                        topMargin = dp(5)
                        bottomMargin = dp(5)
                    })
                }
            }
            val height = count * size + dp(25)
            val lp = WindowManager.LayoutParams(dp(70), height, TYPE,
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM, PixelFormat.TRANSLUCENT).apply {
                gravity = Gravity.TOP or Gravity.RIGHT
                x = dp(8)
                this.y = (gestureY - insets.top - size / 2 - dp(7)).roundToInt().coerceIn(dp(8), safeHeight - height + dp(8))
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
            Lg.i(TAG, "shown count=$count")
        }

        private fun switchTo(item: Item) {
            if (!unlocked(ui)) return
            runCatching {
                val tasks = Tasks(ui)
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
