package com.coloros16.liquidglass.engine

/**
 * 世界层绘制门：决定这一帧要不要画壁纸/世界层。
 *
 * 息屏根里只有我们的层，静止期也要画；锁屏面挂在窗口根上时，
 * 静止期若照样画就会盖住锁屏内容 —— 那里只允许转场期画。
 */
object WorldDrawPolicy {

    /**
     * 本层本帧是否允许出任何像素。
     *
     * 世界层、效果层、整屏压暗走同一个判据：锁屏/桌面面挂在窗口根上，
     * 静止期任何一项照画都会盖住系统内容，只有转场期才允许。
     */
    fun allowPaint(active: Boolean, surface: SceneState): Boolean =
        active || surface == SceneState.AOD

    fun allowWorld(active: Boolean, surface: SceneState): Boolean =
        allowPaint(active, surface)
}
