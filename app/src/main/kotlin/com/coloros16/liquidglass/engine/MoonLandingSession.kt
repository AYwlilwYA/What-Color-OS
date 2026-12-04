package com.coloros16.liquidglass.engine

import kotlin.random.Random

/**
 * 锁屏落地点跨引擎共享（纯 JVM）：同一进程内多个壁纸引擎按同一周期取同一个下标。
 *
 * 进息屏预抽、进锁屏消费；没有预抽时首个引擎定下标，其余引擎沿用。
 */
class MoonLandingSession {

    private var pending = -1
    private var current = -1
    private var joined = false

    fun pendingIndex(): Int = pending

    fun currentIndex(): Int = current

    /** 进息屏时预抽下一次锁屏落点；本周期已有预抽就复用。 */
    fun prePick(previousWasStaticLock: Boolean, random: Random): Int {
        if (pending in 0 until count) return pending
        pending = MoonSceneLanding.indexFor(SceneState.LOCK, previousWasStaticLock, current, random)
        joined = false
        return pending
    }

    /** 进锁屏时消费预抽落点；同周期第二个引擎沿用已定下标。 */
    fun consume(previousWasStaticLock: Boolean, random: Random): Int {
        if (pending in 0 until count) {
            current = pending
            pending = -1
            joined = true
            return current
        }
        if (joined && current in 0 until count) return current
        current = MoonSceneLanding.indexFor(SceneState.LOCK, previousWasStaticLock, current, random)
        joined = true
        return current
    }

    /** 离开锁屏：下一轮锁屏重新定下标。 */
    fun leaveLock() {
        joined = false
    }

    fun reset() {
        pending = -1
        current = -1
        joined = false
    }

    private val count: Int get() = MoonSceneLanding.count(SceneState.LOCK)
}
