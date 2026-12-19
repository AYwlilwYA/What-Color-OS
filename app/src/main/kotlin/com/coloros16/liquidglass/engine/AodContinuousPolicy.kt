package com.coloros16.liquidglass.engine

/**
 * 锁屏灭屏的连续息屏策略：把「亮屏 → 关屏 → 息屏」压成「亮屏 → 息屏」。
 *
 * 本机（面板不支持直进息屏）系统在 `onDreamingStart` 只给 500ms 亮屏窗口，
 * 窗口一过先把屏关掉、再点息屏，中间约 0.6s 纯黑。模块要消掉这段黑，
 * 就得把亮屏窗口延长到自己的转场长度，并在窗口结束时直接请求息屏（DOZE）。
 * 纯求值，读键与调用系统方法由 hook 侧负责。
 */
object AodContinuousPolicy {

    /** 系统正常息屏给的亮屏窗口，见 `PROCESS_TYPE_NORMAL_AOD` 的 `requestScreenStateWhileDreamingStart(500, ...)`。 */
    const val SYSTEM_WINDOW_MS = 500L

    /** 窗口在转场之外的余量：盖住首帧布局与唤醒锁换手。 */
    const val WINDOW_MARGIN_MS = 350L

    /** 息屏维持多久：够静止链接手就交回系统，到点客户端重置为 DOZE_SUSPEND。 */
    const val DOZE_HOLD_MS = 1200

    /** 只接管正常息屏；工坊/全景息屏有自己的蒙层与显示策略，动了会破它们。 */
    const val REASON_NORMAL = "PROCESS_TYPE_NORMAL_AOD"

    /** 显示状态：2 = 亮屏，1 = 关屏，3 = 息屏。 */
    const val STATE_ON = 2
    const val STATE_OFF = 1
    const val STATE_DOZE = 3

    /**
     * 本次灭屏是否由模块接管。
     *
     * [continuous] 是舞台总闸（总开关 ∧ 息屏衔接 ∧ 息屏面开关）的合成结果，
     * [reshow] 为系统重显息屏（不是新一次灭屏），[reason] 是系统给的进程类型。
     */
    fun takesOver(
        continuous: Boolean,
        reshow: Boolean,
        reason: String?,
    ): Boolean = continuous && !reshow && reason == REASON_NORMAL

    /** 延长后的亮屏窗口：至少盖住一条锁屏→息屏边。 */
    fun windowMs(edgeMs: Long): Long = maxOf(edgeMs, SYSTEM_WINDOW_MS) + WINDOW_MARGIN_MS

    /** 窗口结束时请求的显示状态：直接进息屏，不经过关屏。 */
    fun stateAtWindowEnd(): Int = STATE_DOZE

    // 普通熄屏在系统解除转场阻塞后请求低功耗显示。
    fun afterNormalMask(process: Int, dreaming: Boolean, enabled: Boolean, visible: Boolean) =
        process == 0 && dreaming && enabled && visible

    // 只补锁屏超时直接关屏分支缺少的息屏请求。
    fun recoverTimeout(process: Int, offPolicy: Boolean, dreaming: Boolean, enabled: Boolean, visible: Boolean) =
        process == 1 && offPolicy && dreaming && enabled && visible

    /** 本机是否具备接管条件（窗口时长放得进系统上限 5000ms）。 */
    fun windowFits(windowMs: Long): Boolean = windowMs in 1..5000
}
