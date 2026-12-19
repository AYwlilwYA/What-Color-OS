package com.coloros16.liquidglass.hook

import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.coloros16.liquidglass.engine.IosShadeGesture
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface

internal class IosShadeScroll(private val host: ViewGroup, private val stack: ViewGroup, private val finger: (Float?) -> Unit) {
    private val gesture = IosShadeGesture()
    private var listEnd = 0
    private var interactive = false
    private var guarded = false
    private var closed = false

    fun update(ready: Boolean, end: Int) {
        interactive = ready && !closed
        listEnd = end
    }

    fun close() {
        closed = true
        interactive = false
        release()
    }

    private fun release() {
        gesture.reset()
        if (guarded) {
            guarded = false
            host.parent?.requestDisallowInterceptTouchEvent(false)
        }
    }

    // 原生行的绘制矩形已含自身平移和实际展开高度，仅追加父级变换。
    private fun inside(event: MotionEvent, rowType: Class<*>): Boolean {
        if (!interactive || listEnd <= 0 || !stack.isShown || stack.alpha <= 0f ||
            stack.transitionAlpha <= 0f || stack.rootView !== host.rootView) return false
        val visible = Rect()
        if (!stack.getLocalVisibleRect(visible)) return false
        val transform = Matrix()
        stack.transformMatrixToGlobal(transform)
        host.transformMatrixToLocal(transform)
        val rowBounds = Rect()
        val projected = RectF()
        val area = IosShadeGesture.Area()
        for (index in 0 until stack.childCount) {
            val row = stack.getChildAt(index) ?: continue
            if (!rowType.isInstance(row) || row.visibility != View.VISIBLE ||
                row.alpha <= 0f || row.transitionAlpha <= 0f) continue
            row.getDrawingRect(rowBounds)
            rowBounds.offset(row.left - stack.scrollX, row.top - stack.scrollY)
            if (!rowBounds.intersect(visible)) continue
            projected.set(rowBounds)
            transform.mapRect(projected)
            area.add(projected.left, projected.top, projected.right, projected.bottom,
                host.width, minOf(listEnd, host.height))
        }
        return area.hit(event.x, event.y)
    }

    private fun begin(event: MotionEvent, rowType: Class<*>) {
        release()
        if (gesture.begin(event.downTime, interactive, inside(event, rowType))) {
            guarded = true
            host.parent?.requestDisallowInterceptTouchEvent(true)
            Lg.i(TAG, "scroll list gesture")
        }
    }

    private fun owns(view: Any?, event: Any?): Boolean =
        view === host && event is MotionEvent && gesture.owns(event.downTime)

    companion object {
        private const val TAG = "LgIosShade"

        // 保留原生触摸分发，只阻止外层面板截走列表流和接管未处理的剩余事件。
        fun install(api: XposedInterface, loader: ClassLoader, current: () -> IosShadeScroll?): () -> Unit {
            val handles = mutableListOf<() -> Unit>()
            val dispose: () -> Unit = {
                handles.asReversed().forEach { remove -> runCatching { remove() } }
                handles.clear()
            }
            try {
                fun type(name: String) = Class.forName("com.android.systemui.$name", false, loader)
                val panel = type("shade.NotificationPanelView")
                val touch = type("shade.NotificationPanelViewController\$TouchHandler")
                val row = type("statusbar.notification.row.ExpandableNotificationRow")
                val motion = MotionEvent::class.java
                val protect = XposedInterface.ExceptionMode.PROTECTIVE
                val intercept = api.hook(panel.getDeclaredMethod("onInterceptTouchEvent", motion))
                    .setExceptionMode(protect).intercept { chain ->
                        if (current()?.owns(chain.thisObject, chain.getArg(0)) == true) false else chain.proceed()
                    }
                handles.add { intercept.unhook() }
                val fallback = api.hook(touch.getDeclaredMethod("onTouch", View::class.java, motion))
                    .setExceptionMode(protect).intercept { chain ->
                        if (current()?.owns(chain.getArg(0), chain.getArg(1)) == true) true else chain.proceed()
                    }
                handles.add { fallback.unhook() }
                val dispatch = api.hook(panel.getDeclaredMethod("dispatchTouchEvent", motion))
                    .setExceptionMode(protect).intercept { chain ->
                        val scroll = current()
                        val event = chain.getArg(0) as? MotionEvent
                        if (scroll == null || event == null || chain.thisObject !== scroll.host) {
                            return@intercept chain.proceed()
                        }
                        val action = event.actionMasked
                        if (action == MotionEvent.ACTION_DOWN) {
                            try {
                                scroll.begin(event, row)
                            } catch (failure: Throwable) {
                                scroll.release()
                                Lg.w(TAG, "scroll hit skipped ${failure.javaClass.simpleName}")
                            }
                        }
                        if (action == MotionEvent.ACTION_MOVE && !scroll.interactive && !scroll.guarded && event.pointerCount == 1) {
                            scroll.finger(event.y / scroll.host.height.coerceAtLeast(1))
                        } else if (action != MotionEvent.ACTION_MOVE || event.pointerCount > 1) {
                            scroll.finger(null)
                        }
                        try {
                            chain.proceed()
                        } finally {
                            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) scroll.release()
                        }
                    }
                handles.add { dispatch.unhook() }
                Lg.i(TAG, "scroll list ready")
            } catch (failure: Throwable) {
                dispose()
                Lg.w(TAG, "scroll hooks unavailable ${failure.javaClass.simpleName}")
            }
            return dispose
        }
    }
}
