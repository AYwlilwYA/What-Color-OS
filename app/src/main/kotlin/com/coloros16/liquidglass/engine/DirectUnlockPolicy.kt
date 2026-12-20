package com.coloros16.liquidglass.engine

// 按同一次唤醒和解锁的起点识别直达桌面。
class DirectUnlockPolicy {
    enum class Paint { NORMAL, CLOCK_ONLY, HIDDEN }

    private var wakeAt = -1L
    private var unlockAt = -1L

    @Synchronized
    fun note(edge: TransitionEdge?, now: Long) {
        when (edge) {
            TransitionEdge.AOD_TO_LOCK -> {
                wakeAt = now
                unlockAt = -1L
            }
            TransitionEdge.LOCK_TO_HOME -> {
                if (unlockAt < 0L) unlockAt = now
            }
            null -> Unit
            else -> reset()
        }
    }

    @Synchronized
    fun reset() {
        wakeAt = -1L
        unlockAt = -1L
    }

    @Synchronized
    fun active(now: Long): Boolean = wakeAt >= 0L && unlockAt >= 0L &&
        unlockAt - wakeAt in 0..SystemSceneMotion.AOD_TO_LOCK_MS &&
        now - unlockAt in 0..SystemSceneMotion.LOCK_TO_HOME_MS

    // 仅拒绝已经带有旧唤醒进度的迟到采样，零起点和取消交给系统。
    fun staleWake(from: String?, to: String?, state: String?, t: Float, now: Long): Boolean =
        t.isFinite() && t > 0f && active(now) &&
            (state == TransitionInstanceGuard.STARTED || state == "RUNNING" || state == TransitionInstanceGuard.FINISHED) &&
            SceneStateMapper.startingStateOf(from) == SceneState.AOD &&
            SceneStateMapper.fromTransitionStateName(to) == SceneState.LOCK

    companion object {
        fun paint(direct: Boolean, visibleSource: Boolean, clockVisible: Boolean): Paint = when {
            !visibleSource -> Paint.HIDDEN
            !direct -> Paint.NORMAL
            clockVisible -> Paint.CLOCK_ONLY
            else -> Paint.HIDDEN
        }
    }
}
