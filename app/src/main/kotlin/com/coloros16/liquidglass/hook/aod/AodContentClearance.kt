package com.coloros16.liquidglass.hook.aod

import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import com.coloros16.liquidglass.engine.AodContentPolicy
import com.coloros16.liquidglass.engine.AodContentPolicy.Mode
import com.coloros16.liquidglass.engine.AodContentPolicy.Snapshot
import com.coloros16.liquidglass.log.Lg
import java.lang.reflect.Field
import java.lang.reflect.Method

internal object AodContentClearance {
    private const val TAG = "LgAodStage"
    private const val DISPLAY = "com.oplus.systemui.aod.display.AODDisplayUtil"
    private const val ROW = "com.oplus.systemui.aod.aodclock.off.notification.NotificationLayout"
    private const val WIDGET = "com.oplus.keyguard.style.widgets.container.view.WidgetItemContainer"
    private val empty = Snapshot(Mode.UNKNOWN, 0f, false)
    private val ids = HashMap<String, Int>()
    private var access: Access? = null
    private var lastMask = -1

    // 只读宿主已有实例，避免初始化显示服务或触发副屏状态写入。
    private class Access(loader: ClassLoader) {
        private val type = runCatching { Class.forName(DISPLAY, false, loader) }.getOrNull()
        private val instance: Field? = runCatching { type?.getField("sInstance") }.getOrNull()
        private val getter: Method? = runCatching { type?.getMethod("getAODProcessType") }.getOrNull()

        fun process(): Int? = runCatching {
            instance?.get(null)?.let { getter?.invoke(it) as? Int }
        }.getOrNull()
    }

    private fun View.find(name: String): View? {
        val id = ids.getOrPut(name) { resources.getIdentifier(name, "id", "com.android.systemui") }
        return if (id != 0) findViewById(id) else null
    }

    private fun process(layer: View): Int? {
        val reading = access ?: Access(layer.context.classLoader).also { access = it }
        return reading.process()
    }

    fun panoramic(layer: View) = AodContentPolicy.mode(process(layer)) == Mode.PANORAMIC

    fun read(layer: View): Snapshot {
        if (Looper.myLooper() !== Looper.getMainLooper() || !layer.isAttachedToWindow) return empty
        val type = process(layer)
        val mode = AodContentPolicy.mode(type)
        val root = layer.rootView
        val height = layer.height.takeIf { it > 0 } ?: root.height
        if (height <= 0) return Snapshot(mode, 0f, false)
        val lookup = Lookup(layer, height)
        var local = Float.POSITIVE_INFINITY
        val classic = root.find("notification_layout")
        if (classic?.javaClass?.name == ROW) local = lookup.childrenTop(classic)
        local = minOf(local, lookup.childrenTop(root.find("aod_notification_icon_container")))
        if (mode == Mode.PANORAMIC) {
            local = minOf(local, lookup.childrenTop(root.find("aod_promoted_notification_frame")))
        }
        val stack = if (mode == Mode.PANORAMIC) {
            val shared = root.find("shared_notification_container")
            lookup.childrenTop(shared?.find("notification_stack_scroller"), rowsOnly = true)
        } else Float.POSITIVE_INFINITY
        val widget = if (mode == Mode.PANORAMIC) {
            lookup.widgetTop(root.find("keyguard_style_clock"))
        } else Float.POSITIVE_INFINITY
        val value = AodContentPolicy.resolve(mode, height.toFloat(),
            layer.resources.displayMetrics.density * 8f, local, stack, widget)
        val mask = mode.ordinal * 8 + (if (local.isFinite()) 1 else 0) +
            (if (stack.isFinite()) 2 else 0) + (if (widget.isFinite()) 4 else 0)
        if (mask != lastMask) {
            lastMask = mask
            Lg.i(TAG, "aod-clearance type=$type mode=$mode local=${local.isFinite()} rows=${stack.isFinite()} widget=${widget.isFinite()} safe=${value.safeTop}")
        }
        return value
    }

    private class Lookup(layer: View, private val height: Int) {
        private val visibleBounds = Rect()
        private val origin = IntArray(2).also { layer.getLocationOnScreen(it) }[1]
        private val rootY = IntArray(2).also { layer.rootView.getLocationOnScreen(it) }[1]
        private var budget = 96

        // 宿主让位时可能只把祖先的透明度归零，isShown 本身不会识别。
        private fun visible(view: View): Boolean {
            if (!view.isAttachedToWindow || !view.isShown || view.windowVisibility != View.VISIBLE ||
                view.height <= 0 || view.width <= 0) return false
            var item: View? = view
            while (item != null) {
                if (item.alpha <= .01f || item.transitionAlpha <= .01f) return false
                item = item.parent as? View
            }
            return true
        }

        private fun top(view: View): Float {
            if (!view.getGlobalVisibleRect(visibleBounds)) return Float.POSITIVE_INFINITY
            val y = visibleBounds.top + rootY - origin
            return if (y in 1 until height) y.toFloat() else Float.POSITIVE_INFINITY
        }

        fun childrenTop(container: View?, rowsOnly: Boolean = false): Float {
            if (container !is ViewGroup || !visible(container)) return Float.POSITIVE_INFINITY
            var min = Float.POSITIVE_INFINITY
            for (i in 0 until minOf(64, container.childCount)) {
                val child = container.getChildAt(i) ?: continue
                if (rowsOnly && !isNotificationRow(child)) continue
                if (visible(child)) min = minOf(min, top(child))
            }
            return min
        }

        private fun isNotificationRow(view: View): Boolean {
            var cls: Class<*>? = view.javaClass
            while (cls != null) {
                if (cls.name == "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow") return true
                cls = cls.superclass
            }
            return false
        }

        fun widgetTop(view: View?, depth: Int = 0): Float {
            if (budget-- <= 0 || view !is ViewGroup || depth > 12 || !visible(view)) return Float.POSITIVE_INFINITY
            if (view.javaClass.name == WIDGET) return childrenTop(view)
            var min = Float.POSITIVE_INFINITY
            for (i in 0 until view.childCount) {
                if (budget <= 0) break
                min = minOf(min, widgetTop(view.getChildAt(i), depth + 1))
            }
            return min
        }
    }
}
