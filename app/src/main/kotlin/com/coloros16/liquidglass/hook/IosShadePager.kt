package com.coloros16.liquidglass.hook

import android.graphics.PointF
import android.os.Looper
import com.coloros16.liquidglass.engine.IosShadePagePolicy
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference

internal object IosShadePager {
    private const val TAG = IosNotificationCenterHook.TAG
    private var lookup: ((Any?) -> Boolean)? = null

    fun controlsOpen(owner: Any? = null): Boolean =
        Looper.myLooper() == Looper.getMainLooper() && lookup?.invoke(owner) == true

    private fun guardHorizontalRelease(api: XposedInterface, loader: ClassLoader, handles: MutableList<() -> Unit>) {
        val type = Class.forName("com.oplus.systemui.plugins.qs.OplusQSRootViewController", false, loader)
        val float = java.lang.Float.TYPE
        val end = type.getDeclaredMethod("access\$endMotionEvent", type, android.view.MotionEvent::class.java, float, float)
        val start = type.getDeclaredField("touchDownPoint").apply { isAccessible = true }
        val slop = type.getDeclaredField("touchSlop").apply { isAccessible = true }
        val wasClosed = type.getDeclaredField("panelClosedOnDown").apply { isAccessible = true }
        val decide = type.declaredMethods.filter {
            it.name == "shouldExpand" && it.returnType == java.lang.Boolean.TYPE &&
                (it.parameterTypes.contentEquals(arrayOf(float, float)) ||
                    it.parameterTypes.contentEquals(arrayOf(float, float, float, java.lang.Boolean.TYPE)))
        }
        check(decide.isNotEmpty())
        var keep: Any? = null
        val protect = XposedInterface.ExceptionMode.PROTECTIVE
        val hook = api.hook(end).setExceptionMode(protect).intercept { chain ->
            val owner = chain.getArg(0)
            if (owner == null || !controlsOpen() || wasClosed.getBoolean(owner)) return@intercept chain.proceed()
            val point = start.get(owner) as PointF
            val dx = (chain.getArg(2) as Float) - point.x
            val dy = (chain.getArg(3) as Float) - point.y
            if (!IosShadePagePolicy.keepExpanded(dx, dy, slop.getFloat(owner))) return@intercept chain.proceed()
            keep = owner
            try {
                Lg.i(TAG, "pager horizontal release")
                chain.proceed()
            } finally {
                keep = null
            }
        }
        handles.add { hook.unhook() }
        for (method in decide) {
            val decision = api.hook(method).setExceptionMode(protect).intercept { chain ->
                if (keep != null && keep === chain.thisObject) true else chain.proceed()
            }
            handles.add { decision.unhook() }
        }
    }

    fun install(api: XposedInterface, loader: ClassLoader, enabled: () -> Boolean, onControls: () -> Unit): () -> Unit {
        val handles = mutableListOf<() -> Unit>()
        var pager = WeakReference<Any>(null)
        val remove: () -> Unit = {
            lookup = null
            pager.clear()
            handles.asReversed().forEach { runCatching { it() } }
            handles.clear()
        }
        try {
            val type = Class.forName("com.oplus.systemui.separate.OplusPanelViewPagerController", false, loader)
            fun field(name: String) = type.getDeclaredField(name).apply { isAccessible = true }
            val panel = field("notificationPanelViewController")
            val state = panel.type.getDeclaredField("mBarState").apply { isAccessible = true }
            val notificationsCollapsed = panel.type.getDeclaredMethod("isFullyCollapsed")
            val manager = field("separateQSManager")
            val qsCollapsed = manager.type.getDeclaredMethod("isFullyCollapsed")
            val fraction = field("currentQsFraction")
            val down = field("downExpanded")
            val controls = down.type.getDeclaredField("QS").apply { isAccessible = true }.get(null)
            val protect = XposedInterface.ExceptionMode.PROTECTIVE
            var warned = false
            var blocked = false
            fun remember(current: Any) {
                if (pager.get() !== current) pager = WeakReference(current)
            }
            fun isOpen(current: Any, expected: Any?): Boolean {
                val owner = panel.get(current) ?: return false
                if (expected != null && expected !== owner) return false
                val value = fraction.getFloat(current)
                val collapsed = if (value > 0f) false else qsCollapsed.invoke(manager.get(current)) == true
                return IosShadePagePolicy.controlsOpen(enabled(), state.getInt(owner), value, collapsed)
            }
            fun warn(error: Throwable) {
                if (!warned) Lg.w(TAG, "pager skipped ${error.javaClass.simpleName}")
                warned = true
            }
            lookup = { owner ->
                runCatching { pager.get()?.let { isOpen(it, owner) } == true }
                    .onFailure { warn(it) }.getOrDefault(false)
            }

            // 在原厂面板写入展开进度前归还通知中心占用的窗口效果。
            val expand = type.getDeclaredMethod("updateQSExpandFraction", java.lang.Float.TYPE,
                java.lang.Boolean.TYPE, java.lang.Boolean.TYPE, java.lang.Float.TYPE)
            val observer = api.hook(expand).setExceptionMode(protect).intercept { chain ->
                val current = chain.thisObject
                if (current != null && enabled() && Looper.myLooper() == Looper.getMainLooper()) {
                    runCatching {
                        remember(current)
                        val next = chain.getArg(0) as Float
                        if (next > 0f && state.getInt(panel.get(current)) == 0) onControls()
                        if (next == 0f) blocked = false
                    }.onFailure { warn(it) }
                }
                chain.proceed()
            }
            handles.add { observer.unhook() }

            // 仅排除分页器的横向热区，子控件仍收到完整触摸序列。
            for (name in listOf("isInScrollXHotZone", "isInScrollXOverHotArea")) {
                val method = type.getDeclaredMethod(name, PointF::class.java)
                val hotZone = api.hook(method).setExceptionMode(protect).intercept { chain ->
                    val current = chain.thisObject
                    if (current != null && enabled() && Looper.myLooper() == Looper.getMainLooper()) {
                        val stop = runCatching {
                            remember(current)
                            IosShadePagePolicy.blockHorizontal(isOpen(current, null),
                                notificationsCollapsed.invoke(panel.get(current)) == true, down.get(current) === controls)
                        }.onFailure { warn(it) }.getOrDefault(false)
                        if (stop) {
                            if (!blocked) Lg.i(TAG, "pager controls horizontal blocked")
                            blocked = true
                            runCatching { onControls() }.onFailure { warn(it) }
                            return@intercept false
                        }
                    }
                    chain.proceed()
                }
                handles.add { hotZone.unhook() }
            }
            runCatching { guardHorizontalRelease(api, loader, handles) }
                .onFailure { Lg.w(TAG, "pager release unavailable ${it.javaClass.simpleName}") }
            Lg.i(TAG, "pager installed")
        } catch (failure: Throwable) {
            remove()
            Lg.w(TAG, "pager unavailable ${failure.javaClass.simpleName} ${failure.message}")
        }
        return remove
    }
}
