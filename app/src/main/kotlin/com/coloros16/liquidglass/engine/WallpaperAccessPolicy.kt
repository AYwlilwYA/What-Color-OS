package com.coloros16.liquidglass.engine

/** 系统壁纸读取失败后的补权限节奏：一次绑定内只申请一次、只提示一次。 */
object WallpaperAccessPolicy {

    /** 还没申请过才发起权限申请，避免拒绝后无限重试。 */
    fun shouldRequest(alreadyRequested: Boolean): Boolean = !alreadyRequested

    /** 同一绑定内只提示一次，避免反复弹提示。 */
    fun shouldNotify(alreadyNotified: Boolean): Boolean = !alreadyNotified
}
