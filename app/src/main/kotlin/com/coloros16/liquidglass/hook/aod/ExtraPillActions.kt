package com.coloros16.liquidglass.hook.aod

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.os.SystemClock
import android.provider.MediaStore
import com.coloros16.liquidglass.engine.edit.PillType
import com.coloros16.liquidglass.log.Lg
import java.util.concurrent.ConcurrentHashMap

/**
 * 自绘大丸的点击落点：手电筒走 CameraManager，其余按已知包名拉起，缺应用记日志。
 *
 * 系统两个槽的内容由系统自己处理；本件只服务第 3 个起的自绘槽。
 */
object ExtraPillActions {

    private const val TAG = "LgPillAction"
    private const val THROTTLE_MS = 2000L

    private val throttleAt = ConcurrentHashMap<String, Long>()

    /** 每类内容的应用候选，按机型差异从前往后试。 */
    private val packages: Map<PillType, List<String>> = mapOf(
        PillType.CAMERA to listOf(
            "com.oplus.camera", "com.oppo.camera", "com.oneplus.camera",
        ),
        PillType.RECORDER to listOf(
            "com.coloros.soundrecorder", "com.oplus.soundrecorder",
            "com.coloros.recorder", "com.android.soundrecorder",
        ),
        PillType.CALCULATOR to listOf(
            "com.coloros.calculator", "com.android.calculator2",
        ),
        PillType.SCAN to listOf(
            "com.coloros.ocrscanner", "com.oplus.ocrscanner", "com.coloros.scan",
        ),
        PillType.PAY to listOf(
            "com.oplus.securepay", "com.oplus.pay", "com.finshell.wallet",
        ),
    )

    @Volatile private var torchId: String? = null

    @Volatile private var torchOn = false

    fun perform(context: Context, typeId: String) {
        val type = PillType.from(typeId) ?: return
        val ok = when (type) {
            PillType.NONE -> false
            PillType.FLASHLIGHT -> toggleTorch(context)
            PillType.DIAL -> start(context, Intent(Intent.ACTION_DIAL))
            PillType.CAMERA ->
                launchAny(context, type) ||
                    start(context, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            PillType.SCAN ->
                startAction(context, "coloros.intent.action.SCANNER_MAIN_PAGE", "com.coloros.ocrscanner") ||
                    launchAny(context, type)
            PillType.PAY ->
                startAction(context, "oplus.intent.action.SECURE_PAY", "com.coloros.securepay") ||
                    startAction(context, "oppo.intent.action.SECURE_PAY", "com.coloros.securepay") ||
                    launchAny(context, type)
            else -> launchAny(context, type)
        }
        if (ok) {
            Lg.i(TAG, "pill-action type=$typeId")
        } else {
            logThrottled("pill-action-miss-$typeId", "无可用落点 type=$typeId")
        }
    }

    /** 无启动图标的系统应用按约定 action 拉起（扫一扫/收付款都没有 LAUNCHER 入口）。 */
    private fun startAction(context: Context, action: String, pkg: String): Boolean {
        val intent = Intent(action).setPackage(pkg)
        return start(context, intent)
    }

    private fun launchAny(context: Context, type: PillType): Boolean {
        for (pkg in packages[type].orEmpty()) {
            val intent = runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }
                .getOrNull() ?: continue
            if (start(context, intent)) return true
        }
        return false
    }

    private fun start(context: Context, intent: Intent): Boolean = runCatching {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrElse { error ->
        logThrottled(
            "pill-action-fail-${intent.action ?: intent.component}",
            "启动失败 ${error.javaClass.simpleName}: ${error.message}",
        )
        false
    }

    /** 手电筒开关：SystemUI 已持有 CAMERA 权限，取首个摄像头做 torch。 */
    private fun toggleTorch(context: Context): Boolean {
        val manager = runCatching { context.getSystemService(CameraManager::class.java) }.getOrNull()
            ?: return false
        val id = torchId ?: runCatching { manager.cameraIdList.firstOrNull() }.getOrNull() ?: return false
        torchId = id
        val want = !torchOn
        val ok = runCatching { manager.setTorchMode(id, want) }.isSuccess
        if (ok) torchOn = want
        return ok
    }

    private fun logThrottled(key: String, msg: String) {
        val now = SystemClock.uptimeMillis()
        val prev = throttleAt[key]
        if (prev != null && now - prev < THROTTLE_MS) return
        throttleAt[key] = now
        if (throttleAt.size > 32) throttleAt.clear()
        Lg.i(TAG, "$key: $msg")
    }
}
