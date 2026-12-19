package com.coloros16.liquidglass.hook

import android.app.WallpaperManager
import android.os.Build
import com.coloros16.liquidglass.engine.LockWallpaperSelection

// 独立锁屏和跟随桌面分别判断，避免用桌面动态状态覆盖锁屏。
internal fun WallpaperManager.liveOnLock(
    lockId: Int = runCatching { getWallpaperId(WallpaperManager.FLAG_LOCK) }.getOrDefault(-1),
    homeLive: Boolean = runCatching { wallpaperInfo != null }.getOrDefault(false),
): Boolean {
    val separate = if (Build.VERSION.SDK_INT >= 34) {
        runCatching { getWallpaperInfo(WallpaperManager.FLAG_LOCK) != null }.getOrNull()
    } else null
    return LockWallpaperSelection.live(lockId, separate, homeLive)
}
