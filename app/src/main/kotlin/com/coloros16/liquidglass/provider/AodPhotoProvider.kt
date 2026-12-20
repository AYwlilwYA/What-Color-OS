package com.coloros16.liquidglass.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.coloros16.liquidglass.log.Lg

/**
 * 息屏照片只读 provider（模块 App 进程）。
 *
 * 授权模型：`android:readPermission="android.permission.STATUS_BAR_SERVICE"` —— 只有持有该
 * 平台权限的调用方（SystemUI 等系统组件）能读，模块自身同 uid 也可读。不需要 URI 凭证，
 * 重启/更新后依旧可用（文件与 provider 声明都在包里）。
 *
 * 只按槽位白名单出图（style / frame），路径里其余形态一律拒绝。
 */
class AodPhotoProvider : ContentProvider() {

    private companion object {
        const val TAG = "LgAodPhoto"
    }

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? =
        if (AodPhotoChannel.slotForPath(uri.path) != null) "image/jpeg" else null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val slot = AodPhotoChannel.slotForPath(uri.path) ?: return null
        if (mode != "r") return null
        val ctx = context ?: return null
        val file = if (slot == com.coloros16.liquidglass.engine.PresetBackdrop.SLOT) {
            val id = uri.lastPathSegment?.removeSuffix(".jpg")?.toIntOrNull() ?: return null
            PresetWallpaperFile.read(ctx, id) ?: return null
        } else AodPhotoChannel.versionFor(ctx, uri.path) ?: AodPhotoChannel.fileFor(ctx, slot)
        if (!file.isFile || file.length() <= 0L) {
            Lg.w(TAG, "aod-photo-open missing slot=$slot")
            return null
        }
        Lg.i(TAG, "aod-photo-open slot=$slot bytes=${file.length()}")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }
}
