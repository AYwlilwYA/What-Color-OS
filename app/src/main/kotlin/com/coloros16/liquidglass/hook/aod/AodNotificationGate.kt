package com.coloros16.liquidglass.hook.aod

import android.view.View
import com.coloros16.liquidglass.engine.AodNotificationVisibility
import java.lang.ref.WeakReference
import java.util.WeakHashMap

internal object AodNotificationGate {
    private class Hold(view: View) {
        val target = WeakReference(view)
        val alpha = AodNotificationVisibility.Multiplier()
    }

    private val holds = WeakHashMap<View, Hold>()

    // 共用窗口本身不能跟随息屏淡出，否则子列表在锁屏淡入时会同时被压暗。
    fun containsStack(stage: View, stack: View?): Boolean {
        var node = stack
        while (node != null) {
            if (node === stage) return true
            node = node.parent as? View
        }
        return false
    }

    // 宿主切换时沿用同一容器的基准值。
    fun apply(owner: View, target: View?, factor: Float): Boolean {
        if (target == null || factor >= 1f) return release(owner)
        val previous = holds[owner]
        val same = previous?.target?.get() === target
        val hold = if (same) checkNotNull(previous) else {
            release(owner)
            val other = holds.entries.firstOrNull { it.value.target.get() === target }?.key
            val next = other?.let { holds.remove(it) } ?: Hold(target)
            holds[owner] = next
            next
        }
        val value = hold.alpha.apply(target.transitionAlpha, factor)
        if (target.transitionAlpha != value) target.transitionAlpha = value
        return !same
    }

    fun release(owner: View): Boolean {
        val hold = holds.remove(owner) ?: return false
        val target = hold.target.get() ?: return false
        val value = hold.alpha.restore(target.transitionAlpha)
        if (target.transitionAlpha != value) target.transitionAlpha = value
        return true
    }
}
