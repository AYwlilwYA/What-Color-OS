package com.coloros16.liquidglass.hook

import android.graphics.RectF
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import java.util.WeakHashMap

// 翻页或布局变化时唤醒刚进入可见范围的开关。
internal object QsGlassReentry {
    private val pending = WeakHashMap<View, Boolean>()

    internal fun outside(x: Int, width: Int, left: Float, right: Float): Boolean =
        width > 0 && right > left && (x >= right || x.toFloat() + width <= left)

    fun defer(host: View, screen: RectF): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper() || !host.isAttachedToWindow) return false
        val loc = IntArray(2)
        host.getLocationOnScreen(loc)
        if (!outside(loc[0], host.width, screen.left, screen.right) &&
            !outside(loc[1], host.height, screen.top, screen.bottom)) return false
        if (pending.containsKey(host)) return true
        val tree = host.viewTreeObserver
        if (!tree.isAlive) return false
        val left = screen.left
        val right = screen.right
        val top = screen.top
        val bottom = screen.bottom
        val listener = object : ViewTreeObserver.OnScrollChangedListener,
            ViewTreeObserver.OnGlobalLayoutListener, View.OnAttachStateChangeListener {
            private var closed = false

            private fun release() {
                if (closed) return
                closed = true
                pending.remove(host)
                if (tree.isAlive) {
                    tree.removeOnScrollChangedListener(this)
                    tree.removeOnGlobalLayoutListener(this)
                }
                host.removeOnAttachStateChangeListener(this)
            }

            private fun reconsider() {
                if (closed) return
                if (!host.isAttachedToWindow) return release()
                host.getLocationOnScreen(loc)
                if (outside(loc[0], host.width, left, right) ||
                    outside(loc[1], host.height, top, bottom)) return
                release()
                host.invalidate()
            }

            override fun onScrollChanged() = reconsider()
            override fun onGlobalLayout() = reconsider()
            override fun onViewDetachedFromWindow(v: View) = release()
            override fun onViewAttachedToWindow(v: View) = Unit
        }
        pending[host] = true
        tree.addOnScrollChangedListener(listener)
        tree.addOnGlobalLayoutListener(listener)
        host.addOnAttachStateChangeListener(listener)
        return true
    }
}
