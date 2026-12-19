package com.coloros16.liquidglass.engine

// 在主线程分发数据变化，最后一个消费者离开时才允许撤销共享数据源。
internal class LockUpdateSignal {
    private val listeners = linkedSetOf<() -> Unit>()

    fun add(listener: () -> Unit): Boolean = listeners.add(listener) && listeners.size == 1

    fun remove(listener: () -> Unit): Boolean = listeners.remove(listener) && listeners.isEmpty()

    fun publish() {
        for (listener in listeners.toList()) if (listener in listeners) listener()
    }
}

// 已分设锁屏时只采用锁屏自己的动态状态。
internal object LockWallpaperSelection {
    fun live(lockId: Int, lockLive: Boolean?, homeLive: Boolean): Boolean =
        if (lockId > 0) lockLive == true else lockLive == true || homeLive
}

// 只屏蔽当前线程由主动读取同步触发的壁纸回调。
internal class WallpaperReadScope {
    private val reading = ThreadLocal<Boolean>()

    val internalRead: Boolean get() = reading.get() == true

    fun <T> read(block: () -> T): T {
        if (internalRead) return block()
        reading.set(true)
        return try {
            block()
        } finally {
            reading.remove()
        }
    }
}
