package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodStaticSurfacePolicy
import com.coloros16.liquidglass.engine.LazyMountPolicy
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 锁屏面惰性挂载：只有不含息屏的边才另找舞台。
 *
 * 含 AOD 的边由息屏根承载；锁屏↔桌面两条边在息屏根摘掉后没有舞台，
 * 必须挂到窗口根，否则效果一个都不跑。
 */
class LazyMountPolicyTest {

    @Test
    fun lockHomeEdgesNeedLockStage() {
        assertTrue(LazyMountPolicy.needsLockStage(TransitionEdge.LOCK_TO_HOME))
        assertTrue(LazyMountPolicy.needsLockStage(TransitionEdge.HOME_TO_LOCK))
    }

    @Test
    fun aodEdgesDoNotNeedLockStage() {
        assertFalse(LazyMountPolicy.needsLockStage(TransitionEdge.AOD_TO_LOCK))
        assertFalse(LazyMountPolicy.needsLockStage(TransitionEdge.LOCK_TO_AOD))
        assertFalse(LazyMountPolicy.needsLockStage(TransitionEdge.AOD_TO_HOME))
        assertFalse(LazyMountPolicy.needsLockStage(TransitionEdge.HOME_TO_AOD))
    }

    @Test
    fun noEdgeDoesNothing() {
        assertFalse(LazyMountPolicy.needsLockStage(null))
        assertFalse(LazyMountPolicy.needsAodPreMount(null))
    }

    @Test
    fun aodEntryEdgesPreMountOnWindowRoot() {
        assertTrue(LazyMountPolicy.needsAodPreMount(TransitionEdge.HOME_TO_AOD))
        assertTrue(LazyMountPolicy.needsAodPreMount(TransitionEdge.LOCK_TO_AOD))
        assertFalse("离开息屏的边由息屏层承载，不预挂", LazyMountPolicy.needsAodPreMount(TransitionEdge.AOD_TO_LOCK))
        assertFalse(LazyMountPolicy.needsAodPreMount(TransitionEdge.AOD_TO_HOME))
        assertFalse(LazyMountPolicy.needsAodPreMount(TransitionEdge.LOCK_TO_HOME))
        assertFalse(LazyMountPolicy.needsAodPreMount(TransitionEdge.HOME_TO_LOCK))
        assertFalse("预挂只服务入息屏边，不能并进锁屏面策略", LazyMountPolicy.needsLockStage(TransitionEdge.LOCK_TO_AOD))
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        assertTrue("挂载入口要认入息屏预挂策略", hook.contains("LazyMountPolicy.needsAodPreMount(edge)"))
        assertTrue("预挂要过息屏显示门控（息屏面关掉时不许画入场）",
            hook.contains("refreshGate() && screenShow && displayAllowsAod()"))
        assertTrue("已有息屏层就不重复预挂", hook.contains("it.isAttachedToWindow && it.surface == SceneState.AOD"))
    }

    @Test
    fun mountPathIsSingleFlightAndChecksAttachment() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        assertTrue("同一条边只试一次", hook.contains("if (lazyMountEdge == edge) return"))
        assertTrue("挂前必须验根已上屏", hook.contains("if (!root.isAttachedToWindow)"))
        assertTrue("挂载要跳过「优先找息屏根」（否则会挂到隐藏的息屏根里）", hook.contains("forceStage = root"))
        assertTrue("锁屏层压在锁屏内容根之下（密码盘容器更靠后，仍在层之上）",
            mountPointBody(hook)?.contains("lockMountPoint(stage)") == true)
        assertTrue("锁屏内容根必须解析 panel pager", hook.contains("stage-mount-nopager-lock"))
        assertTrue(
            "边结束要清单飞记录",
            Regex("if \\(edge == null\\) \\{?\\s*lazyMountEdge = null").containsMatchIn(hook),
        )
        assertTrue("挂载日志要带 action=add|reuse（窗口重建重挂合法，不能按条数判重复）",
            hook.contains("action=\$action"))
        assertTrue("挂载日志要带实例身份（窗口根重建后类名不变，只有 hid 能区分重挂与重复 add）",
            hook.contains("hid=\${System.identityHashCode(root)}"))
        assertTrue("挂载日志要带宿主尺寸（hid 复用后尺寸变化说明是重建）",
            hook.contains("size=\${root.width}x\${root.height}"))
        assertTrue("forceStage 必须 try/finally 还原（onAttach 抛异常后残留会把后续 attach 也强制到旧根）",
            Regex("finally \\{\\s*forceStage = null").containsMatchIn(hook))
        assertTrue("没挂成层不许打 stage-lazy-mount（否则判分器把 stage=null 判成挂错舞台）",
            hook.contains("stage-lazy-nomount"))
        assertTrue("挂载异常必须就地吞掉（抛出去会连带丢掉这条边的播放）",
            hook.contains("stage-lazy-err"))
    }

    @Test
    fun existingButHiddenLayerMustNotBlockMount() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        assertTrue("只有「在位」不算可用，必须看在位且 isShown（息屏根 GONE 时层画不出来）",
            hook.contains("it.isAttachedToWindow && it.isShown"))
        assertTrue("已挂层是否挡住挂载要按可见的非息屏层判，不能按 anyLayer 判",
            hook.contains("it.surface != SceneState.AOD"))
    }

    @Test
    fun lockEdgesPreferVisibleNonAodLayer() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        assertTrue("按边挑层：含息屏的边优先息屏面",
            hook.contains("live.firstOrNull { it.surface == SceneState.AOD }"))
        assertTrue("锁屏↔桌面优先非息屏面",
            hook.contains("live.firstOrNull { it.surface != SceneState.AOD }"))
        val kg = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/KeyguardEdgeHook.kt").readText()
        assertTrue("锁屏边沿先补挂舞台，再挑层", kg.contains("AodStageHook.prepareLockStage(edge)"))
        assertTrue("锁屏边沿不能再拿 anyLayer（可能拿到隐藏息屏根里的层）",
            kg.contains("AodStageHook.layerForEdge(edge)"))
        assertTrue("三条边入口（系统边/内部补播/锁屏边沿）都要先补挂舞台",
            Regex("prepareLockStage\\(edge\\)").findAll(hook + kg).count() >= 3)
    }

    /**
     * ★唤醒路径的 AOD→锁屏：系统先隐藏息屏根、随后仍跑完整进度。
     *
     * 真机实测：桥写了一轮 30 条 `stage-pump-write edge=AOD_TO_LOCK t=0.05…1.000`，
     * 而 `stage-aod-hidden` 在进度开始前 55ms 就把层撤了 ⇒ 该边零帧。
     * 目标是锁屏，窗口根就是合法舞台，撤层那刻必须接管。
     */
    @Test
    fun aodToLockHandsOverToLockStageOnExit() {
        assertTrue(LazyMountPolicy.continuesOnLockStage(TransitionEdge.AOD_TO_LOCK))
        assertFalse(LazyMountPolicy.continuesOnLockStage(TransitionEdge.AOD_TO_HOME))
        assertFalse(LazyMountPolicy.continuesOnLockStage(TransitionEdge.LOCK_TO_AOD))
        assertFalse(LazyMountPolicy.continuesOnLockStage(TransitionEdge.HOME_TO_AOD))
        assertFalse(LazyMountPolicy.continuesOnLockStage(null))
        assertFalse(
            "起播时不得挂锁屏面（息屏层还在，会双画），只允许撤层那刻接管",
            LazyMountPolicy.needsLockStage(TransitionEdge.AOD_TO_LOCK),
        )
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val at = hook.indexOf("if (pumpSurface == SceneState.AOD && !aodRootVisible(layer))")
        assertTrue("撤层分支必须存在", at > 0)
        val block = hook.substring(at, hook.indexOf("return false", at))
        assertTrue("撤层前必须按策略接管锁屏面", block.contains("continuesOnLockStage(exitEdge)"))
        assertTrue("接管实现在撤层分支内调用", block.contains("mountLockStageForAodExit(exitEdge!!)"))
        assertTrue("撤层日志要带 handover 结果（否则分不清是没接管还是接管失败）",
            block.contains("handover=\$handover"))
        val fn = hook.substring(hook.indexOf("private fun mountLockStageForAodExit"))
        assertTrue("同一条边只接管一次", fn.contains("if (aodExitMountEdge == edge) return false"))
        assertTrue("换边要清接管账本（否则第二次唤醒永不接管）",
            hook.contains("if (aodExitMountEdge != null && aodExitMountEdge != edge) aodExitMountEdge = null"))
        assertTrue("没挂成层不许打接管成功日志", fn.contains("stage-aod-exit-nomount"))
        assertTrue("接管异常必须就地吞掉", fn.contains("stage-aod-exit-err"))
        assertTrue("forceStage 必须 try/finally 还原", Regex("finally \\{\\s*forceStage = null").containsMatchIn(fn))
    }

    /**
     * 换宿主后到新边起播之间的窗口：层必须继续按息屏面出像素。
     *
     * 这期间系统锁屏内容透明度仍是 0，撤层会整屏空；就地按锁屏面收尾则先闪一帧锁屏静止态。
     */
    @Test
    fun aodToLockHoldKeepsDrawingUntilNewEdge() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val layer = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt").readText()
        assertTrue("层要记录换宿主期的绘制面", layer.contains("var heldSurface: SceneState? = null"))
        assertTrue("撤层清理要连持握面一起清", layer.contains("heldSurface = null"))
        val st = funBody(hook, "staticState")
        assertTrue("绘制面优先取持握面", st.contains("AodStaticSurfacePolicy.resolve(") && st.contains("layer.heldSurface,"))
        val host = funBody(hook, "hostSurface")
        assertTrue("宿主面只按登记的舞台判", host.contains("layerStage[layer]"))
        assertTrue("按面取编辑面要跟绘制面走", funBody(hook, "surfaceOf").contains("staticState(layer)"))
        assertTrue("舞台门控仍按宿主面判", funBody(hook, "surfaceStateOf").contains("hostSurface(layer)"))

        val at = hook.indexOf("if (pumpSurface == SceneState.AOD && !aodRootVisible(layer))")
        val branch = hook.substring(at, hook.indexOf("if (secureInputUnderLayer(layer))", at))
        assertTrue("接管成功后要钉住息屏面", branch.contains("holdAodSurface(layer, exitEdge!!)"))
        assertTrue("钉住期间不许停帧回调", Regex("holdAodSurface\\(layer, exitEdge!!\\)\\s*\\n\\s*return true").containsMatchIn(branch))

        val hold = funBody(hook, "holdUntilNewEdge")
        assertTrue("按持握账本里的边判起播", hold.contains("val target = layer.heldEdge"))
        assertTrue("只有目标边起播才交回正常路径", hold.contains("p.edge == target"))
        assertTrue("要自己推进求值桥（等待期没别的泵）", hold.contains("bridge.advance()"))
        assertFalse(
            "等待期不许重推静止态：会把锁屏内容透明度还原成 1，先闪一帧锁屏",
            hold.contains("applyStatic("),
        )
        assertTrue("等待要跟息屏面开关走", hold.contains("surfaceGate(SceneState.AOD)"))
        assertTrue("等待必须有界", hook.contains("private const val HOLD_MAX_FRAMES = 120"))
        assertTrue("超时要交回宿主舞台", funBody(hook, "holdWaiting").contains("clearHeldSurface(layer)"))

        val pump = funBody(hook, "pump")
        val holdAt = pump.indexOf("holdUntilNewEdge(layer)")
        val gateAt = pump.indexOf("surfaceGate(gateSurface)")
        assertTrue("持握判定要在", holdAt >= 0)
        assertTrue("持握判定必须先于宿主面门控（否则锁屏面关掉时会把息屏画面撤掉）", gateAt > holdAt)
        assertTrue("持握中继续跑帧", pump.substring(holdAt, gateAt).contains("return true"))
    }

    /**
     * ★息屏→桌面的撤层接管：目标是桌面，本进程没有落点舞台。
     *
     * 真机实测（禁锁屏后从息屏唤醒）：系统先隐藏息屏根，`aod-edge` 直接报
     * `AOD_TO_HOME from=DOZING to=GONE`，此时若撤层这条边零帧。
     */
    @Test
    fun aodToHomeHandsOverToOverlayStageOnExit() {
        assertTrue(LazyMountPolicy.continuesOnOverlayStage(TransitionEdge.AOD_TO_HOME))
        assertFalse(LazyMountPolicy.continuesOnOverlayStage(TransitionEdge.AOD_TO_LOCK))
        assertFalse(LazyMountPolicy.continuesOnOverlayStage(TransitionEdge.LOCK_TO_HOME))
        assertFalse(LazyMountPolicy.continuesOnOverlayStage(TransitionEdge.HOME_TO_AOD))
        assertFalse(LazyMountPolicy.continuesOnOverlayStage(null))
        assertTrue("桌面边整条边按源面画", LazyMountPolicy.keepsSourceSurface(TransitionEdge.AOD_TO_HOME))
        assertFalse(LazyMountPolicy.keepsSourceSurface(TransitionEdge.AOD_TO_LOCK))
        assertFalse("桌面边不能走锁屏面接管", LazyMountPolicy.continuesOnLockStage(TransitionEdge.AOD_TO_HOME))

        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val at = hook.indexOf("if (pumpSurface == SceneState.AOD && !aodRootVisible(layer))")
        assertTrue("撤层分支必须存在", at > 0)
        val branch = hook.substring(at, hook.indexOf("if (secureInputUnderLayer(layer))", at))
        assertTrue("桌面边要改挂独立窗口", branch.contains("LazyMountPolicy.continuesOnOverlayStage(exitEdge)"))
        assertTrue("接管实现在撤层分支内调用", branch.contains("mountOverlayStageForAodExit(exitEdge!!)"))
        assertTrue("持握要记住服务的那条边", branch.contains("holdAodSurface(layer, exitEdge!!)"))

        val fn = funBody(hook, "mountOverlayStageForAodExit")
        assertTrue("直达桌面时独立窗不再补画壁纸", fn.contains("DirectUnlockPolicy.paint(true, source != null"))
        assertTrue("先限制补画再挂层", fn.indexOf("layer.unlockPaint") < fn.indexOf("mountLayerNow("))
        assertTrue("同一条边只接管一次", fn.contains("if (aodExitOverlayEdge == edge) return false"))
        assertTrue("挂的是独立窗口（息屏系边按息屏面放行）", fn.contains("mountOverlayStage(edge, ctx, SceneState.AOD)"))
        assertTrue("没挂成层不许打接管成功日志", fn.contains("stage-aod-exit-ov-nomount"))
        assertTrue("取不到 context 要记一条", fn.contains("stage-aod-exit-ov-noctx"))
        assertTrue(
            "换边要清接管账本（否则第二次唤醒永不接管）",
            hook.contains("if (aodExitOverlayEdge != null && aodExitOverlayEdge != edge) aodExitOverlayEdge = null"),
        )

        val hold = funBody(hook, "holdUntilNewEdge")
        assertTrue("桌面边起播后仍按息屏面画（交回宿主面会画成锁屏）",
            hold.contains("if (!LazyMountPolicy.keepsSourceSurface(target))"))
        assertTrue("起播后要记下「已在画」", hold.contains("holdDrawing[layer] = true"))
        assertTrue("起播后不许再冻帧：覆盖窗不重绘，系统泵 active 翻假会把边冻在半程",
            hold.contains("holdDrawing[layer] == true"))
        assertTrue("边末/换边才交回宿主面", hold.contains("if (!sameEdge || p.t >= 1f) clearHeldSurface(layer)"))
        assertTrue("息屏静止期要预建覆盖窗（临场建窗会先闪一两帧桌面）",
            funBody(hook, "applyStatic").contains("prewarmOverlayStage()"))
        val warm = funBody(hook, "prewarmOverlayStage")
        assertTrue("预建窗口必须全透明", warm.contains("host.alpha = 0f"))
        assertTrue("窗口已在位就不重复建", warm.contains("prev != null && prev.isAttachedToWindow"))
        val wait = funBody(hook, "holdWaiting")
        assertTrue("桌面边等不到起播要撤窗收场", wait.contains("scheduleOverlayRemoval(\"aod-hold-timeout\")"))
        val layer = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt").readText()
        assertTrue("层要记录持握服务的那条边", layer.contains("var heldEdge: TransitionEdge? = null"))
        assertTrue("释放要连持握边一起清", layer.contains("heldEdge = null"))
    }

    /**
     * 预建窗的收尾：宿主被系统摘掉不能复用，息屏结束后也不能让全屏窗口常驻。
     */
    @Test
    fun prewarmedOverlayReleasesWhenAodEnds() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val ensure = funBody(hook, "ensureOverlayHost")
        assertTrue("窗口要挂 attach 状态监听（系统摘窗后必须清账本）",
            ensure.contains("addOnAttachStateChangeListener"))
        assertTrue("监听要认自己的宿主（撤窗路径也会回调 detach）", ensure.contains("if (overlayHost !== v) return"))
        assertTrue("摘窗即清宿主引用", ensure.contains("overlayHost = null"))
        assertTrue("摘窗即清在画的边", ensure.contains("overlayEdge = null"))
        assertTrue("摘窗要顺带把层撤干净", ensure.contains("onDetach(v)"))

        val drop = funBody(hook, "dropPrewarmedOverlay")
        assertTrue("承载中的窗口不许撤（否则边被连窗摘掉）",
            drop.contains("overlayEdge != null || mounted.containsKey(host)"))
        assertTrue("撤窗走统一通道并带原因", drop.contains("scheduleOverlayRemoval(\"aod-idle-exit\")"))
        assertTrue("离开息屏的静止态要收预建窗",
            Regex("disarmDisplayWake\\(layer\\)[\\s\\S]{0,160}dropPrewarmedOverlay\\(\\)")
                .containsMatchIn(funBody(hook, "applyStatic")))
        assertTrue("息屏显示门控判否同样要收预建窗",
            funBody(hook, "releaseForDisplay").contains("dropPrewarmedOverlay()"))

        assertTrue("息屏在屏的帧泵也要预建（镜片自转让静止态永不落位）",
            funBody(hook, "pump").contains(
                "if (pumpSurface == SceneState.AOD && aodRootVisible(layer)) prewarmOverlayStage()",
            ))
        val warm = funBody(hook, "prewarmOverlayStage")
        assertTrue("重试要有间隔（帧泵逐帧会调）", warm.contains("PREWARM_RETRY_MS"))
        assertTrue("已有宿主且已上屏直接返回", warm.contains("prev != null && prev.isAttachedToWindow"))
        assertTrue("只在真的换了宿主时打日志", warm.contains("if (host !== prev)"))
        assertTrue("间隔常量存在", hook.contains("private const val PREWARM_RETRY_MS = 2000L"))
    }

    /**
     * 入息屏边预挂在窗口根上时，宿主类名判成锁屏面，但这条边画的是息屏面。
     *
     * 真机语义：用户「锁屏显示」关、「熄屏」开时，预挂与帧泵都必须按息屏面放行，
     * 否则整条熄屏边被锁屏开关撤掉 ⇒ 用户看到「息屏消失」。
     */
    @Test
    fun aodEntryOnForeignHostGatesByAodSurface() {
        assertTrue(AodStaticSurfacePolicy.edgeHitsAod(TransitionEdge.HOME_TO_AOD))
        assertTrue(AodStaticSurfacePolicy.edgeHitsAod(TransitionEdge.LOCK_TO_AOD))
        assertTrue("离开息屏的边整条边也按息屏面画", AodStaticSurfacePolicy.edgeHitsAod(TransitionEdge.AOD_TO_LOCK))
        assertFalse(AodStaticSurfacePolicy.edgeHitsAod(TransitionEdge.LOCK_TO_HOME))
        assertFalse(AodStaticSurfacePolicy.edgeHitsAod(null))

        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val pump = funBody(hook, "pump")
        assertTrue("帧泵放行按绘制面而非宿主面", pump.contains("val gateSurface"))
        assertTrue("息屏边按息屏面放行", pump.contains("AodStaticSurfacePolicy.edgeHitsAod"))
        assertTrue("放行面取落位面（宿主与落位不一致时不许越权）", pump.contains("staticState(layer)"))
        assertTrue("息屏显示门控也按放行面判", pump.contains("if (gateSurface == SceneState.AOD && !displayAllowsAod())"))
        assertTrue("撤效果日志要能分辨宿主面", pump.contains("surface=\$gateSurface host=\$pumpSurface"))

        val lazy = funBody(hook, "prepareLockStage")
        assertTrue("预挂放行不与锁屏开关连坐", lazy.contains("if (!lockShow && !aodEntry)"))
        assertTrue("强制挂载要带绘制面", lazy.contains("forceSurface = if (aodEntry) SceneState.AOD else null"))

        val attach = funBody(hook, "onAttach")
        assertTrue("强制面优先于宿主类名", attach.contains("val paintSurface = forcedSurface ?: stateOfStage(stage)"))
        assertTrue("挂载门控按绘制面", attach.contains("if (!surfaceGate(paintSurface))"))
        assertTrue("息屏显示门控按绘制面", attach.contains("if (paintSurface == SceneState.AOD && !displayAllowsAod())"))
        assertTrue("记账用绘制面", attach.contains("layer.surface = paintSurface"))

        val probe = funBody(hook, "displayDozing")
        assertTrue("只认 DOZE/DOZE_SUSPEND，灭屏不算", probe.contains("Display.STATE_DOZE"))
        assertTrue("灭屏态不属于息屏在屏", !probe.contains("Display.STATE_OFF"))
        assertTrue("按 TTL 复用不轮询", probe.contains("DISPLAY_DOZE_TTL_MS"))
    }

    /** 取函数体：断言钉语义，不钉某一行字面写法。 */
    private fun funBody(text: String, name: String): String {
        val at = text.indexOf("fun $name(")
        if (at < 0) return ""
        var depth = 0
        var started = false
        val sb = StringBuilder()
        for (i in at until text.length) {
            val c = text[i]
            sb.append(c)
            if (c == '{') { depth++; started = true }
            if (c == '}') { depth--; if (started && depth == 0) break }
        }
        return sb.toString()
    }

    /** 取挂载点选择函数体：断言钉语义，不钉某一行字面写法。 */
    private fun mountPointBody(hook: String): String? =
        Regex("private fun mountPointOf\\(stage: ViewGroup\\): MountPoint \\{([\\s\\S]*?)\\n    \\}")
            .find(hook)?.groupValues?.get(1)
}
