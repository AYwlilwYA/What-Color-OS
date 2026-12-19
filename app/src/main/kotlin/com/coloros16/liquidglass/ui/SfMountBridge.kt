package com.coloros16.liquidglass.ui

import android.app.Activity
import com.coloros16.liquidglass.R
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.sf.SfGlassChannel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

internal enum class MountTarget(val module: String, val title: String, val loadedCheck: String) {
    GLASS("lg_sf_channel", "系统玻璃", "grep -q /libdisplayppex.real.so /proc/$(pidof surfaceflinger)/maps")
}

internal object SfMountBridge {
    private const val APD = "/data/adb/ap/bin/apd"
    private const val TAG = "LgMount"

    fun install(zip: File, target: MountTarget): String {
        val file = zip.canonicalPath
        if (!file.matches(Regex("[a-zA-Z0-9_./-]+")) || !zip.isFile) return "安装包未就绪"
        val result = SfGlassChannel.runSu("""
            [ -x $APD ] || exit 11
            $APD module install '$file' || exit 12
            test -f /data/adb/modules_update/${target.module}/module.prop || test -f /data/adb/modules/${target.module}/module.prop
        """.trimIndent(), timeoutMs = 90000)
        Lg.i(TAG, "install module=${target.module} ok=${result.ok}")
        return when {
            result.ok -> "模块已提交给管理器。请在管理系统挂载中确认启用，重启后生效"
            result.err?.startsWith("exit=11 ") == true -> "当前管理器不支持直装，请导出安装包并用模块管理器安装"
            else -> "模块安装未通过，请查看管理器日志"
        }
    }

    fun show(host: Activity, target: MountTarget = MountTarget.GLASS) {
        SfGlassChannel.postIo {
            val regionsOnly = SfLocalModule.regionsOnly(host)
            val dir = "/data/adb/modules/${target.module}"
            val check = SfGlassChannel.runSu("""
                [ -x $APD ] && echo manager
                [ -f $dir/module.prop ] && echo installed
                [ -f /data/adb/modules_update/${target.module}/module.prop ] && echo pending
                [ -f $dir/disable ] && echo disabled
                [ -f $dir/remove ] && echo removing
                if ${target.loadedCheck}; then echo loaded; fi
                if [ "$(getprop debug.lg.glass)" = 1 ]; then echo active; fi
                exit 0
            """.trimIndent())
            val flags = check.out.lines().toSet()
            val available = check.ok && "manager" in flags && "installed" in flags && "removing" !in flags
            val enabled = "disabled" !in flags
            val state = when {
                !check.ok -> "无法读取，请检查 Root 权限"
                "removing" in flags -> "待移除"
                "installed" !in flags && "pending" !in flags -> "未安装"
                !enabled -> "已停用"
                "pending" in flags -> "待更新"
                else -> "已启用"
            }
            val loaded = when {
                !check.ok -> "未知"
                "loaded" in flags -> "已加载"
                else -> "未检测到加载"
            }
            val note = if (regionsOnly) SfLocalModule.REGION_NOTE else if ("manager" in flags) "启停在下次重启后生效。" else "请通过系统模块管理器启停。"
            val canToggle = target == MountTarget.GLASS && check.ok && "loaded" in flags && "installed" in flags
            val active = "active" in flags
            val session = if (canToggle) {
                val stateText = if (active) "已开启" else "已关闭"
                "\n本次开机通道　$stateText\n手动启停仅变更本次开机的系统玻璃属性，重启后复位。"
            } else ""
            host.runOnUiThread {
                if (host.isFinishing || host.isDestroyed) return@runOnUiThread
                val dialog = MaterialAlertDialogBuilder(host)
                    .setTitle(R.string.mount_title)
                    .setMessage("${target.title}　$state\n当前进程　$loaded$session\n\n$note")
                    .setNegativeButton(android.R.string.cancel, null)
                if (canToggle && (active || !regionsOnly && enabled && "removing" !in flags)) {
                    dialog.setNeutralButton(if (active) "本次关闭" else "本次开启") { _, _ ->
                        val value = if (active) 0 else 1
                        SfGlassChannel.postIo {
                            val outcome = SfGlassChannel.runSu("""
                                ${target.loadedCheck} || exit 10
                                setprop debug.lg.glass $value && test "$(getprop debug.lg.glass)" = "$value"
                            """.trimIndent())
                            Lg.i(TAG, "session module=${target.module} gate=$value ok=${outcome.ok}")
                            if (outcome.ok) show(host, target)
                            else host.runOnUiThread {
                                android.widget.Toast.makeText(host, "通道状态变更未确认", android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
                if (available && (enabled || !regionsOnly)) {
                    dialog.setPositiveButton(if (enabled) R.string.mount_disable else R.string.mount_enable) { _, _ ->
                        val action = if (enabled) "disable" else "enable"
                        val expected = if (enabled) "-f" else "! -f"
                        SfGlassChannel.postIo {
                            val outcome = SfGlassChannel.runSu("$APD module $action ${target.module} && test $expected $dir/disable")
                            Lg.i(TAG, "module=${target.module} action=$action ok=${outcome.ok}")
                            if (outcome.ok) show(host, target)
                            else host.runOnUiThread {
                                android.widget.Toast.makeText(host, "状态变更未确认", android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
                dialog.show().also { DialogGlass.arm(it) }
            }
        }
    }
}
