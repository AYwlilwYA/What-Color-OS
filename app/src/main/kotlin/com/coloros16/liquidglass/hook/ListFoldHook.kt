package com.coloros16.liquidglass.hook

import android.content.SharedPreferences
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.AbsListView
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.ListFoldMotion
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.abs

object ListFoldHook {
    private const val TAG = "LiquidGlass"
    private val lists = WeakHashMap<ViewGroup, ListState>()
    private var registered: SharedPreferences? = null
    @Volatile private var stopped = false
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var unmount: (() -> Unit)? = null
    @Volatile private var enabled = false
    private var logged = false

    @Synchronized
    fun install(api: XposedInterface, classLoader: ClassLoader, packageName: String) {
        if (listener != null || packageName.isBlank()) return
        val prefs = try {
            Prefs.read(api)
        } catch (_: Throwable) { return }
        fun refresh() {
            if (stopped) return
            enabled = try {
                prefs.getBoolean(Prefs.KEY_MASTER, false) && prefs.getBoolean(Prefs.KEY_LIST_FOLD_ENABLE, false)
            } catch (_: Throwable) { false }
            if (enabled && unmount == null) {
                try {
                    mount(api, classLoader)
                } catch (t: Throwable) {
                    enabled = false
                    Lg.w(TAG, "list-fold: drawChild unavailable ${t.javaClass.simpleName}")
                }
            } else if (!enabled && unmount != null) {
                try {
                    unmount?.invoke()
                    unmount = null
                } catch (t: Throwable) {
                    Lg.w(TAG, "list-fold: unhook failed ${t.javaClass.simpleName}")
                }
                lists.keys.toList().forEach { host ->
                    lists.remove(host)?.release(host)
                    host.invalidate()
                }
                logged = false
            }
        }
        val main = Handler(Looper.getMainLooper())
        val watcher = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == Prefs.KEY_MASTER || key == Prefs.KEY_LIST_FOLD_ENABLE) {
                main.post { refresh() }
            }
        }
        registered = prefs
        listener = watcher
        try {
            prefs.registerOnSharedPreferenceChangeListener(watcher)
        } catch (t: Throwable) {
            Lg.w(TAG, "list-fold: prefs listener unavailable ${t.javaClass.simpleName}")
        }
        if (Looper.myLooper() == Looper.getMainLooper()) refresh() else main.post { refresh() }
    }

    fun shutdownForHotReload() {
        stopped = true
        enabled = false
        listener?.let { registered?.unregisterOnSharedPreferenceChangeListener(it) }
        registered = null
        listener = null
        Handler(Looper.getMainLooper()).post {
            lists.keys.toList().forEach { host ->
                lists.remove(host)?.release(host)
                host.invalidate()
            }
            unmount = null
        }
    }

    private fun mount(api: XposedInterface, loader: ClassLoader) {
        val recycler = try {
            Class.forName("androidx.recyclerview.widget.RecyclerView", false, loader)
        } catch (_: Throwable) { null }
        val method = ViewGroup::class.java.getDeclaredMethod(
            "drawChild", Canvas::class.java, View::class.java, java.lang.Long.TYPE,
        )
        val handle = api.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
            val parent = chain.getThisObject() as? ViewGroup
            if (!enabled || parent == null || Looper.myLooper() != Looper.getMainLooper() ||
                (parent !is AbsListView && recycler?.isInstance(parent) != true &&
                    !(parent.isScrollContainer && parent.isNestedScrollingEnabled && parent.childCount > 1))
            ) chain.proceed() else draw(chain, parent)
        }
        unmount = { handle.unhook() }
        Lg.i(TAG, "list-fold: mounted drawChild recycler=${recycler != null}")
    }

    private class Row {
        var top = 0
        var frame = -1L
        var visible = false
        var enteredAt = -1L
        var scale = 1f
    }

    private class ListState(parent: ViewGroup) : ViewTreeObserver.OnScrollChangedListener,
        View.OnAttachStateChangeListener {
        private val ref = WeakReference(parent)
        private val motion = ListFoldMotion()
        private val rows = WeakHashMap<View, Row>()
        private var frameTime = -1L
        private var scrolled = false

        init {
            parent.viewTreeObserver.addOnScrollChangedListener(this)
            parent.addOnAttachStateChangeListener(this)
        }

        override fun onScrollChanged() {
            scrolled = true
        }

        // 只在滚动事件后比较同一可见行的纵向位移。
        private fun delta(parent: ViewGroup): Int {
            if (!scrolled || frameTime < 0 || parent.scrollY != 0 || parent.childCount < 2) return 0
            if (parent.canScrollHorizontally(-1) || parent.canScrollHorizontally(1)) return 0
            if (!parent.canScrollVertically(-1) && !parent.canScrollVertically(1)) return 0
            var delta = 0
            for (i in 0 until parent.childCount) {
                val child = parent.getChildAt(i)
                val row = rows[child] ?: continue
                if (row.frame != frameTime || !row.visible) continue
                val dy = row.top - child.top
                if (dy != 0 && (delta == 0 || abs(dy) < abs(delta))) delta = dy
            }
            return delta
        }

        fun scale(parent: ViewGroup, child: View, time: Long): Float {
            if (time != frameTime) {
                val now = SystemClock.uptimeMillis()
                val dy = delta(parent)
                scrolled = false
                val count = parent.childCount
                val height = parent.height - parent.paddingTop - parent.paddingBottom
                if (dy != 0) {
                    val rowHeight = parent.getChildAt(count / 2).height.coerceAtLeast(1)
                    motion.scroll(now, dy, rowHeight, time - frameTime)
                }
                var animate = motion.folding(now)
                for (i in 0 until count) {
                    val item = parent.getChildAt(i)
                    val row = rows.getOrPut(item) { Row() }
                    val visible = item.bottom > parent.paddingTop && item.top < parent.height - parent.paddingBottom
                    val eligible = visible && ListFoldMotion.rowEligible(item.width, item.height, parent.width, height)
                    val reused = row.frame != frameTime || abs(item.top - row.top + dy) > item.height / 2
                    if (!eligible || reused || !row.visible) row.enteredAt = if (eligible && dy != 0) now else -1L
                    row.scale = if (eligible) motion.scaleX(now, row.enteredAt, i, count) else 1f
                    if (row.scale < 1f) animate = true
                    row.top = item.top
                    row.visible = visible
                    row.frame = time
                }
                frameTime = time
                if (animate) parent.postInvalidateOnAnimation()
            }
            return rows[child]?.takeIf { it.frame == time }?.scale ?: 1f
        }

        fun release(host: ViewGroup) {
            val observer = host.viewTreeObserver
            if (observer.isAlive) observer.removeOnScrollChangedListener(this)
            host.removeOnAttachStateChangeListener(this)
            rows.clear()
        }

        override fun onViewDetachedFromWindow(v: View) {
            if (v is ViewGroup) {
                lists.remove(v)
                release(v)
            }
        }

        override fun onViewAttachedToWindow(v: View) = Unit
    }

    private fun draw(chain: XposedInterface.Chain, parent: ViewGroup): Any? {
        val canvas = chain.getArg(0) as? Canvas ?: return chain.proceed()
        if (!canvas.isHardwareAccelerated || !parent.isAttachedToWindow) return chain.proceed()
        val child = chain.getArg(1) as? View ?: return chain.proceed()
        val time = chain.getArg(2) as? Long ?: return chain.proceed()
        val scale = lists.getOrPut(parent) { ListState(parent) }.scale(parent, child, time)
        if (scale >= 1f || child.parent !== parent || child.visibility != View.VISIBLE ||
            !child.matrix.isIdentity || child.animation != null || child.hasTransientState() ||
            child.alpha < 1f || parent.scrollY != 0
        ) return chain.proceed()
        if (!logged) {
            logged = true
            Lg.i(TAG, "list-fold: rendered host=${parent.javaClass.simpleName} row=${child.width}x${child.height}")
        }
        val save = canvas.save()
        return try {
            canvas.scale(scale, 1f, child.left + child.width * 0.5f, 0f)
            chain.proceed()
        } finally {
            canvas.restoreToCount(save)
        }
    }
}
