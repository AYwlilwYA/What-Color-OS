package com.coloros16.liquidglass.ui

import android.app.Activity
import android.graphics.Path
import android.graphics.RectF
import com.coloros16.liquidglass.sf.SfRegionMask
import android.os.Handler
import android.os.Looper
import com.coloros16.liquidglass.R
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.sf.SfGlassChannel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/**
 * SF 通道的设置页入口：测试框直调 SF 下发 + 系统模块两路获取。
 * 消费端探测/declare 下发/su 执行走 [SfGlassChannel]；模块打包走 [SfModulePacker]。
 */
object SfModuleInstaller {
    private const val TAG = "SfModuleInstaller"
    private const val INSTALL_TIMEOUT_MS = 60_000L

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "sf-installer-io").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var hostRef: WeakReference<Activity>? = null

    /** 注入宿主 Activity（打包要读 assets、写下载目录，都需要 Context）。 */
    fun attach(activity: Activity) {
        hostRef = WeakReference(activity)
    }

    /** root 直接安装：本机打包模块 zip → APK 端解出模块树 → root 复制进模块目录（不依赖任何管理器命令）。 */
    fun rootInstall(onDone: (String) -> Unit) {
        io.execute {
            val msg = performRootInstall()
            main.post { onDone(msg) }
        }
    }

    /** 获取模块文件到下载目录：打包出唯一一个模块 zip 落 Download。 */
    fun exportToDownloads(onDone: (String) -> Unit) {
        io.execute {
            val msg = performExport()
            main.post { onDone(msg) }
        }
    }

    private fun host(): Activity? =
        hostRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

    private fun performRootInstall(): String {
        val host = host()
        if (host == null) {
            Lg.w(TAG, "root install skipped: host activity gone")
            return "安装失败：设置页未就绪，请重新打开设置页再试"
        }
        val stageDir = java.io.File(host.cacheDir, "lg_sf_stage")
        val pack = SfModulePacker.pack(host, stageDir)
        if (!pack.ok) {
            Lg.w(TAG, "root install aborted: ${pack.message}")
            return pack.message
        }
        val script = "sh '${stageDir.absolutePath}/install.sh'"
        val run = SfGlassChannel.runSu(script, timeoutMs = INSTALL_TIMEOUT_MS)
        Lg.i(TAG, "direct copy install ok=${run.ok} out=${run.out.trim().take(400)} err=${run.err}")
        val installed = run.out.contains("INSTALLED")
        return when {
            run.ok && installed ->
                "已直接复制模块到 /data/adb/modules/lg_sf_channel（Magisk/APatch/KernelSU 通用，不依赖任何管理器命令），重启手机后生效"
            run.out.contains("SRC_BAD") || run.out.contains("SELF_COPY") ->
                "安装失败：模块树不完整或在原地执行，请提供日志排查"
            run.out.contains("NOT_COLOROS") ->
                "安装失败：非 ColorOS 设备，不支持"
            run.out.contains("RM_FAIL") || run.out.contains("MKDIR_FAIL") ->
                "安装失败：模块目录准备被拒（${run.err ?: run.out.trim().take(200)}）"
            run.out.contains("COPY_FAIL") ->
                "安装失败：复制模块文件被拒（${run.err ?: run.out.trim().take(200)}）"
            run.ok -> "复制完成但 module.prop 未生成，请提供日志排查"
            else -> "安装失败：${run.err ?: run.out.trim().take(200).ifBlank { "(无输出)" }}"
        }
    }

    private fun performExport(): String {
        val host = host()
        if (host == null) {
            Lg.w(TAG, "export skipped: host activity gone")
            return "导出失败：设置页未就绪，请重新打开设置页再试"
        }
        val pack = SfModulePacker.pack(host)
        if (!pack.ok) {
            Lg.w(TAG, "export aborted: ${pack.message}")
            return pack.message
        }
        Lg.i(TAG, "export ok ${pack.path} size=${pack.sizeBytes} symbols=${pack.symbolCount}")
        val kb = pack.sizeBytes / 1024
        return "已生成模块安装包到下载目录：${pack.name}（$kb KB），用你的模块管理器（Magisk/APatch/KernelSU 均可）刷入即可安装。"
    }
}

/** SF 玻璃测试框：直调 SF 渲染下发一帧测试几何，回执经 onDone 返回（文案提示随框弹出）。 */
object SfGlassTest {
    private const val TAG = "SfGlassTest"

    /** 宿主 Activity 弱引用（弹框需要 Activity 上下文）。 */
    @Volatile
    private var hostRef: WeakReference<Activity>? = null

    private val main = Handler(Looper.getMainLooper())

    /** 由设置页注入宿主 Activity（绑定时调用，重复调用只更新引用）。 */
    fun attach(activity: Activity) {
        hostRef = WeakReference(activity)
    }

    /** 下发测试玻璃框（屏幕中央 70%×30%），探测与下发结果回执 onDone 并随提示框显示。 */
    fun show(onDone: (String) -> Unit) {
        val host = hostRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
        if (host == null) {
            onDone("下发失败：没有可用的设置页（宿主 Activity 未注入）")
            return
        }
        val shapes = arrayOf("圆角矩形", "非对称凹口", "镂空", "分离双岛")
        MaterialAlertDialogBuilder(host)
            .setTitle("测试系统玻璃轮廓")
            .setItems(shapes) { _, index -> showShape(host, index, shapes[index], onDone) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showShape(host: Activity, index: Int, name: String, onDone: (String) -> Unit) {
        val dm = host.resources.displayMetrics
        val scale = if (index == 3) minOf(1f, 380f / (dm.heightPixels * 0.3f)) else 1f
        val w = dm.widthPixels * 0.7f * scale
        val h = dm.heightPixels * 0.3f * scale
        val l = (dm.widthPixels - w) / 2f
        val t = (dm.heightPixels - h) / 2f
        val corner = minOf(w, h) / 4f
        val bounds = RectF(0f, 0f, w, h)
        val shape = Path().apply {
            when (index) {
                1 -> {
                    moveTo(0f, 0f)
                    lineTo(w * 0.35f, 0f)
                    lineTo(w * 0.35f, h * 0.4f)
                    lineTo(w, h * 0.4f)
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                2 -> {
                    fillType = Path.FillType.EVEN_ODD
                    addRect(bounds, Path.Direction.CW)
                    addCircle(w / 2f, h / 2f, corner, Path.Direction.CW)
                }
                3 -> {
                    addOval(0f, 0f, w * 0.45f, h, Path.Direction.CW)
                    addOval(w * 0.55f, 0f, w, h, Path.Direction.CW)
                }
            }
        }
        val mask = if (index == 0) null else SfRegionMask.snapshot(shape, bounds, w, h)
        // origin 在主线程取好，后台线程只做直调
        val decor = host.window.decorView
        val loc = intArrayOf(0, 0)
        decor.getLocationOnScreen(loc)
        val originX = loc[0].toFloat()
        val originY = loc[1].toFloat()
        SfGlassChannel.postIo {
            val r = SfGlassChannel.sendFrameSync(decor, l, t, w, h, corner, originX, originY, mask)
            val msg = if (r.ok) {
                "已提交「$name」${r.out}（${w.toInt()}x${h.toInt()} 居中）。请检查轮廓外和孔内是否保持原样。系统引擎是否绘制仍需核对。"
            } else {
                "下发失败：${r.err}"
            }
            Lg.i(TAG, "test frame: $msg")
            main.post {
                try {
                    if (host.isFinishing || host.isDestroyed) {
                        SfGlassChannel.clearTestFrame(decor)
                        return@post
                    }
                    val boxText = host.getString(R.string.settings_sf_test_box)
                    MaterialAlertDialogBuilder(host)
                        .setOnDismissListener { SfGlassChannel.clearTestFrame(decor) }
                        .setMessage("$boxText\n$msg")
                        .setPositiveButton(android.R.string.ok, null)
                        .show().window?.setGravity(android.view.Gravity.BOTTOM)
                } catch (t: Throwable) {
                    SfGlassChannel.clearTestFrame(decor)
                    Lg.w(TAG, "show test box failed ${t.javaClass.simpleName}", t)
                }
                onDone(msg)
            }
        }
    }
}
