package com.coloros16.liquidglass.hook.aod.v2

import android.os.SystemClock
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.hook.aod.AodStageHook
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface

/**
 * 薄信号层：只收离散边沿与安全状态，不读系统逐帧进度。
 *
 * 旧链路与 V2 共用同一批宿主回调；本件按开关把事件转给 V2，返回 true 表示已接管，
 * 调用方据此跳过旧链路。开关关闭时恒返回 false，旧链路原样工作。
 */
object TransitionSignalBus {

    private const val TAG = "LgStageV2"
    private const val GATE_TTL_MS = 500L

    @Volatile private var api: XposedInterface? = null
    @Volatile private var gate = false
    @Volatile private var gateAt = 0L

    fun install(api: XposedInterface) {
        this.api = api
        Lg.i(TAG, "v2-bus install gate=${gateOpen()}")
    }

    /** master ∧ 息屏衔接 ∧ V2 开关；TTL 惰性读，读失败保持上次值。 */
    fun gateOpen(): Boolean {
        val a = api ?: return false
        val now = SystemClock.uptimeMillis()
        if (gateAt != 0L && now - gateAt < GATE_TTL_MS) return gate
        gateAt = now
        val prev = gate
        gate = try {
            val p = Prefs.read(a)
            p.getBoolean(Prefs.KEY_MASTER, false) &&
                p.getBoolean(Prefs.KEY_ALIVE_AOD_HANDOFF, false) &&
                p.getBoolean(Prefs.KEY_ALIVE_AOD_STAGE_V2, Prefs.DEFAULT_ALIVE_AOD_STAGE_V2)
        } catch (t: Throwable) {
            prev
        }
        if (prev != gate) Lg.i(TAG, "v2-gate $prev -> $gate")
        return gate
    }

    /** 边沿分发；返回 true = V2 已接管，调用方不得再走旧链路。 */
    fun dispatch(edge: TransitionEdge?, source: String): Boolean {
        if (!gateOpen()) return false
        return AodStageV2Controller.onEdge(edge, source)
    }

    /** 幕布是否正在显示；静态链用它避开与幕布重复绘制同一个照片世界。 */
    fun curtainShowing(): Boolean = AodStageV2Controller.isCurtainShowing()

    fun onScreen(on: Boolean) {
        if (!gateOpen()) return
        AodStageV2Controller.onScreen(on)
    }

    /**
     * 安全输入显隐：旧链路同样消费（解锁界面让出自绘钟/小组件并压暗背景），
     * V2 开门时再额外收幕布。
     */
    fun onBouncer(visible: Boolean) {
        AodStageHook.onBouncerChanged(visible)
        if (!gateOpen()) return
        AodStageV2Controller.onBouncer(visible)
    }
}
