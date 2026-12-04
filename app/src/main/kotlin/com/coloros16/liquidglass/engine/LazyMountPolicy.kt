package com.coloros16.liquidglass.engine

/**
 * 锁屏面惰性挂载：只有「不含息屏」的边才需要另找舞台。
 *
 * 含 AOD 的边由息屏根承载；锁屏↔桌面两条边在息屏根摘掉后没有舞台，
 * 必须挂到窗口根上，否则效果一个都不跑。
 */
object LazyMountPolicy {

    fun needsLockStage(edge: TransitionEdge?): Boolean {
        if (edge == null) return false
        return edge.from != SceneState.AOD && edge.to != SceneState.AOD
    }

    /**
     * 入息屏边预挂：息屏根还没建出来时先在窗口根挂一层。
     *
     * 按电源后系统先建息屏窗口、主线程被占住，等息屏根再挂会丢掉边的前段；
     * 提前挂在窗口根上，边一起来就有层可画，息屏根出现后按同窗口复用迁过去。
     */
    fun needsAodPreMount(edge: TransitionEdge?): Boolean {
        if (edge == null) return false
        return edge.to == SceneState.AOD && edge.from != SceneState.AOD
    }

    /**
     * 息屏根撤层后仍可续播的边：目标是锁屏时窗口根就是合法舞台。
     *
     * 唤醒路径上系统先隐藏息屏根、随后才跑完整的 AOD→锁屏进度；
     * 此时若直接撤层，这条边的逐帧效果一条都跑不到。
     * 只在撤层那一刻接管，不起播时就挂，避免与息屏层双画。
     */
    fun continuesOnLockStage(edge: TransitionEdge?): Boolean =
        edge == TransitionEdge.AOD_TO_LOCK

    /**
     * 息屏根撤层后改挂独立窗口的边：目标是桌面。
     *
     * 桌面不在本进程，锁屏面也不是这条边的落点；只有自建覆盖窗口能承载整条边。
     */
    fun continuesOnOverlayStage(edge: TransitionEdge?): Boolean =
        edge == TransitionEdge.AOD_TO_HOME

    /** 独立窗口承载的边整条边按源面画：本进程没有桌面舞台，交回宿主面会画成锁屏。 */
    fun keepsSourceSurface(edge: TransitionEdge?): Boolean =
        continuesOnOverlayStage(edge)
}
