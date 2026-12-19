package com.coloros16.liquidglass.hook

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.TaskInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.PowerManager
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.view.Display
import com.coloros16.liquidglass.log.Lg
import java.text.Collator

// 固定项按包名去重，临时不可见的应用保留原槽。
internal object SidebarPins {
    fun key(user: Int, serial: Long): String {
        require(user >= 0 && serial >= 0)
        return "pins_v1_${user}_$serial"
    }

    fun read(value: String?): List<String> =
        value.orEmpty().lineSequence().filter { it.isNotBlank() }.distinct().toList()

    fun change(order: List<String>, pkg: String, pin: Boolean): List<String> = when {
        !pin -> order - pkg
        pkg in order -> order
        else -> order + pkg
    }

    fun <T> recentSlots(items: List<T>, pinned: Set<String>, slots: Int, packageOf: (T) -> String): List<T> =
        items.asSequence().distinctBy(packageOf).filter { packageOf(it) !in pinned }.take(slots).toList()

    fun move(order: List<String>, visible: Set<String>, pkg: String, index: Int): List<String> {
        val shown = order.filter { it in visible }.toMutableList()
        if (!shown.remove(pkg)) return order
        shown.add(index.coerceIn(0, shown.size), pkg)
        val it = shown.iterator()
        return order.map { name -> if (name in visible) it.next() else name }
    }
}

// 只允许当前用户主屏上身份完整且可参与最近任务的应用。
internal object SidebarTaskPolicy {
    fun accepts(user: Int, taskUser: Int, display: Int, taskId: Int, running: Boolean,
                flags: Int, top: String?, base: String?): Boolean =
        user >= 0 && taskUser == user && display == Display.DEFAULT_DISPLAY &&
            taskId >= 0 && running && flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS == 0 &&
            !top.isNullOrBlank() && top == base

    fun allowed(pkg: String, host: String, blocked: Set<String>, sameUser: Boolean,
                enabled: Boolean, appFlags: Int, activityFlags: Int): Boolean =
        sameUser && enabled && pkg != host && pkg !in blocked &&
            appFlags and ApplicationInfo.FLAG_SUSPENDED == 0 &&
            activityFlags and (ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS or ActivityInfo.FLAG_NO_HISTORY) == 0
}

@Suppress("DEPRECATION")
internal class SidebarApps(val context: Context) {
    data class App(val component: ComponentName, val title: String, val taskId: Int = -1)

    private val pm = context.packageManager
    private val prefs by lazy {
        context.applicationContext.getSharedPreferences("lg_sidebar_apps", Context.MODE_PRIVATE)
    }

    private fun unlocked(): Boolean {
        val lock = context.getSystemService(KeyguardManager::class.java)
        return context.getSystemService(PowerManager::class.java).isInteractive &&
            !lock.isKeyguardLocked && !lock.isDeviceLocked
    }

    // 每次查询重新取用户和保护列表，不跨窗口复用权限判断。
    private inner class Session {
        val am = context.getSystemService(ActivityManager::class.java)
        val users = context.getSystemService(UserManager::class.java)
        val user = currentUser()
        val key by lazy { SidebarPins.key(user, users.getSerialNumberForUser(Process.myUserHandle())) }
        val blocked: Set<String>

        init {
            val session = UserHandle::class.java.getMethod("getIdentifier").invoke(Process.myUserHandle())
            check(session == user && users.isUserUnlocked && !users.isManagedProfile)
            check(am.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE)
            val type = Class.forName("com.oplus.app.OPlusAccessControlManager")
            val access = checkNotNull(type.getMethod("getInstance").invoke(null))
            val args = arrayOf(String::class.java, Integer.TYPE)
            val enabled = type.getMethod("getAccessControlEnabled", *args)
            val list = type.getMethod("getAccessControlAppsInfo", *args)
            blocked = buildSet {
                for (mode in listOf("type_encrypt", "type_hide")) {
                    if (!(enabled.invoke(access, mode, user) as Boolean)) continue
                    val apps = list.invoke(access, mode, user) as Map<*, *>
                    for (pkg in apps.keys) add(pkg as String)
                }
            }
        }

        fun active(): Boolean = unlocked() && user == currentUser() && users.isUserUnlocked &&
            am.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE

        fun eligible(info: ActivityInfo): Boolean {
            val app = info.applicationInfo
            return app.packageName == info.packageName && SidebarTaskPolicy.allowed(
                app.packageName, context.packageName, blocked,
                UserHandle.getUserHandleForUid(app.uid) == Process.myUserHandle(),
                info.enabled && app.enabled, app.flags, info.flags,
            )
        }

        // 仅收录可从桌面公开启动的入口。
        fun launchers(pkg: String? = null): Sequence<ActivityInfo> {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
            return pm.queryIntentActivities(intent, 0).asSequence().mapNotNull { it.activityInfo }
                .filter { it.exported && (pkg == null || pkg == it.packageName) && eligible(it) }
        }

        fun task(t: TaskInfo, foreground: Boolean = false): ActivityInfo? {
            val top = t.topActivity ?: return null
            val pkg = top.packageName
            if (!SidebarTaskPolicy.accepts(
                    user, taskUser.getInt(t), taskDisplay.getInt(t), t.taskId, t.isRunning,
                    t.baseIntent.flags, pkg, (t.baseActivity ?: t.baseIntent.component)?.packageName,
                )) return null
            val info = pm.getActivityInfo(top, 0)
            if (!eligible(info)) return null
            val launch = pm.getLaunchIntentForPackage(pkg)?.component
            val entry = when {
                launch != null -> pm.getActivityInfo(launch, 0)
                foreground -> pm.resolveActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    PackageManager.MATCH_DEFAULT_ONLY,
                )?.activityInfo
                else -> null
            } ?: return null
            if (entry.packageName != pkg || !entry.exported || !eligible(entry)) return null
            return info
        }

        fun tasks(): List<ActivityManager.RecentTaskInfo> = am.getRecentTasks(18, 0)

        fun foreground(): TaskInfo? =
            runCatching { am.getRunningTasks(8) }.getOrNull()
                ?.firstOrNull { taskDisplay.getInt(it) == Display.DEFAULT_DISPLAY }
                ?: tasks().singleOrNull { taskDisplay.getInt(it) == Display.DEFAULT_DISPLAY && it.isVisible }

        fun current(label: Boolean): App? {
            val front = foreground() ?: return null
            val info = task(front, foreground = true) ?: return null
            return app(info, front.taskId, label)
        }

        fun pins() = SidebarPins.read(prefs.getString(key, null))
    }

    private fun app(info: ActivityInfo, taskId: Int = -1, label: Boolean = true): App {
        val component = ComponentName(info.packageName, info.name)
        val title = if (label) runCatching { info.applicationInfo.loadLabel(pm).toString() }.getOrNull() else null
        return App(component, title?.takeIf { it.isNotBlank() } ?: info.packageName, taskId)
    }

    private inline fun <T> query(action: String, fallback: T, block: Session.() -> T): T = try {
        if (!unlocked()) fallback else Session().run {
            val value = block()
            if (active()) value else fallback
        }
    } catch (error: Throwable) {
        Lg.w(TAG, "$action unavailable ${error.javaClass.simpleName}")
        fallback
    }

    // 手势预检只取身份，不在主线程解码应用资源。
    fun current(): App? = query<App?>("current", null) { current(label = false) }

    fun recent(): List<App> = query("recent", emptyList()) {
        val front = current(label = true) ?: return@query emptyList()
        val seen = hashSetOf(front.component.packageName)
        val out = arrayListOf(front)
        for (t in runCatching { tasks() }.getOrDefault(emptyList())) {
            val pkg = t.topActivity?.packageName ?: continue
            if (pkg in seen) continue
            val info = runCatching { task(t) }.getOrNull() ?: continue
            if (seen.add(pkg)) out.add(app(info, t.taskId))
        }
        out
    }

    fun all(): List<App> = query("all", emptyList()) {
        val collator = Collator.getInstance()
        launchers().distinctBy { it.packageName }.map { app(it) }.toList().sortedWith { a, b ->
            val compare = collator.compare(a.title, b.title)
            if (compare != 0) compare else a.component.packageName.compareTo(b.component.packageName)
        }
    }

    fun pinned(): List<App> = query("pinned", emptyList()) {
        pins().mapNotNull { pkg -> launchers(pkg).firstOrNull()?.let { app(it) } }
    }

    private fun updatePins(edit: Session.(List<String>) -> List<String>) {
        query("pins", Unit) {
            synchronized(pinLock) {
                val before = pins()
                val after = edit(before)
                if (after != before && active()) {
                    prefs.edit().putString(key, after.joinToString("\n")).apply()
                    Lg.i(TAG, "pins updated count=${after.size}")
                }
            }
        }
    }

    fun setPinned(app: App, pin: Boolean) {
        val pkg = app.component.packageName
        updatePins { order ->
            if (pin && launchers(pkg).none()) order else SidebarPins.change(order, pkg, pin)
        }
    }

    fun movePinned(app: App, index: Int) {
        updatePins { order ->
            val shown = order.filter { launchers(it).any() }.toSet()
            SidebarPins.move(order, shown, app.component.packageName, index)
        }
    }

    fun icon(app: App): Drawable? = query<Drawable?>("icon", null) {
        val info = pm.getActivityInfo(app.component, 0)
        if (eligible(info)) info.applicationInfo.loadIcon(pm) else null
    }

    fun launch(app: App): Boolean {
        val verified = query("launch", false) {
            when {
                app.taskId == -1 -> launchers(app.component.packageName).any { it.name == app.component.className }
                app.taskId < 0 -> false
                else -> {
                    val front = foreground()
                    val isFront = front?.taskId == app.taskId
                    val actual = if (isFront) front else tasks().firstOrNull { it.taskId == app.taskId }
                    actual != null && actual.topActivity == app.component && task(actual, isFront) != null
                }
            }
        }
        if (!verified) return false
        return runCatching { SidebarFreeform.launch(context, app.component, app.taskId) }
            .onFailure { Lg.w(TAG, "launch failed ${it.javaClass.simpleName}") }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "LgRightSidebar"
        private val pinLock = Any()
        private val taskUser by lazy { TaskInfo::class.java.getField("userId") }
        private val taskDisplay by lazy { TaskInfo::class.java.getField("displayId") }
        private val userMethod by lazy { ActivityManager::class.java.getMethod("getCurrentUser") }
        private fun currentUser(): Int = userMethod.invoke(null) as Int
    }
}
