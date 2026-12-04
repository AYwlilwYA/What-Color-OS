package com.coloros16.liquidglass.hook.aod

import android.graphics.Bitmap

/**
 * 点亮窗口内的通知小图标：单槽，换新图回收旧图，收回时清空。
 *
 * 只在 SystemUI 主线程读写：通知回调与绘制都投在主线程。
 */
object AodInfoIconState {

    @Volatile
    var icon: Bitmap? = null
        private set

    /** 换图：旧图回收，新图可为空。 */
    fun replace(bitmap: Bitmap?) {
        val old = icon
        if (old === bitmap) return
        icon = bitmap
        if (old != null && !old.isRecycled) old.recycle()
    }
}
