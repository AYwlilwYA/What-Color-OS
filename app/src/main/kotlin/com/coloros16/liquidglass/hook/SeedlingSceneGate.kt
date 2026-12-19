package com.coloros16.liquidglass.hook

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.coloros16.liquidglass.engine.SeedlingDisplayRules
import com.coloros16.liquidglass.engine.SeedlingDemoCards
import com.coloros16.liquidglass.engine.SeedlingKindPolicy
import com.coloros16.liquidglass.engine.SeedlingSceneState
import com.coloros16.liquidglass.engine.SeedlingSleepGate
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.log.Lg

/**
 * 接管岛场景门控：锁屏/息屏/横屏/下拉场景探针（事件驱动广播 + 既有状态读取，零轮询）
 * → SeedlingKindPolicy.shouldShow 求值 → 窗口显隐。显示规则此前零消费，本件接成真。
 */
object SeedlingSceneGate {

    private const val TAG = "LiquidGlass"

    @Volatile
    var onVisibilityChanged: ((Boolean) -> Unit)? = null

    @Volatile
    private var installed = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private var receiver: android.content.BroadcastReceiver? = null
    private var receiverContext: Context? = null

    @Volatile
    private var screenOn = true

    @Volatile
    private var waitingForDisplay = false

    @Volatile
    private var lastVisible = true

    fun install(ctx: Context) {
        if (installed) return
        try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            screenOn = pm?.isInteractive ?: true
            val r = object : android.content.BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: android.content.Intent?) {
                    when (intent?.action) {
                        android.content.Intent.ACTION_SCREEN_ON -> {
                            screenOn = true
                            waitingForDisplay = false
                            reevaluate()
                        }
                        android.content.Intent.ACTION_SCREEN_OFF -> {
                            screenOn = false
                            waitingForDisplay = false
                            reevaluate()
                        }
                        android.content.Intent.ACTION_USER_PRESENT -> {
                            waitingForDisplay = false
                            reevaluate()
                        }
                        android.content.Intent.ACTION_CONFIGURATION_CHANGED -> reevaluate()
                    }
                }
            }
            val filter = android.content.IntentFilter().apply {
                addAction(android.content.Intent.ACTION_SCREEN_ON)
                addAction(android.content.Intent.ACTION_SCREEN_OFF)
                addAction(android.content.Intent.ACTION_USER_PRESENT)
                addAction(android.content.Intent.ACTION_CONFIGURATION_CHANGED)
            }
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(r, filter, Context.RECEIVER_EXPORTED)
            } else {
                ctx.registerReceiver(r, filter)
            }
            receiverContext = ctx
            receiver = r
            installed = true
            lastVisible = computeVisible()
            Lg.i(TAG, "seedling-scene: gate installed (screen/user-present/config events)")
        } catch (t: Throwable) {
            Lg.w(TAG, "seedling-scene: install skipped (${t.message})")
        }
    }

    /** 当前场景是否允许岛显示（事件驱动状态快照，同步可读；不做即时重算）。 */
    fun visibleNow(): Boolean = lastVisible

    // 收到息屏起始边立即撤窗，取消时以电源和锁屏状态为准
    fun onAodEdge(edge: TransitionEdge?) {
        if (!installed) return
        if (Looper.myLooper() != mainHandler.looper) {
            mainHandler.post { onAodEdge(edge) }
            return
        }
        if (!screenOn) return
        try {
            val ctx = receiverContext ?: return
            val next = SeedlingSleepGate.waitForDisplay(
                waitingForDisplay, edge,
                interactive = waitingForDisplay && ctx.getSystemService(android.os.PowerManager::class.java)?.isInteractive == true,
                locked = waitingForDisplay && edge == null &&
                    ctx.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked != false,
            )
            if (next == waitingForDisplay) return
            waitingForDisplay = next
            Lg.i(TAG, "seedling-scene: edge=$edge waitingForDisplay=$next")
            reevaluate()
        } catch (t: Throwable) {
            Lg.w(TAG, "seedling-scene: edge=$edge failed ${t.javaClass.simpleName}")
        }
    }

    fun allowAttach(): Boolean {
        val visible = computeVisible()
        val wasVisible = lastVisible
        lastVisible = visible
        if (wasVisible && !visible) onVisibilityChanged?.invoke(false)
        return visible
    }

    /** 场景变化重算（下拉面板展开等外部事件也可调）。 */
    fun reevaluate() {
        if (Looper.myLooper() != mainHandler.looper) {
            mainHandler.post { reevaluate() }
            return
        }
        if (!installed) return
        val visible = computeVisible()
        if (visible != lastVisible) {
            lastVisible = visible
            Lg.i(TAG, "seedling-scene: visible=$visible screenOn=$screenOn")
            onVisibilityChanged?.invoke(visible)
        }
    }

    private fun computeVisible(): Boolean {
        if (!screenOn || waitingForDisplay) return false
        val ctx = BlurDrawHook.resolveSystemUiContext() ?: Lg.processContext()
        val landscape = ctx?.resources?.configuration?.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val keyguard = BlurDrawHook.isKeyguardLockedForIsland()
        val scene = SeedlingSceneState(
            onLockscreen = keyguard && screenOn,
            onAod = !screenOn,
            landscape = landscape,
            shadeExpanded = BlurDrawHook.isPanelExpanded(),
        )
        val act = SeedlingIslandWindow.activity
        val kind = act?.kind ?: com.coloros16.liquidglass.engine.SeedlingKind.UNKNOWN
        return SeedlingKindPolicy.shouldShow(
            kind,
            SeedlingTakeoverHook.kindSwitches(),
            SeedlingDisplayRules(hideOnShade = false),
            scene,
            masterEnabled = SeedlingTakeoverHook.takeoverEnabled(),
            demo = act != null && SeedlingDemoCards.owns(act.id),
        )
    }

    fun shutdown() {
        try {
            receiver?.let { receiverContext?.unregisterReceiver(it) }
        } catch (_: Throwable) {
        }
        receiver = null
        receiverContext = null
        onVisibilityChanged = null
        installed = false
        waitingForDisplay = false
        lastVisible = true
    }
}
