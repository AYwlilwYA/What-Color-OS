package com.coloros16.liquidglass.engine

// 同一代桌面只安装一次，关闭后丢弃已排队的偏好回调。
class LauncherRegistration {
    enum class Action { WAIT, INSTALL, SKIP }

    private var closed = false
    private var started = false

    @Synchronized
    fun take(enabled: Boolean): Action {
        if (closed || started) return Action.SKIP
        if (!enabled) return Action.WAIT
        started = true
        return Action.INSTALL
    }

    @Synchronized
    fun close() {
        closed = true
    }

    companion object {
        const val APPLICATION = "com.android.common.LauncherApplication"
        const val LAUNCHER = "com.android.launcher3.Launcher"

        fun resolve(candidates: Sequence<ClassLoader?>): ClassLoader? =
            candidates.filterNotNull().distinct().firstOrNull { loader ->
                try {
                    Class.forName(APPLICATION, false, loader)
                    Class.forName(LAUNCHER, false, loader)
                    true
                } catch (_: Throwable) {
                    false
                }
            }
    }
}
