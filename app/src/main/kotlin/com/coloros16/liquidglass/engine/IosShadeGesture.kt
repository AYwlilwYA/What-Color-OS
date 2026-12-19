package com.coloros16.liquidglass.engine

// 按下时锁定归属，移动、列表滚到边界和增减触点都不改变本轮归属。
internal class IosShadeGesture {
    private var stream: Long? = null

    fun begin(downTime: Long, interactive: Boolean, hit: Boolean): Boolean {
        stream = if (interactive && hit && downTime >= 0L) downTime else null
        return stream != null
    }

    fun owns(downTime: Long): Boolean = stream == downTime

    fun reset() {
        stream = null
    }

    // 合并可见通知行及其间隙，排除列表上方标题、下方空白与媒体区域。
    class Area {
        private var left = Float.POSITIVE_INFINITY
        private var top = Float.POSITIVE_INFINITY
        private var right = Float.NEGATIVE_INFINITY
        private var bottom = Float.NEGATIVE_INFINITY

        fun add(x1: Float, y1: Float, x2: Float, y2: Float, width: Int, listEnd: Int) {
            if (!x1.isFinite() || !x2.isFinite() || !y1.isFinite() || !y2.isFinite()) return
            val l = x1.coerceAtLeast(0f)
            val r = x2.coerceAtMost(width.toFloat())
            val t = y1.coerceAtLeast(0f)
            val b = y2.coerceAtMost(listEnd.toFloat())
            if (r <= l || b <= t) return
            left = minOf(left, l)
            top = minOf(top, t)
            right = maxOf(right, r)
            bottom = maxOf(bottom, b)
        }

        fun hit(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
    }
}
