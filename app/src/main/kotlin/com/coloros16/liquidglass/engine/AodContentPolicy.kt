package com.coloros16.liquidglass.engine

internal object AodContentPolicy {
    enum class Mode { CLASSIC, WORKSHOP, PANORAMIC, UNKNOWN }

    fun mode(process: Int?): Mode = when (process) {
        0, 1, 1001, 1002 -> Mode.CLASSIC
        2, 3, 2001, 2002, 2003 -> Mode.WORKSHOP
        4001, 4002, 5001, 5002, 5003 -> Mode.PANORAMIC
        else -> Mode.UNKNOWN
    }

    data class Snapshot(
        val mode: Mode,
        val safeTop: Float,
        val nativeNotifications: Boolean,
    ) {
        val panoramic: Boolean get() = mode == Mode.PANORAMIC
    }

    // 仅全景息屏与锁屏共用通知列表，其他模式只读取独立的息屏通知。
    fun resolve(
        mode: Mode, height: Float, gap: Float,
        aodTop: Float, stackTop: Float, nativeWidgetTop: Float,
    ): Snapshot {
        fun valid(y: Float): Float = if (y > 0f && y < height && y.isFinite()) y else Float.POSITIVE_INFINITY
        val panoramic = mode == Mode.PANORAMIC
        val notification = minOf(valid(aodTop), if (panoramic) valid(stackTop) else Float.POSITIVE_INFINITY)
        val limit = if (panoramic) minOf(notification, valid(nativeWidgetTop)) else notification
        val margin = gap.takeIf { it.isFinite() && it > 0f } ?: 0f
        val safe = if (limit.isFinite()) (limit - margin).coerceAtLeast(1f) else 0f
        return Snapshot(mode, safe, notification.isFinite())
    }
}
