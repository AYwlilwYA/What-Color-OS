package com.coloros16.liquidglass.entry

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.LauncherRegistration
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.hook.LauncherFolderStyleHook
import io.github.libxposed.api.XposedInterface

internal class LauncherLifecycle(
    private val api: XposedInterface,
    private val install: (ClassLoader) -> Unit,
) {
    private val gate = LauncherRegistration()
    private var mounted = false
    private var app: Application? = null
    private val resume = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            if (activity.application !== app) return
            start(activity.classLoader, "resume")
        }
        override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private var waiting: SharedPreferences? = null
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    @Synchronized
    fun mount(loader: ClassLoader): Boolean {
        if (mounted) return true
        val current = runCatching { Lg.processContext() as? Application }.getOrNull()
        if (current?.javaClass?.name == LauncherRegistration.APPLICATION) {
            mounted = true
            start(current.classLoader, "running-application")
            return true
        }
        return try {
            val app = Class.forName(LauncherRegistration.APPLICATION, false, loader)
            val create = app.getDeclaredMethod("onCreate")
            api.hook(create)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val application = chain.getThisObject() as? Application
                    start(application?.classLoader ?: loader, "application")
                    chain.proceed()
                }
            mounted = true
            Lg.i(TAG, "launcher-entry mounted ${app.name}.onCreate")
            true
        } catch (failure: Throwable) {
            Lg.w(TAG, "launcher-entry lifecycle unavailable ${failure.javaClass.simpleName}")
            false
        }
    }

    @Synchronized
    fun start(loader: ClassLoader, reason: String) {
        try {
            // 桌面回前台时重新读取配置，补齐跨进程未送达的开关事件。
            if (app == null) {
                val current = Lg.processContext() as? Application
                if (current?.javaClass?.name == LauncherRegistration.APPLICATION) {
                    current.registerActivityLifecycleCallbacks(resume)
                    app = current
                }
            }
            val prefs = Prefs.read(api)
            when (gate.take(prefs.getBoolean(Prefs.KEY_MASTER, false))) {
                LauncherRegistration.Action.SKIP -> if (reason == "resume") LauncherFolderStyleHook.refresh(prefs)
                LauncherRegistration.Action.INSTALL -> {
                    detachListener()
                    Lg.i(TAG, "launcher-entry start reason=$reason loader=${loader.javaClass.name}")
                    install(loader)
                }
                LauncherRegistration.Action.WAIT -> {
                    if (listener != null) return
                    val main = Handler(Looper.getMainLooper())
                    val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                        if (key == null || key == Prefs.KEY_MASTER) main.post { start(loader, "master-change") }
                    }
                    prefs.registerOnSharedPreferenceChangeListener(changed)
                    listener = changed
                    waiting = prefs
                    Lg.i(TAG, "launcher-entry waiting masterPresent=${prefs.contains(Prefs.KEY_MASTER)}")
                    // 补上首次读值和监听注册之间已经完成的同步。
                    if (prefs.getBoolean(Prefs.KEY_MASTER, false)) start(loader, "master-synced")
                }
            }
        } catch (failure: Throwable) {
            Lg.e(TAG, "launcher-entry failed reason=$reason", failure)
        }
    }

    private fun detachListener() {
        listener?.let { runCatching { waiting?.unregisterOnSharedPreferenceChangeListener(it) } }
        listener = null
        waiting = null
    }

    @Synchronized
    fun close() {
        gate.close()
        app?.unregisterActivityLifecycleCallbacks(resume)
        app = null
        detachListener()
    }

    private companion object {
        const val TAG = "LiquidGlass"
    }
}
