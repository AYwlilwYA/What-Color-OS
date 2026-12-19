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

    private val defaultOwner = Any()
    private var owner: Any? = null
    private var consumed = false

    /** 布局 hook 是否已装上：没装时安全线不能退场。 */
    fun setConsumerAvailable(available: Boolean) {
        consumer = available
        if (!available) consumed = false
    }

    // 返回是否需要重排通知，按系统最终接收的整数像素去重
    fun publish(topPx: Float, bottomPx: Float, onLockFace: Boolean, source: Any = defaultOwner): Boolean {
        if (!onLockFace && lockFace && source !== owner) return false
        if (!topPx.isFinite() || !bottomPx.isFinite() || bottomPx <= topPx || bottomPx <= 0f) {
            return clear(source)
        }
        val changed = lockFace != onLockFace || (onLockFace && bottom.toInt() != bottomPx.toInt())
        owner = source
        top = topPx
        bottom = bottomPx
        lockFace = onLockFace
        active = true
        if (changed) {
            consumed = false
            generation++
        }
        return changed
    }

    // 只有发布该几何的层可以撤回
    fun clear(source: Any): Boolean {
        if (source !== owner) return false
        val changed = lockFace
        clear()
        return changed
    }

    /** 交回系统时钟：布局 hook 立即回落到原生几何。 */
    fun clear() {
        owner = null
        consumed = false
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

    // 系统布局实际采用本次底边后才撤销安全线
    fun markConsumed() {
        consumed = consumer && active && lockFace
    }

    fun isLayoutFollowing(): Boolean = active && lockFace && consumer && consumed

    fun topPx(): Float = top

    fun bottomPx(): Float = bottom

    fun generation(): Long = generation
}
