package com.coloros16.liquidglass.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.sf.SfGlassChannel
import com.coloros16.liquidglass.ui.SfLocalModule

class SfBridgeProvider : ContentProvider() {
    override fun onCreate() = true

    // 只接受系统界面身份和固定的玻璃会话操作。
    @Synchronized
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = requireNotNull(context)
        val uid = Binder.getCallingUid()
        if (ctx.checkCallingPermission("android.permission.STATUS_BAR_SERVICE") != PackageManager.PERMISSION_GRANTED ||
            callingPackage != "com.android.systemui" ||
            ctx.packageManager.getPackageUid("com.android.systemui", 0) != uid
        ) throw SecurityException("SystemUI only")
        val identity = Binder.clearCallingIdentity()
        try {
            val prefs = Prefs.read(ctx)
            val allowed = prefs.getBoolean(Prefs.KEY_MASTER, false) &&
                prefs.getString(Prefs.KEY_RENDER_MODE, null) == Prefs.RENDER_MODE_SF
            val result = when {
                method == "close" -> SfGlassChannel.writeLocalConf(0, "") to "closed"
                !allowed -> false to "disabled"
                SfLocalModule.regionsOnly(ctx) -> false to "regions only"
                method == "probe" -> SfGlassChannel.probeChannelSync()
                method == "open" -> {
                    val size = android.graphics.Point()
                    @Suppress("DEPRECATION")
                    ctx.getSystemService(android.view.WindowManager::class.java).defaultDisplay.getRealSize(size)
                    if (size.x < 100 || size.y < 100) false to "no display"
                    else SfGlassChannel.writeLocalConf(1, "${size.x}x${size.y}") to "screen=${size.x}x${size.y}"
                }
                else -> false to "unknown"
            }
            return Bundle().apply {
                putBoolean("ok", result.first)
                putString("reason", result.second.take(100))
            }
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
}
