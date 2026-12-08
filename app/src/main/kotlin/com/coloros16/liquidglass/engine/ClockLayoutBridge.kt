package com.coloros16.liquidglass.engine

/**
 * 自绘时钟几何桥：渲染层写入屏幕坐标下的时钟块上下边，锁屏布局 hook 同步读取。
 *
 * 纯 JVM：不持线程、不轮询、不引用 android。写入发生在绘制帧内，读取由系统布局调用触发。
 * [isActive] 为 false 时布局 hook 必须原样返回系统值；[isLayoutFollowing] 额外要求消费方已装。
 */
object ClockLayoutBridge {

    @Volatile
    private var active = false

    @Volatile
    private var consumer = false

    @Volatile
    private var top = 0f

    @Volatile
    private var bottom = 0f

    @Volatile
    private var lockFace = false

    @Volatile
    private var generation = 0L

    /** 布局 hook 是否已装上：没装时安全线不能退场。 */
    fun setConsumerAvailable(available: Boolean) {
        consumer = available
    }

    /** 发布当前帧自绘钟的屏幕矩形（像素）；非法值按交回处理。 */
    fun publish(topPx: Float, bottomPx: Float, onLockFace: Boolean) {
        if (!topPx.isFinite() || !bottomPx.isFinite() || bottomPx <= topPx || bottomPx <= 0f) {
            clear()
            return
        }
        top = topPx
        bottom = bottomPx
        lockFace = onLockFace
        active = true
        generation++
    }

    /** 交回系统时钟：布局 hook 立即回落到原生几何。 */
    fun clear() {
        active = false
        top = 0f
        bottom = 0f
        lockFace = false
        generation++
    }

    /** 自绘钟当前是否真的在画。 */
    fun isActive(): Boolean = active

    /** 当前帧画在锁屏面：息屏面的几何不得参与锁屏通知布局。 */
    fun isLockFace(): Boolean = lockFace

    /** 自绘钟在画且布局 hook 已装：此时才允许撤掉旧安全线。 */
    fun isLayoutFollowing(): Boolean = active && consumer

    fun topPx(): Float = top

    fun bottomPx(): Float = bottom

    fun generation(): Long = generation
}
