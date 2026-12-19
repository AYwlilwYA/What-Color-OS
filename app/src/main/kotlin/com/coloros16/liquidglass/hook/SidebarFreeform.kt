package com.coloros16.liquidglass.hook

import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.UserHandle
import android.view.Display
import com.coloros16.liquidglass.log.Lg

internal object SidebarFreeform {
    private const val TAG = "LgRightSidebar"
    private const val ZOOM = 100
    private const val FROM_RECENTS = 2
    private val zoom by lazy { Class.forName("com.oplus.zoomwindow.OplusZoomWindowManager") }
    private val currentUser by lazy { ActivityManager::class.java.getMethod("getCurrentUser") }
    private val identifier by lazy { UserHandle::class.java.getMethod("getIdentifier") }
    private val supported by lazy {
        zoom.getMethod("isSupportZoomMode", String::class.java, Integer.TYPE, String::class.java, Bundle::class.java)
    }
    private val newWindow by lazy {
        zoom.getMethod("startZoomWindow", Intent::class.java, Bundle::class.java, Integer.TYPE, String::class.java)
    }
    private val fromRecents by lazy {
        Class.forName("android.app.IActivityManager").getMethod("startActivityFromRecents", Integer.TYPE, Bundle::class.java)
    }

    // 调用方已核验组件和任务身份，此处只提交通过小窗检查的请求。
    fun launch(context: Context, component: ComponentName, taskId: Int): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper() || taskId < -1) return false
        var stage = "user"
        return try {
            val user = currentUser.invoke(null) as Int
            if (user < 0 || identifier.invoke(Process.myUserHandle()) != user) return declined(stage)
            val caller = context.packageName
            stage = "capability"
            val manager = zoom.getMethod("getInstance").invoke(null) ?: return declined(stage)
            val target = component.flattenToShortString()
            val extras = Bundle().apply {
                putBoolean("androidx.activity.ShowUnSupportToast", false)
                putString("topActivityName", target)
                if (taskId >= 0) putInt("taskId", taskId)
            }
            if (supported.invoke(manager, target, user, caller, extras) != true) return declined("unsupported")
            val lock = context.getSystemService(KeyguardManager::class.java)
            if (lock.isKeyguardLocked || lock.isDeviceLocked ||
                !context.getSystemService(PowerManager::class.java).isInteractive) return declined("locked")
            val options = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle()
            options.putInt("android.activity.windowingMode", ZOOM)
            val result = if (taskId >= 0) {
                // 由系统直接转换原任务，保留栈顶页面。
                stage = "recent"
                options.putInt("zoom_task_id", taskId)
                options.putInt("android:activity.mZoomLaunchFlags", FROM_RECENTS)
                val service = ActivityManager::class.java.getMethod("getService").invoke(null)
                    ?: return declined(stage)
                fromRecents.invoke(service, taskId, options) as Int
            } else {
                // 只向原厂小窗服务传递已核验的桌面入口。
                stage = "new"
                options.putInt("extra_window_mode", ZOOM)
                val intent = Intent.makeMainActivity(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                newWindow.invoke(manager, intent, options, user, caller) as Int
            }
            val submitted = result == 0 || result == 2 || result == 3
            Lg.i(TAG, "freeform $stage result=$result submitted=$submitted")
            submitted
        } catch (failure: Throwable) {
            declined("$stage-${(failure.cause ?: failure).javaClass.simpleName}")
        }
    }

    private fun declined(reason: String): Boolean {
        Lg.w(TAG, "freeform skipped reason=$reason")
        return false
    }
}
