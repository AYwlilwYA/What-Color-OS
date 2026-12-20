package com.coloros16.liquidglass.engine

internal enum class AodStaticSource {
    IMAGE, SYSTEM, LIVE;

    companion object {
        // 独立锁屏优先，只有未分设锁屏时才继承桌面组件。
        fun moduleStaticLock(route: String?, lockId: Int, lockOwned: Boolean?, homeOwned: Boolean): Boolean =
            route == WallpaperRoute.STATIC && (lockOwned ?: (lockId <= 0 && homeOwned))

        // 桌面和锁屏分面选图，模块静态图可由动态服务承载。
        fun resolve(images: AodWallpaperImages, home: Boolean, live: Boolean, moduleStatic: Boolean = false): AodStaticSource = when {
            moduleStatic || (if (home) images.home else images.lock).isNotEmpty() -> IMAGE
            live -> LIVE
            else -> SYSTEM
        }
    }
}

// 主线程只保留一个在途解码和最后一次替换请求。
internal class AodPhotoRequests {
    private var version = 0L
    private var active: Long? = null
    private var pending: ((Long) -> Unit)? = null

    fun get(): Boolean = active != null

    fun invalidate() {
        version++
        pending = null
    }

    fun submit(start: (Long) -> Unit) {
        version++
        if (active != null) {
            pending = start
            return
        }
        active = version
        start(version)
    }

    // 过期任务不回写位图或失败次数，结束后直接启动最新请求。
    fun complete(ticket: Long, publish: () -> Unit) {
        if (ticket != active) return
        active = null
        val next = pending
        pending = null
        if (next != null) {
            active = version
            next(version)
        } else if (ticket == version) {
            publish()
        }
    }
}
