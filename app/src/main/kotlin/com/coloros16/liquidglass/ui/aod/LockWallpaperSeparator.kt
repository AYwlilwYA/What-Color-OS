package com.coloros16.liquidglass.ui.aod

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import com.coloros16.liquidglass.engine.effect.LockWallpaperPolicy
import com.coloros16.liquidglass.log.Lg
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * 把当前锁屏画面复制成独立锁屏壁纸（FLAG_LOCK），让锁屏壁纸效果不再出现在桌面。
 *
 * 系统没有独立锁屏壁纸时，锁屏显示的就是桌面那张图；此时锁屏效果必然同时出现在桌面。
 * 独立化会真正改动系统壁纸，属于用户可见操作，只在用户明确确认后执行。
 */
object LockWallpaperSeparator {

    private const val TAG = "LgAodUi"

    class Result(val ok: Boolean, val reason: String)

    /** 锁屏是否与桌面共用同一张壁纸（一次轻量 binder 调用）。 */
    fun sharesWithHome(context: Context, homeFollowLock: Boolean): Boolean {
        val lockId = runCatching {
            WallpaperManager.getInstance(context).getWallpaperId(WallpaperManager.FLAG_LOCK)
        }.getOrDefault(-1)
        return LockWallpaperPolicy.sharesWithHome(homeFollowLock, lockId)
    }

    /** 系统里已经有独立锁屏壁纸（与模块的「跟随锁屏」开关无关）。 */
    fun isLockIndependent(context: Context): Boolean =
        runCatching {
            WallpaperManager.getInstance(context).getWallpaperId(WallpaperManager.FLAG_LOCK) > 0
        }.getOrDefault(false)

    /** 桌面是动态壁纸：动态画面无法复制成静态锁屏图。 */
    fun liveHomeBlocked(context: Context): Boolean =
        runCatching { WallpaperManager.getInstance(context).wallpaperInfo != null }.getOrDefault(false)

    /**
     * 执行独立化。**必须在后台线程调用。**
     * 顺序：备份桌面 → 取当前锁屏画面 → 写 FLAG_LOCK。
     */
    fun separate(context: Context): Result {
        val wm = runCatching { WallpaperManager.getInstance(context) }.getOrNull()
            ?: return Result(false, "no-manager")
        val lockId = runCatching { wm.getWallpaperId(WallpaperManager.FLAG_LOCK) }.getOrDefault(-1)
        if (lockId > 0) return Result(false, "already-independent")
        if (liveHomeBlocked(context)) return Result(false, "live-home")
        if (!backup(context, WallpaperManager.FLAG_SYSTEM, "home")) return Result(false, "backup-home")
        val drawable = runCatching { wm.getDrawable(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
            ?: return Result(false, "nosource")
        val bitmap = rasterize(drawable) ?: return Result(false, "rasterize")
        return try {
            wm.setBitmap(bitmap, null, true, WallpaperManager.FLAG_LOCK)
            Lg.i(TAG, "lock wallpaper separated from home ${bitmap.width}x${bitmap.height}")
            Result(true, "separated")
        } catch (t: Throwable) {
            Lg.w(TAG, "lock wallpaper separate failed", t)
            Result(false, "set-bitmap")
        } finally {
            bitmap.recycle()
        }
    }

    private fun rasterize(drawable: Drawable): Bitmap? = try {
        val width = drawable.intrinsicWidth.coerceAtLeast(1)
        val height = drawable.intrinsicHeight.coerceAtLeast(1)
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            drawable.setBounds(0, 0, width, height)
            drawable.draw(Canvas(it))
        }
    } catch (t: Throwable) {
        Lg.w(TAG, "lock wallpaper rasterize failed", t)
        null
    }

    /** 备份原图：优先拷原始壁纸文件（无损），拿不到再栅格化 Drawable。 */
    fun backup(context: Context, flag: Int, label: String): Boolean {
        try {
            val wm = WallpaperManager.getInstance(context)
            val dir = File(context.filesDir, "wallpaper-backup").apply { mkdirs() }
            val stamp = System.currentTimeMillis()
            val raw = runCatching { wm.getWallpaperFile(flag) }.getOrNull()
            if (raw != null) {
                val out = File(dir, "$label-$stamp.jpg")
                try {
                    FileInputStream(raw.fileDescriptor).use { input ->
                        FileOutputStream(out).use { input.copyTo(it) }
                    }
                } finally {
                    raw.close()
                }
                Lg.i(TAG, "wallpaper backup state=$label file=$out raw=true")
                return true
            }
            val drawable = wm.getDrawable(flag)
            if (drawable == null) {
                Lg.w(TAG, "wallpaper backup skipped state=$label reason=nosource")
                return false
            }
            val width = drawable.intrinsicWidth.coerceAtLeast(1)
            val height = drawable.intrinsicHeight.coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            drawable.setBounds(0, 0, width, height)
            drawable.draw(Canvas(bmp))
            val out = File(dir, "$label-$stamp.png")
            val written = FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            if (!written) {
                runCatching { out.delete() }
                Lg.w(TAG, "wallpaper backup failed state=$label reason=compress")
                return false
            }
            Lg.i(TAG, "wallpaper backup state=$label file=$out raw=false")
            return true
        } catch (t: Throwable) {
            Lg.w(TAG, "wallpaper backup failed state=$label", t)
            return false
        }
    }
}
