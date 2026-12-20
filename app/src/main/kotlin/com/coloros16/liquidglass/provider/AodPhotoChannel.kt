package com.coloros16.liquidglass.provider

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.coloros16.liquidglass.engine.PresetBackdrop
import com.coloros16.liquidglass.engine.AodWallpaperImages
import com.coloros16.liquidglass.log.Lg
import java.io.File
import java.io.FileOutputStream

/**
 * 息屏照片跨进程通道（App 侧）：用户选的照片压缩落成模块自有文件，SystemUI 经本模块
 * provider 读取。
 *
 * 为什么不能直读 SAF：`ACTION_OPEN_DOCUMENT` 的持久凭证只发给发起调用的 App uid，
 * SystemUI 是另一个 uid，即使 App 有凭证也读不到；凭证还会随包更新/重装丢失。
 * 本通道不依赖任何 URI 凭证：文件在模块自己的数据目录，读取授权走 provider 的
 * `android:readPermission`（SystemUI 持有 `STATUS_BAR_SERVICE`）。
 */
object AodPhotoChannel {

    private const val TAG = "LgAodPhoto"

    /** provider authority 后缀（与 AndroidManifest 的 `${applicationId}.aodphoto` 对应）。 */
    const val AUTHORITY_SUFFIX = ".aodphoto"

    const val SLOT_STYLE = "style"
    const val SLOT_FRAME = "frame"

    private const val DIR = "aod-photo"
    private const val MAX_EDGE = 2560
    private const val JPEG_QUALITY = 90

    private val STAMP_NAME = Regex("""\d{1,19}\.jpg""")

    /** 槽位白名单（写入与 provider 出图共用，杜绝任意路径）。 */
    fun slotOf(raw: String?): String? = when (raw) {
        PresetBackdrop.SLOT, SLOT_STYLE, SLOT_FRAME, AodWallpaperImages.LOCK, AodWallpaperImages.HOME,
        AodWallpaperImages.INITIAL_LOCK, AodWallpaperImages.INITIAL_HOME -> raw
        else -> null
    }

    /** URI 路径 `/<slot>/<stamp>.jpg` → 槽位；其余一律 null。 */
    fun slotForPath(path: String?): String? {
        val parts = path?.trim('/')?.split('/') ?: return null
        if (parts.size != 2) return null
        if (!STAMP_NAME.matches(parts[1])) return null
        if (parts[0] == PresetBackdrop.SLOT) {
            val id = parts[1].removeSuffix(".jpg").toIntOrNull() ?: return null
            if (PresetBackdrop.asset(id) == null) return null
        }
        return slotOf(parts[0])
    }

    /** provider authority（App 进程用 [Context.getPackageName]，与 manifest 占位符同源）。 */
    fun authority(packageName: String): String = packageName + AUTHORITY_SUFFIX

    /** 照片 URI：路径带毫秒戳，照片换了 URI 就变，hook 侧按 URI 判缓存自然重解。 */
    fun uriString(packageName: String, slot: String, stampMs: Long): String? =
        slotOf(slot)?.let { "content://${authority(packageName)}/$it/$stampMs.jpg" }

    fun dir(context: Context): File = File(context.filesDir, DIR)

    fun fileFor(context: Context, slot: String): File = File(dir(context), "$slot.jpg")

    private fun version(context: Context, slot: String, stamp: Long) =
        File(dir(context), "$slot-$stamp.jpg")

    // 新配置用不可变版本，历史 URI 仍能读取旧槽位。
    fun versionFor(context: Context, path: String?): File? {
        val slot = slotForPath(path) ?: return null
        val stamp = path?.substringAfterLast('/')?.removeSuffix(".jpg")?.toLongOrNull() ?: return null
        return version(context, slot, stamp).takeIf { it.isFile }
    }

    @Synchronized
    private fun publish(context: Context, slot: String, tmp: File): String? {
        var stamp = System.currentTimeMillis()
        while (version(context, slot, stamp).exists()) stamp++
        if (!tmp.renameTo(version(context, slot, stamp))) return null
        return uriString(context.packageName, slot, stamp)
    }

    // 后台写入分面壁纸，完成后用带版本号的只读地址通知系统进程。
    @Synchronized
    internal fun saveWallpaper(context: Context, slot: String, bitmap: Bitmap): String? {
        if (slotOf(slot) == null || slot == SLOT_STYLE || slot == SLOT_FRAME) return null
        val tmp = File(dir(context), "$slot.tmp")
        return runCatching {
            dir(context).mkdirs()
            val edge = maxOf(bitmap.width, bitmap.height)
            val image = if (edge <= 2560) bitmap else Bitmap.createScaledBitmap(
                bitmap, (bitmap.width * 2560L / edge).toInt().coerceAtLeast(1),
                (bitmap.height * 2560L / edge).toInt().coerceAtLeast(1), true,
            )
            try {
                FileOutputStream(tmp).use { check(image.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
                publish(context, slot, tmp)
            } finally {
                if (image !== bitmap) image.recycle()
            }
        }.onFailure { Lg.w(TAG, "wallpaper save failed slot=$slot ${it.javaClass.simpleName}") }.getOrNull()
    }

    /**
     * 把用户选的照片采样压缩落盘，返回给 hook 读的 content URI；失败返回 null。
     * 先写临时文件再改名，避免 hook 读到半截文件。
     */
    @Synchronized
    fun import(context: Context, slot: String, source: Uri): String? {
        val target = slotOf(slot) ?: return null
        val tmp = File(dir(context).apply { mkdirs() }, "$target.tmp")
        return try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                Lg.w(TAG, "aod-photo-import no-bounds slot=$target")
                return null
            }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_EDGE) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = resolver.openInputStream(source)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null
            val encoded = try {
                FileOutputStream(tmp).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                }
            } finally {
                bitmap.recycle()
            }
            if (!encoded) {
                tmp.delete()
                return null
            }
            val uri = publish(context, target, tmp) ?: return null
            Lg.i(TAG, "aod-photo-import ok slot=$target")
            uri
        } catch (t: Throwable) {
            tmp.delete()
            Lg.w(TAG, "aod-photo-import failed slot=$slot ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }
}
