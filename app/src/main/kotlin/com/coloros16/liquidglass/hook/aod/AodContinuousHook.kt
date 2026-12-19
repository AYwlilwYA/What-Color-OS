package com.coloros16.liquidglass.hook.aod

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.AodContinuousPolicy
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.reflect.Method

/**
 * 锁屏灭屏的连续息屏接管：把系统「亮屏 → 关屏 → 息屏」中间那段黑屏去掉。
 *
 * 系统在 `onDreamingStart` 只给 500ms 亮屏窗口，本机配置不支持面板直进息屏，
 * 窗口一过先关屏再点息屏，实测纯黑约 0.6s。这里把窗口延长到本模块的转场长度，
 * 在显示请求解除阻塞后进入息屏并跳过系统蒙层动画。
 * 舞台侧据此不再把 LOCK→AOD 让给系统，由本层自己出像素（见 `DozingEntryGate`）。
 */
object AodContinuousHook {

    private const val TAG = "LgAodContinuous"
    private const val CLASS_DISPLAY = "com.oplus.systemui.aod.display.AODDisplayUtil"
    private const val FIELD_MASK = "mAODMask"
    private const val METHOD_REQUEST_STATE = "requestScreenState"
    private const val METHOD_BLOCK = "setBlockRequestState"
    private const val REASON_REQUEST = "LgContinuousAod"

    /** C16 把黑幕搬进独立控制器类：初始化与收尾时机点都换了宿主，签名按 C16 dex 复核。 */
    private const val CLASS_MASK_HOST_16 = "com.oplus.systemui.aod.anim.OplusAODMaskAnimController"
    private const val FIELD_MASK_16 = "mAODMask"
    private const val METHOD_MASK_INIT_16 = "checkAodBlackLayoutBeforeAnim"
    private const val METHOD_MASK_OFF_16 = "hideAodBlackView"
    /** C16 所有「亮黑幕」入口的总闸：内部路径都经它把容器设成 VISIBLE。 */
    private const val METHOD_MASK_SHOW_16 = "showAodBlackLayout"

    /** 息屏请求提前量：赶在系统的转场客户端重置（会落到关屏）之前进入客户端列表。 */
    private const val DOZE_LEAD_MS = 120L

    /** 门控缓存：读键只在事件入口发生，按结论缓存，避免逐帧读。 */
    private const val GATE_TTL_MS = 1000L

    private var installed = false
    private var api: XposedInterface? = null
    private var main: Handler? = null
    private var gateAt = 0L
    private var gateOn = false
    private var requestScreenState: Method? = null
    private var isDreamingMethod: Method? = null
    private var dozeTask: Runnable? = null
    private var requestAfterMask = false

    /** 窗口钩子里拿到的显示状态机实例：C16 的黑幕宿主与它不同对象，解阻塞仍要回到它。 */
    @Volatile
    private var displayTarget: Any? = null

    /** 舞台侧问「本机是否由模块接管灭屏→息屏」：真则自己演这条边，假则照旧让位系统。 */
    fun active(): Boolean {
        if (!installed) return false
        val now = SystemClock.uptimeMillis()
        if (gateAt != 0L && now - gateAt < GATE_TTL_MS) return gateOn
        gateAt = now
        gateOn = try {
            val a = api
            if (a == null) {
                false
            } else {
                val p = Prefs.read(a)
                val global = p.getBoolean(Prefs.KEY_MASTER, false) &&
                    p.getBoolean(Prefs.KEY_ALIVE_AOD_HANDOFF, false)
                global && p.getBoolean(Prefs.KEY_ALIVE_AOD_SCREEN, Prefs.DEFAULT_ALIVE_AOD_SCREEN)
            }
        } catch (t: Throwable) {
            Lg.i(TAG, "continuous-gate-read ${t.javaClass.simpleName}")
            false
        }
        return gateOn
    }

    fun install(api: XposedInterface, classLoader: ClassLoader): Boolean {
        if (installed) return true
        this.api = api
        main = Handler(Looper.getMainLooper())
        val cls = runCatching { Class.forName(CLASS_DISPLAY, false, classLoader) }.getOrNull()
        if (cls == null) {
            Lg.i(TAG, "continuous-miss $CLASS_DISPLAY")
            return false
        }
        requestScreenState = runCatching {
            cls.getDeclaredMethod(
                METHOD_REQUEST_STATE,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java,
            ).apply { isAccessible = true }
        }.getOrNull()
        // 诊断用：息屏请求只有在 isDreaming() 为真时才会被系统接受（C16 实为静默 no-op）
        isDreamingMethod = runCatching { cls.getDeclaredMethod("isDreaming") }.getOrNull()
            ?: runCatching { cls.getMethod("isDreaming") }.getOrNull()
        var hooks = 0
        hooks += hookWindow(cls)
        var maskHost = "none"
        var maskHooks = hookMaskInit(cls) + hookOffMask(cls)
        if (maskHooks > 0) {
            maskHost = "display"
        } else {
            // C16 的 AODDisplayUtil 没有这两个方法，黑幕在独立控制器类里
            val maskCls = runCatching { Class.forName(CLASS_MASK_HOST_16, false, classLoader) }.getOrNull()
            if (maskCls != null) {
                maskHooks = hookMaskInit16(maskCls) + hookOffMask16(maskCls) + hookShowMask16(maskCls)
                if (maskHooks > 0) maskHost = "controller"
            }
        }
        hooks += maskHooks
        installed = hooks > 0
        Lg.i(
            TAG,
            "continuous-install hook=$hooks request=${requestScreenState != null} " +
                "mask=$maskHost installed=$installed",
        )
        return installed
    }

    /** 系统给过渡用的亮屏窗口：延长到转场长度，窗口末请求息屏而不是关屏。 */
    private fun hookWindow(cls: Class<*>): Int = try {
        val m = cls.getDeclaredMethod(
            "requestScreenStateWhileDreamingStart",
            Int::class.javaPrimitiveType,
            String::class.java,
            Boolean::class.javaPrimitiveType,
        )
        api!!.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
            val reason = chain.getArg(1) as? String
            val reshow = chain.getArg(2) as? Boolean ?: false
            val requested = chain.getArg(0) as? Int ?: 0
            if (!takesOver(reason, reshow)) return@intercept chain.proceed()
            val window = AodContinuousPolicy.windowMs(SystemSceneMotion.LOCK_TO_AOD_MS)
            if (!AodContinuousPolicy.windowFits(window)) return@intercept chain.proceed()
            Lg.i(TAG, "continuous-window reason=$reason requested=${requested}ms window=${window}ms")
            displayTarget = chain.getThisObject()
            if (!requestAfterMask) scheduleDoze(chain.getThisObject(), window - DOZE_LEAD_MS)
            chain.proceed(arrayOf<Any>(window.toInt(), reason ?: "", reshow))
        }
        1
    } catch (t: Throwable) {
        Lg.i(TAG, "continuous-window-miss ${t.javaClass.simpleName}")
        0
    }

    /** 工坊黑幕：接管时不让它初始化，黑幕与它带出的关屏请求都不再出现。 */
    private fun hookMaskInit(cls: Class<*>): Int = try {
        val m = cls.getDeclaredMethod("initViewBeforeDreaming")
        api!!.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
            if (!active()) return@intercept chain.proceed()
            Lg.i(TAG, "continuous-mask-skip init")
            null
        }
        1
    } catch (t: Throwable) {
        Lg.i(TAG, "continuous-maskinit-miss ${t.javaClass.simpleName}")
        0
    }

    /** 黑幕淡出：接管时直接跳过，顺手把可能残留的蒙层藏掉并解掉请求阻塞。 */
    private fun hookOffMask(cls: Class<*>): Int = try {
        val process = runCatching { cls.getMethod("getAODProcessType") }.getOrNull()
        val offPolicy = runCatching { cls.getMethod("isCurrentDozeWithOffPolicy") }.getOrNull()
        val context = runCatching { cls.getField("mContext").apply { isAccessible = true } }.getOrNull()
        val m = cls.getDeclaredMethod("offForAOD")
        api!!.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
            if (!active()) return@intercept chain.proceed()
            hideMask(cls, chain.getThisObject())
            unblockRequests(chain.getThisObject())
            val owner = chain.getThisObject()
            runCatching {
                val type = process?.invoke(owner) as? Int ?: return@runCatching
                if (type != 0 && type != 1) return@runCatching
                val directOff = offPolicy?.invoke(owner) == true
                val ctx = context?.get(owner) as? android.content.Context ?: return@runCatching
                val enabled = android.provider.Settings.Secure.getInt(ctx.contentResolver, "Setting_AodEnable", 0) == 1
                val visible = AodStageHook.displayVisibleNow()
                val dreaming = isDreamingMethod?.invoke(owner) == true
                val timeout = AodContinuousPolicy.recoverTimeout(type, directOff, dreaming, enabled, visible)
                if (timeout || AodContinuousPolicy.afterNormalMask(type, dreaming, enabled, visible)) {
                    scheduleDoze(owner, 0L, mountAod = true)
                }
                Lg.i(TAG, "continuous-unblocked type=$type directOff=$directOff dreaming=$dreaming enabled=$enabled visible=$visible")
            }.onFailure { Lg.w(TAG, "continuous-unblocked failed ${it.javaClass.simpleName}") }
            Lg.i(TAG, "continuous-mask-skip offForAOD")
            null
        }
        requestAfterMask = process != null && context != null && isDreamingMethod != null
        1
    } catch (t: Throwable) {
        Lg.i(TAG, "continuous-offmask-miss ${t.javaClass.simpleName}")
        0
    }

    /**
     * C16 黑幕初始化：系统照常建视图（别处会按非空字段解引用），建完立刻藏掉。
     */
    private fun hookMaskInit16(cls: Class<*>): Int = try {
        val m = cls.getDeclaredMethod(METHOD_MASK_INIT_16)
        api!!.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
            val result = chain.proceed()
            if (active()) {
                hideMask16(chain.getThisObject())
                Lg.i(TAG, "continuous-mask-skip init16")
            }
            result
        }
        1
    } catch (t: Throwable) {
        Lg.i(TAG, "continuous-maskinit16-miss ${t.javaClass.simpleName}")
        0
    }

    /**
     * C16 黑幕收尾：先藏幕并解掉请求阻塞，再让系统走完自己的收尾（它只做隐藏，不请求显示状态）。
     */
    private fun hookOffMask16(cls: Class<*>): Int = try {
        val m = cls.getDeclaredMethod(METHOD_MASK_OFF_16, String::class.java)
        api!!.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
            if (!active()) return@intercept chain.proceed()
            hideMask16(chain.getThisObject())
            unblockRequests(null)
            Lg.i(TAG, "continuous-mask-skip off16")
            chain.proceed()
        }
        1
    } catch (t: Throwable) {
        Lg.i(TAG, "continuous-offmask16-miss ${t.javaClass.simpleName}")
        0
    }

    /**
     * C16 亮幕总闸：接管时照常取到容器（别处会存下返回值），取完立刻让容器 GONE。
     *
     * 只藏 [FIELD_MASK_16] 那颗子视图不够——`initMaskView` / `showAodMask` /
     * `setAodMaskVisibleWhileNotInDuration` 都会把容器重新设成 VISIBLE 再点亮子视图，
     * 屏上就是一整块纯黑盖住本层息屏。容器关掉后，子视图再设 VISIBLE 也无效；
     * 系统自己的 `iSAodBlackLayoutShow` 已置真，后续 show 调用会直接短路，不会再翻上来。
     */
    private fun hookShowMask16(cls: Class<*>): Int = try {
        val m = cls.getDeclaredMethod(METHOD_MASK_SHOW_16)
        api!!.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
            val layout = chain.proceed()
            if (active()) {
                hideMask16(chain.getThisObject())
                (layout as? View)?.visibility = View.GONE
                Lg.i(TAG, "continuous-mask-skip show16")
            }
            layout
        }
        1
    } catch (t: Throwable) {
        Lg.i(TAG, "continuous-maskshow16-miss ${t.javaClass.simpleName}")
        0
    }

    private fun hideMask(cls: Class<*>, target: Any) {
        val view = runCatching {
            cls.getDeclaredField(FIELD_MASK).apply { isAccessible = true }.get(target)
        }.getOrNull() as? View ?: return
        runCatching {
            view.alpha = 0f
            view.visibility = View.GONE
        }
    }

    private fun hideMask16(controller: Any) {
        val view = runCatching {
            controller.javaClass.getDeclaredField(FIELD_MASK_16)
                .apply { isAccessible = true }
                .get(controller)
        }.getOrNull() as? View ?: return
        runCatching {
            view.alpha = 0f
            view.visibility = View.GONE
        }
    }

    /** 解掉系统的请求阻塞：延长的窗口里不能让状态机停在阻塞态。 */
    private fun unblockRequests(target: Any?) {
        val t = target ?: displayTarget ?: return
        runCatching {
            t.javaClass.getMethod(METHOD_BLOCK, Boolean::class.javaPrimitiveType).invoke(t, false)
        }
    }

    // 只保留本次熄屏的显示请求。
    private fun scheduleDoze(target: Any, delayMs: Long, mountAod: Boolean = false) {
        val h = main ?: return
        dozeTask?.let { h.removeCallbacks(it) }
        val task = Runnable {
            dozeTask = null
            if (!active()) return@Runnable
            if (runCatching { isDreamingMethod?.invoke(target) == false }.getOrDefault(false)) return@Runnable
            val m = requestScreenState ?: return@Runnable
            if (mountAod) runCatching { AodStageHook.adoptDozeStage() }
                .onFailure { Lg.w(TAG, "continuous-doze stage failed ${it.javaClass.simpleName}") }
            val ok = runCatching {
                m.invoke(
                    target,
                    AodContinuousPolicy.stateAtWindowEnd(),
                    AodContinuousPolicy.DOZE_HOLD_MS,
                    REASON_REQUEST,
                )
            }.isSuccess
            val dreaming = runCatching {
                isDreamingMethod?.invoke(target) as? Boolean
            }.getOrNull()
            Lg.i(
                TAG,
                "continuous-doze state=${AodContinuousPolicy.stateAtWindowEnd()} " +
                    "hold=${AodContinuousPolicy.DOZE_HOLD_MS}ms ok=$ok dreaming=$dreaming",
            )
        }
        dozeTask = task
        h.postDelayed(task, delayMs.coerceAtLeast(0L))
    }

    private fun takesOver(reason: String?, reshow: Boolean): Boolean =
        AodContinuousPolicy.takesOver(
            continuous = active(),
            reshow = reshow,
            reason = reason,
        )
}
