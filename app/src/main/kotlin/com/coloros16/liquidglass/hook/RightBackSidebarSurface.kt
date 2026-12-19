package com.coloros16.liquidglass.hook

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import com.coloros16.liquidglass.log.Lg
import kotlin.math.roundToInt

internal object SidebarWindowLayout {
    data class Position(
        val gravity: Int, val rail: Int, val full: Int, val height: Int, val top: Int, val recentSlots: Int,
    )

    fun place(left: Boolean, y: Float, top: Int, width: Int, available: Int, density: Float): Position? {
        if (!y.isFinite() || !density.isFinite() || density <= 0f) return null
        fun dp(n: Int) = (density * n).roundToInt()
        val edge = dp(9)
        val rail = dp(72)
        val full = minOf(dp(378), width - edge * 2)
        val height = minOf(dp(388), available - edge * 2)
        if (full < dp(250) || height < dp(202)) return null
        val anchor = (y - top - height * .5f).roundToInt().coerceIn(edge, available - edge - height)
        return Position(Gravity.TOP or (if (left) Gravity.LEFT else Gravity.RIGHT), rail, full,
            height, top + anchor, if (height >= dp(280)) 2 else 1)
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

internal object RightBackSidebarSurface {
    private const val TAG = "LgRightSidebar"
    private const val TYPE = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    private val main = Handler(Looper.getMainLooper())
    private var shown: SidebarPanel? = null
    private data class Pending(val context: Context, val id: Int, val app: ComponentName, val y: Float, val left: Boolean)
    private val pending = SidebarPreviewSlot<Pending>()

    private fun unlocked(c: Context): Boolean {
        val lock = c.getSystemService(KeyguardManager::class.java)
        return c.getSystemService(PowerManager::class.java).isInteractive &&
            !lock.isKeyguardLocked && !lock.isDeviceLocked
    }

    // 仅校验系统指示条能否展示四格，松手展开时再加载应用图标。
    fun preview(token: Any, context: Context, yPx: Float, left: Boolean): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper() || !yPx.isFinite()) return false
        if (shown?.exiting == true) dismiss()
        if (shown != null) return false
        pending.clear()
        return try {
            if (!unlocked(context)) return declined("locked")
            if (!Settings.canDrawOverlays(context)) return declined("overlay-permission")
            val current = SidebarApps(context).current() ?: return declined("current-ineligible")
            if (!unlocked(context)) return declined("locked")
            pending.store(token, Pending(context, current.taskId, current.component, yPx, left))
            Lg.i(TAG, "preview grid left=$left")
            true
        } catch (error: Throwable) {
            declined("preview-${error.javaClass.simpleName}")
        }
    }

    fun hidePreview(token: Any) {
        pending.take(token)
    }

    fun expand(token: Any, releaseY: Float): Boolean {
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
            stage = "foreground"
            val apps = SidebarApps(ui)
            val current = apps.current() ?: return declined("current-ineligible")
            if (current.taskId != original.id || current.component != original.app) return declined("foreground-changed")
            stage = "window"
            if (!unlocked(ui)) return declined("locked")
            val panel = SidebarPanel(ui, apps) { sender -> if (shown === sender) dismiss() }
            shown = panel
            panel.open(current, releaseY.takeIf { it.isFinite() } ?: original.y, original.left)
            true
        } catch (error: Throwable) {
            dismiss()
            declined("$stage-${error.javaClass.simpleName}")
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
}
