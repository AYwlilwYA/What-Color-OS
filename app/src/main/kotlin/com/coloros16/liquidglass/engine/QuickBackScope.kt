package com.coloros16.liquidglass.engine

// 将返回分支的判断限定在本次调用和当前线程，不改桌面的全局打断阈值。
internal class QuickBackScope {
    companion object {
        const val APP_THRESHOLD = -1f
    }

    private val active = ThreadLocal<String>()
    fun current(): String? = active.get()

    fun <T> dispatch(route: String, action: () -> T): T {
        val outer = active.get()
        active.set(route)
        return try {
            action()
        } finally {
            if (outer == null) active.remove() else active.set(outer)
        }
    }
}
