package com.coloros16.liquidglass.hook

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.LinearInterpolator
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.LauncherFolderStyle
import com.coloros16.liquidglass.engine.LauncherFolderStyle.Frame
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.WeakHashMap

internal object LauncherFolderStyleHook {
    private const val TAG = "LiquidGlass"
    private const val DESKTOP = -100
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val settingsKeys = setOf(Prefs.KEY_MASTER, Prefs.KEY_LAUNCHER_FOLDER_STYLE_ENABLE,
        Prefs.KEY_LAUNCHER_FOLDER_RESIZE)
    private val times = HashMap<String, Long>()
    private var watching: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var source: SharedPreferences? = null
    private var installed = false
    private var enabled = false
    @Volatile private var resizeEnabled = false

    private inline fun trace(key: String, text: () -> String) {
        val now = SystemClock.uptimeMillis()
        if (now - (times[key] ?: -2000L) < 1500L) return
        times[key] = now
        Lg.i(TAG, "launcher-folder " + text())
    }

    private class Symbols(private val loader: ClassLoader) {
        fun type(name: String) = Class.forName("com.android.launcher3." + name, false, loader)
        val folder = type("folder.Folder")
        val folderIcon by lazy { type("folder.FolderIcon") }
        val icon by lazy { folder.getMethod("getFolderIcon") }
        val info = folder.getMethod("getInfo")
        val container = type("model.data.ItemInfo").getField("container")
        val background by lazy { folderIcon.getMethod("getPreviewBackground") }
        val preview by lazy { type("folder.OplusPreviewBackground").getField("mBgView") }
        val cell = type("CellLayout")
        val countX = cell.getMethod("getCountX")
        val countY = cell.getMethod("getCountY")
        fun desktop(item: Any?) = item != null && container.declaringClass.isInstance(item) && container.getInt(item) == DESKTOP
        fun backgroundView(view: View): View? = background.invoke(view)?.let { preview.get(it) as? View }
    }

    fun refresh(prefs: SharedPreferences) {
        if (installed) configure(prefs)
    }

    private fun configure(prefs: SharedPreferences) {
        val master = prefs.getBoolean(Prefs.KEY_MASTER, false)
        val style = master && prefs.getBoolean(Prefs.KEY_LAUNCHER_FOLDER_STYLE_ENABLE, false)
        val resize = master && prefs.getBoolean(Prefs.KEY_LAUNCHER_FOLDER_RESIZE, false)
        if (installed && enabled == style && resizeEnabled == resize) return
        enabled = style
        resizeEnabled = resize
        if (!enabled) dismiss()
        Lg.i(TAG, "launcher-folder style=$enabled resize=$resizeEnabled")
    }

    fun shutdownForHotReload() {
        watching?.let { source?.unregisterOnSharedPreferenceChangeListener(it) }
        source = null
        watching = null
        installed = false
        enabled = false
        resizeEnabled = false
        main.post { dismiss() }
    }

    fun install(api: XposedInterface, loader: ClassLoader) {
        if (installed) return
        try {
            val pkg = VersionPool.PKG_LAUNCHER
            if (!VersionPool.query(pkg, VersionPool.readVersion(pkg)).profile.launcherMainHook) return
            val prefs = Prefs.read(api)
            configure(prefs)
            installed = true
            fun mount(name: String, block: () -> Unit) {
                try {
                    block()
                    VersionPool.notePatch(pkg, "folderStyle.$name", true)
                    Lg.i(TAG, "launcher-folder mounted $name")
                } catch (t: Throwable) {
                    Lg.w(TAG, "launcher-folder skip $name", t)
                }
            }
            mount("previewGrid") { LauncherFolderGridHook.install(api, loader) { resizeEnabled } }
            mount("resize") { LauncherFolderResizeHook.install(api, loader) { resizeEnabled } }
            val host by lazy { Symbols(loader) }
            mount("paging") { Paging(host).mount(api) }
            mount("transition") { mountTransition(api, host) }
            val observer = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == null || key in settingsKeys) main.post {
                    if (source !== prefs) return@post
                    runCatching { configure(prefs) }.onFailure { Lg.w(TAG, "launcher-folder prefs", it) }
                }
            }
            source = prefs
            watching = observer
            prefs.registerOnSharedPreferenceChangeListener(observer)
        } catch (t: Throwable) {
            Lg.w(TAG, "launcher-folder install", t)
        }
    }

    private fun after(api: XposedInterface, method: Method, action: (Any, Any?, Any?) -> Unit) {
        method.isAccessible = true
        api.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
            val result = chain.proceed()
            try {
                val owner = chain.getThisObject()
                if (owner != null) action(owner, if (method.parameterCount > 0) chain.getArg(0) else null, result)
            } catch (t: Throwable) {
                trace(method.name) { "skip ${method.name}: ${t.javaClass.simpleName}" }
            }
            result
        }
    }

    private class Paging(val host: Symbols) {
        private val base = host.type("folder.FolderPagedView")
        private val pager = host.type("folder.OplusFolderPagedView")
        private val grid = host.type("folder.FolderGridOrganizer")
        private val folder = base.getDeclaredField("mFolder").apply { isAccessible = true }
        private val organizer = base.getField("mOrganizer")
        private val gridX = base.getDeclaredField("mGridCountX").apply { isAccessible = true }
        private val gridY = base.getDeclaredField("mGridCountY").apply { isAccessible = true }
        private val maxX = grid.getField("mMaxCountX")
        private val maxY = grid.getField("mMaxCountY")
        private val limit = grid.getField("mMaxItemsPerPage")
        private val setGrid = host.cell.getMethod("setGridSize", Integer.TYPE, Integer.TYPE)
        private val children = host.cell.getMethod("getShortcutsAndWidgets")
        private val native = WeakHashMap<Any, IntArray>()

        fun mount(api: XposedInterface) {
            val setup = pager.getDeclaredMethod("setupContentDimensions", Integer.TYPE)
            val create = pager.getDeclaredMethod("createAndAddNewPage")
            after(api, create) { view, _, result ->
                if (enabled && result is ViewGroup && write(view)) adjustPage(result, 3, 3)
            }
            after(api, setup) { view, _, _ ->
                val pages = view as ViewGroup
                val original = native[organizer.get(view)]
                if (enabled && write(view)) {
                    for (index in 0 until pages.childCount) adjustPage(pages.getChildAt(index), 3, 3)
                    trace("paging") { "grid=3x3 capacity=${LauncherFolderStyle.PER_PAGE}" }
                } else if (original != null) {
                    val current = organizer.get(view)
                    restore(current ?: return@after, original)
                    native.remove(current)
                    gridX.setInt(view, original[0])
                    gridY.setInt(view, original[1])
                    for (index in 0 until pages.childCount) adjustPage(pages.getChildAt(index), original[0], original[1])
                }
            }
        }

        private fun adjustPage(page: View, x: Int, y: Int) {
            if (!host.cell.isInstance(page) || (children.invoke(page) as? ViewGroup)?.childCount != 0) return
            if (host.countX.invoke(page) != x || host.countY.invoke(page) != y) setGrid.invoke(page, x, y)
        }

        private fun restore(target: Any, values: IntArray) {
            maxX.setInt(target, values[0])
            maxY.setInt(target, values[1])
            limit.setInt(target, values[2])
        }

        private fun write(view: Any): Boolean {
            val owner = folder.get(view) ?: return false
            val current = organizer.get(view) ?: return false
            if (current.javaClass != grid || !host.desktop(host.info.invoke(owner))) return false
            native.getOrPut(current) { intArrayOf(maxX.getInt(current), maxY.getInt(current), limit.getInt(current)) }
            maxX.setInt(current, LauncherFolderStyle.COLUMNS)
            maxY.setInt(current, LauncherFolderStyle.ROWS)
            limit.setInt(current, LauncherFolderStyle.PER_PAGE)
            gridX.setInt(view, LauncherFolderStyle.COLUMNS)
            gridY.setInt(view, LauncherFolderStyle.ROWS)
            return true
        }
    }

    private var transition: Border? = null

    private fun dismiss() {
        val border = transition ?: return
        transition = null
        border.release()
    }

    private fun mountTransition(api: XposedInterface, host: Symbols) {
        val ext = host.type("folder.FolderExtImplV2")
        val owner = ext.getMethod("getHostView")
        val content = host.folder.getMethod("getContent")
        val backing = ext.getMethod("getContentBackground")
        after(api, ext.getDeclaredMethod("getFolderAnimator", java.lang.Boolean.TYPE)) { instance, opening, result ->
            if (!enabled || result !is Animator) return@after
            val folder = owner.invoke(instance) as? View ?: return@after
            if (!host.desktop(host.info.invoke(folder))) return@after
            val icon = host.icon.invoke(folder) as? View ?: return@after
            val source = host.backgroundView(icon) ?: icon
            val panel = backing.invoke(instance) as? View
            val contentView = content.invoke(folder) as? View ?: return@after
            val open = opening == true
            result.addListener(object : AnimatorListenerAdapter() {
                private var border: Border? = null
                override fun onAnimationStart(animation: Animator) {
                    if (!enabled || !folder.isAttachedToWindow) return
                    runCatching {
                        val target = panel?.takeIf { it.isAttachedToWindow && it.width > 0 && it.height > 0 } ?: contentView
                        val root = folder.rootView
                        val prior = transition?.takeIf { it.folder === folder }?.frame
                        val small = rectangle(source, root, source.resources.displayMetrics.density * 20f) ?: return
                        val large = rectangle(target, root, source.resources.displayMetrics.density * 32f) ?: return
                        dismiss()
                        val edge = Border(folder, root, prior ?: if (open) small else large,
                            if (open) large else small, if (open) target else null)
                        transition = edge
                        border = edge
                        edge.play(animation.totalDuration, open)
                        trace("edge") { "transition opening=$open from=$small to=$large" }
                    }.onFailure { dismiss(); trace("edge-error") { "edge skipped ${it.javaClass.simpleName}" } }
                }

                override fun onAnimationEnd(animation: Animator) {
                    animation.removeListener(this)
                    if (transition !== border) return
                    if (!open || !folder.isAttachedToWindow) dismiss() else border?.finish()
                }
            })
        }
    }

    // 使用静态布局端点，避开系统正在施加的临时缩放。
    private fun rectangle(view: View, root: View, radius: Float): Frame? {
        if (view.width <= 0 || view.height <= 0) return null
        var current = view
        var left = 0
        var top = 0
        while (current !== root) {
            val parent = current.parent as? View ?: return null
            left += current.left - parent.scrollX
            top += current.top - parent.scrollY
            current = parent
        }
        return Frame(left.toFloat(), top.toFloat(), (left + view.width).toFloat(), (top + view.height).toFloat(),
            minOf(radius, view.width / 2f, view.height / 2f))
    }

    private class Border(
        val folder: View, val root: View, val start: Frame, private var end: Frame, val panel: View?,
    ) : Drawable(), View.OnAttachStateChangeListener, ViewTreeObserver.OnGlobalLayoutListener {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = root.resources.displayMetrics.density * 1.2f
            color = 0x79ffffff
        }
        var frame = start
            private set
        private val motion = ValueAnimator.ofFloat(0f, 1f)
        private var progress = 0f

        // 原厂在启动动画后才将文件夹移到最终位置，布局落定时重算边框终点。
        override fun onGlobalLayout() {
            if (transition !== this || panel == null || !panel.isAttachedToWindow) return
            val current = rectangle(panel, root, root.resources.displayMetrics.density * 32f) ?: return
            if (current == end && bounds.width() == root.width && bounds.height() == root.height) return
            setBounds(0, 0, root.width, root.height)
            end = current
            frame = LauncherFolderStyle.frame(start, end, progress)
            invalidateSelf()
            trace("bounds") { "panel=$current" }
        }

        fun play(durationMs: Long, open: Boolean) {
            folder.addOnAttachStateChangeListener(this)
            if (panel != null) root.viewTreeObserver.addOnGlobalLayoutListener(this)
            setBounds(0, 0, root.width, root.height)
            root.overlay.add(this)
            motion.duration = if (durationMs in 1L..800L) durationMs else if (open) 350L else 285L
            motion.interpolator = LinearInterpolator()
            motion.addUpdateListener {
                progress = it.animatedFraction
                frame = LauncherFolderStyle.frame(start, end, progress)
                invalidateSelf()
            }
            motion.start()
        }

        fun finish() {
            motion.end()
            progress = 1f
            onGlobalLayout()
            frame = end
            invalidateSelf()
        }

        fun release() {
            motion.cancel()
            if (panel != null) root.viewTreeObserver.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(this)
            folder.removeOnAttachStateChangeListener(this)
            root.overlay.remove(this)
        }

        override fun onViewDetachedFromWindow(v: View) {
            if (transition === this) dismiss()
        }
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun draw(canvas: Canvas) {
            val p = frame
            canvas.drawRoundRect(p.left, p.top, p.right, p.bottom, p.radius, p.radius, paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Android")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
