package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 路线 B Phase 1 接线契约：开关默认关、旧链路先让位、幕布只切可见性、零轮询。 */
class StageV2WiringContractTest {

    private fun read(path: String): String = File(path).readText()

    private fun body(text: String, name: String): String {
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

    private val engineDir = "src/main/kotlin/com/coloros16/liquidglass/engine"
    private val v2Dir = "src/main/kotlin/com/coloros16/liquidglass/hook/aod/v2"

    @Test
    fun engineSkeletonFilesExistWithContractSurface() {
        val arbitrator = read("$engineDir/EdgeArbitrator.kt")
        assertTrue(arbitrator.contains("class EdgeArbitrator("))
        assertTrue(arbitrator.contains("fun decide("))
        assertTrue(arbitrator.contains("DEBOUNCE_MS = 200L"))
        assertTrue(arbitrator.contains("SETTLE_T = 0.95f"))
        assertTrue(arbitrator.contains("fun reverseOf("))

        val timeline = read("$engineDir/SelfDrivenTimeline.kt")
        assertTrue(timeline.contains("class SelfDrivenTimeline("))
        assertTrue(timeline.contains("fun start("))
        assertTrue(timeline.contains("fun step("))
        assertTrue(timeline.contains("fun finish()"))

        val snapshot = read("$engineDir/StageRenderSnapshot.kt")
        assertTrue(snapshot.contains("class StageRenderSnapshot"))
        assertTrue(snapshot.contains("class ClockPose"))
        assertTrue(snapshot.contains("fun copyFrom("))
    }

    @Test
    fun switchKeyDefaultsOffAndIsGatedByMasterAndHandoff() {
        val prefs = read("src/main/kotlin/com/coloros16/liquidglass/config/Prefs.kt")
        assertTrue(prefs.contains("const val KEY_ALIVE_AOD_STAGE_V2 = \"alive_aod_stage_v2\""))
        assertTrue(prefs.contains("const val DEFAULT_ALIVE_AOD_STAGE_V2 = false"))
        val bus = read("$v2Dir/TransitionSignalBus.kt")
        val gate = body(bus, "gateOpen")
        assertTrue(gate.contains("Prefs.KEY_MASTER"))
        assertTrue(gate.contains("Prefs.KEY_ALIVE_AOD_HANDOFF"))
        assertTrue(gate.contains("Prefs.KEY_ALIVE_AOD_STAGE_V2"))
    }

    @Test
    fun controllerIsInstalledInSystemUi() {
        val entry = read("src/main/kotlin/com/coloros16/liquidglass/entry/XposedEntry.kt")
        assertTrue(entry.contains("installStep(\"AodStageV2Controller\")"))
        assertTrue(entry.contains("AodStageV2Controller.install(this, classLoader)"))
    }

    @Test
    fun handoffDispatchesToV2BeforeOldChain() {
        val hook = read("src/main/kotlin/com/coloros16/liquidglass/hook/AodHandoffHook.kt")
        val notify = body(hook, "notifyStageEdge")
        val dispatch = notify.indexOf("TransitionSignalBus.dispatch(edge, \"handoff\")")
        val old = notify.indexOf("AodStageHook.noteSystemEdge(edge)")
        assertTrue("必须先问 V2", dispatch >= 0)
        assertTrue("V2 未接管才走旧链路", old > dispatch)
    }

    @Test
    fun systemPumpAndSelfTimedWatchYieldWhenV2On() {
        val hook = read("src/main/kotlin/com/coloros16/liquidglass/hook/AodHandoffHook.kt")
        assertTrue(body(hook, "feedBridge").contains("TransitionSignalBus.gateOpen()"))
        assertTrue(body(hook, "armSelfTimedWatch").contains("TransitionSignalBus.gateOpen()"))
    }

    @Test
    fun keyguardEdgeDispatchesToV2BeforeOldChain() {
        val hook = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/KeyguardEdgeHook.kt")
        val fire = body(hook, "fire")
        val dispatch = fire.indexOf("TransitionSignalBus.dispatch(edge, \"kgd\")")
        val old = fire.indexOf("AodStageHook.prepareLockStage(edge)")
        assertTrue(dispatch >= 0)
        assertTrue(old > dispatch)
    }

    @Test
    fun curtainSwitchesVisibilityWithoutReaddingWindow() {
        val host = read("$v2Dir/PersistentCurtainHost.kt")
        val show = body(host, "show")
        val hide = body(host, "hide")
        assertTrue(show.contains("VISIBLE"))
        assertTrue(hide.contains("View.GONE"))
        assertTrue(hide.contains("release()"))
        assertFalse("show 不许加窗", show.contains("addView"))
        assertFalse("hide 不许摘窗", hide.contains("removeView"))
        assertTrue("窗口类型按规格 2017", host.contains("OVERLAY_WINDOW_TYPE = 2017"))
        assertTrue("窗口标题可被 SurfaceFlinger 核对", host.contains("LiquidGlassAodStageV2"))
    }

    @Test
    fun controllerIsChoreographerDrivenAndLogsSpecKeys() {
        val controller = read("$v2Dir/AodStageV2Controller.kt")
        assertTrue(controller.contains("Choreographer"))
        assertTrue(controller.contains("postFrameCallback"))
        assertTrue(controller.contains("removeFrameCallback"))
        for (key in arrayOf("v2-signal", "v2-arb", "v2-timeline", "v2-curtain")) {
            assertTrue("缺少日志 key $key", controller.contains(key))
        }
    }

    @Test
    fun v2PackageHasNoBlockingOrPolling() {
        val files = File(v2Dir).listFiles()?.filter { it.extension == "kt" } ?: emptyList()
        assertTrue("v2 包必须有文件", files.isNotEmpty())
        for (f in files) {
            val text = f.readText()
            assertFalse("${f.name} 禁 sleep", text.contains("Thread.sleep"))
            assertFalse("${f.name} 禁 Timer", text.contains("Timer("))
            assertFalse("${f.name} 禁定时 postDelayed", text.contains("postDelayed"))
            assertFalse("${f.name} 禁忙等", text.contains("while (true)"))
        }
    }

    @Test
    fun controllerNeverRunsStaticAodInCurtainBeforeGate0() {
        val controller = read("$v2Dir/AodStageV2Controller.kt")
        assertTrue("边结束即隐窗交回静态链路", controller.contains("v2-curtain vis=GONE"))
        assertFalse("Phase 1 不常驻静止 AOD", controller.contains("SceneState.AOD ->"))
    }

    @Test
    fun v2ClockReusesStageClockWithoutDrivingSystemViews() {
        val stage = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt")
        val entry = body(stage, "applyV2Clock")
        assertTrue("V2 入口必须复用同一套时钟求值", entry.contains("evaluateClockAnchor("))
        assertTrue("V2 不得驱动系统时钟视图", entry.contains("driveSystemClock = false"))
        assertTrue(
            "涉息屏的边按息屏面绘制",
            entry.contains("edge.from == SceneState.AOD || edge.to == SceneState.AOD"),
        )
        val anchor = body(stage, "applyClockAnchor")
        assertTrue("支持面覆盖", anchor.contains("surfaceOverride"))
        assertTrue("面覆盖生效", anchor.contains("surfaceOverride ?: surfaceOf(layer)"))
        val self = body(stage, "syncSelfClock")
        assertTrue("自绘钟支持不驱动系统视图", self.contains("driveSystemViews"))
        assertTrue("驱动门控包住系统内容让位", self.contains("if (driveSystemViews)"))

        val controller = read("$v2Dir/AodStageV2Controller.kt")
        assertTrue(
            "幕布每帧绑自绘钟（姿态从快照读）",
            controller.contains("AodStageHook.applyV2Clock(layer, edge, t, layers.aodClockScale, snapshot)"),
        )
        val snapClock = body(stage, "syncSelfClockFromSnapshot")
        assertTrue("自绘钟只认快照姿态", snapClock.contains("StageRenderSnapshot.ClockPose"))
        assertTrue("自绘钟从快照构造", snapClock.contains("selfClockOf(pose, state, edge, t)"))
    }

    @Test
    fun v2SettleHandsLockClockBackToSystem() {
        val stage = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt")
        val hide = body(stage, "syncLockClockHidden")
        assertTrue("锁屏钟压制支持禁用", hide.contains("allowHide"))
        assertTrue("禁用时只还原不压", hide.contains("active && allowHide"))
        val restore = body(stage, "restoreSystemClocksForV2")
        assertTrue("强制还原入口必须在", restore.contains("hiddenLockClocks.remove"))
        assertTrue("守卫必须一并撤", restore.contains("removeLockClockGuard"))
        val self = body(stage, "syncSelfClock")
        assertTrue("锁屏面在 V2 门下不压系统钟", self.contains("TransitionSignalBus.gateOpen()"))
        val controller = read("$v2Dir/AodStageV2Controller.kt")
        val settle = body(controller, "settle")
        assertTrue(
            "收幕先交回系统锁屏钟（息屏落位除外）",
            settle.contains("AodStageHook.restoreSystemClocksForV2") &&
                settle.contains("edge.to != SceneState.AOD"),
        )
    }

    /** 底图来源必须与旧链、App 预览同口径：V2 直接用旧链同一份 backdropSource()，不得另读一份开关。 */
    @Test
    fun v2WorldBackdropHonorsWallpaperTakeoverSwitch() {
        val stage = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt")
        val world = body(stage, "applyV2World")
        assertTrue("底图源与旧链同源", world.contains("val src = backdropSource()"))
        assertTrue("接管开关生效", world.contains("useSystemWallpaper = src.useSystemWallpaper"))
        assertTrue(
            "读取入口按 Prefs 键",
            body(stage, "backdropSource").contains("Prefs.KEY_ALIVE_AOD_WALLPAPER"),
        )
        val controller = read("$v2Dir/AodStageV2Controller.kt")
        assertFalse("控制器不得另读一份开关", controller.contains("currentWorldSystemWallpaper"))
        assertFalse("不许硬编码强制系统壁纸", controller.contains("useSystemWallpaper = true,"))
    }

    @Test
    fun bouncerSignalIsWiredToV2() {
        val bouncer = read("$v2Dir/BouncerSignalHook.kt")
        assertTrue(bouncer.contains("KeyguardBouncerRepositoryImpl"))
        assertTrue(bouncer.contains("\"setPrimaryShow\""))
        assertTrue(bouncer.contains("TransitionSignalBus.onBouncer"))
        assertTrue("交互器档兜底", bouncer.contains("PrimaryBouncerInteractor"))
        val entry = read("src/main/kotlin/com/coloros16/liquidglass/entry/XposedEntry.kt")
        assertTrue(entry.contains("installStep(\"BouncerSignalHook\")"))
        assertTrue(entry.contains("BouncerSignalHook.install(this, classLoader)"))
    }

    /** 落位帧必须先上屏再收幕：t=1 是动画终点，跳过它会直接跳到静态态。 */
    @Test
    fun finalFrameDrawsBeforeSettle() {
        val controller = read("$v2Dir/AodStageV2Controller.kt")
        val frame = body(controller, "frame")
        assertTrue("待收幕分支必须在", frame.contains("pendingSettle?.let"))
        assertTrue(
            "待收幕先于推进时间轴",
            frame.indexOf("pendingSettle?.let") < frame.indexOf("timeline.step"),
        )
        assertTrue("到 1.0 先登记待收幕", frame.contains("if (!playing) pendingSettle = edge"))
        assertTrue("登记后仍排下一帧", frame.contains("postFrameCallback"))
        assertFalse("不许同帧直接收幕", frame.contains("else {\n            settle(edge, \"done\")"))
        assertTrue("收幕清标记", body(controller, "settle").contains("pendingSettle = null"))
        assertTrue("起新边清标记", body(controller, "onEdge").contains("pendingSettle = null"))
        assertTrue("bouncer 让位清标记", body(controller, "onBouncer").contains("pendingSettle = null"))
    }

    /** 幕布在画照片世界时静态链必须让位：同一个渲染器的纹理缓存经不起两套输入反复打穿。 */
    @Test
    fun v2CurtainOwnsPhotoWorldWhileShowing() {
        val controller = read("$v2Dir/AodStageV2Controller.kt")
        assertTrue("幕布可见性要暴露给静态链", controller.contains("fun isCurtainShowing()"))
        assertTrue(
            "起幕置位",
            body(controller, "onEdge").contains("curtainShowing = host?.show() == true"),
        )
        assertTrue("撤幕走统一出口", body(controller, "hideCurtain").contains("AodStageHook.onV2CurtainHidden"))
        assertTrue("收幕撤幕", body(controller, "settle").contains("hideCurtain(reason, edge, timeline.durationMs)"))
        assertTrue("bouncer 撤幕", body(controller, "onBouncer").contains("hideCurtain(\"bouncer\", edge, timeline.durationMs)"))
        assertTrue("幕布可见性经总线读", read("$v2Dir/TransitionSignalBus.kt").contains("fun curtainShowing()"))

        val hook = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt")
        val static = body(hook, "applyStatic")
        assertTrue("静止世界让位", static.contains("v2PhotoCurtainActive()"))
        assertTrue("让位只限息屏面", static.contains("state == SceneState.AOD && v2PhotoCurtainActive()"))
        assertTrue("静态时钟照常落位", static.contains("applyStaticClock(layer, state)"))
        assertTrue("静止帧循环同样让位", body(hook, "refreshStillWorld").contains("v2PhotoCurtainActive()"))
        val hidden = body(hook, "onV2CurtainHidden")
        assertTrue("收幕清静止判重", hidden.contains("settledLayers.remove(layer)"))
        assertTrue("收幕补息屏静态", hidden.contains("applyStatic(layer)"))
        assertTrue("bouncer 不补画", hidden.contains("reason == \"bouncer\""))
    }

    /** 收幕必须接住幕布边末的时钟进场系数：静态钟从 0.976 接着长到 1，不许一帧跳到 1。 */
    @Test
    fun v2SettleContinuesClockEntryTail() {
        val controller = read("$v2Dir/AodStageV2Controller.kt")
        val hide = body(controller, "hideCurtain")
        assertTrue("撤幕把边与边长交给静态链", hide.contains("AodStageHook.onV2CurtainHidden(reason, edge, edgeMs)"))
        assertTrue("settle 传边与真实边长", body(controller, "settle").contains("timeline.durationMs"))
        assertTrue("system-null 无补尾", body(controller, "onEdgeEnd").contains("hideCurtain(\"system-null\", null, 0L)"))

        val hook = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt")
        val hidden = body(hook, "onV2CurtainHidden")
        assertTrue("收幕入口收边与边长", hidden.contains("edge: TransitionEdge? = null"))
        assertTrue("只有进息屏边才补尾", hidden.contains("AodClockEntry.entering(edge)"))
        assertTrue("先清旧补尾", hidden.contains("cancelAllV2ClockTails()"))

        val start = body(hook, "startV2ClockTail")
        assertTrue("起点接边末系数", start.contains("AodClockEntry.tailProgress(0L, edgeMs)"))
        assertTrue("起点就应用，避免首帧跳变", start.contains("applyClockTailScale"))
        val step = body(hook, "stepV2ClockTails")
        assertTrue("逐帧按补尾进度求值", step.contains("AodClockEntry.tailProgress(elapsed, tail.elapsedAtEdgeMs)"))
        assertTrue("走完落静止终态", step.contains("applyStatic(layer)"))
        assertTrue("走完撤回调", step.contains("pending") && step.contains("armV2ClockTailFrames()"))
        assertTrue("撤层清补尾", body(hook, "disarmFrameLoop").contains("cancelV2ClockTail(layer)"))
        assertTrue("显示门控撤效果清补尾", body(hook, "releaseForDisplay").contains("cancelV2ClockTail(layer)"))
        assertTrue(
            "静止落位沿用补尾系数，泵帧不得把钟弹回 1.0",
            body(hook, "applyStaticClock").contains("v2ClockTails[layer]"),
        )

        val arm = body(hook, "armV2ClockTailFrames")
        assertTrue("只排帧回调", arm.contains("postFrameCallback"))
        assertFalse("补尾不许定时器", arm.contains("postDelayed"))
        assertFalse("补尾不许睡眠", arm.contains("Thread.sleep"))
    }

    /** 收幕必须交回旧链持握面：否则静态层把息屏面钉在锁屏/桌面，防烧屏链继续跑、锁屏钟被压。 */
    @Test
    fun v2SettleReleasesStaleHeldSurface() {
        val hook = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt")
        val hidden = body(hook, "onV2CurtainHidden")
        assertTrue(
            "收幕按边终点记落位面",
            hidden.contains("v2SettledState = if (edge.to == SceneState.AOD) SceneState.AOD else SceneState.LOCK"),
        )
        assertTrue("收幕释放持握面", hidden.contains("clearHeldSurface(layer)"))
        assertTrue(
            "持握层按落位面补画，其余层维持原口径",
            hidden.contains("if (!wasHeld && staticState(layer) != SceneState.AOD) continue"),
        )
        val state = body(hook, "staticState")
        assertTrue(
            "V2 门下静态落位面以收幕目标为准",
            state.contains("TransitionSignalBus.gateOpen()") && state.contains("v2SettledState"),
        )
        assertTrue("旧链接管即清落位面", body(hook, "prepareLockStage").contains("v2SettledState = null"))
    }

    /** V2 门开时旧泵的系统边停在最后一条非息屏边：静态段必须按落位面重采样，不能拿陈旧边取层。 */
    @Test
    fun v2StaticStageIgnoresStalePumpEdge() {
        val hook = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt")
        val pump = body(hook, "pump")
        val at = pump.indexOf("TransitionSignalBus.gateOpen() && !TransitionSignalBus.curtainShowing()")
        assertTrue("V2 门下、幕布收起时由静止链接管", at >= 0)
        val apply = pump.indexOf("applyStatic(layer)", at)
        val edgePath = pump.indexOf("if (edge == null || !params.active)", at)
        assertTrue("接管必须真的落静态", apply > at)
        assertTrue("静止接管先于按边求值", apply < edgePath)
        assertTrue(
            "接管后按落位面记判重",
            pump.substring(at, apply).contains("settledKey(null, staticState(layer))"),
        )
    }

    /** V2 幕布必须与旧链同口径消费壁纸效果层：可见度按边插值，否则收幕帧整块跳变。 */
    @Test
    fun v2CurtainConsumesEffectLayerByEdgeVisibility() {
        val v2 = read("$v2Dir/AodStageV2Controller.kt")
        val render = body(v2, "render")
        val at = render.indexOf("AodStageHook.applyV2Effect(")
        assertTrue("幕布每帧要绑效果层", at >= 0)
        val bind = render.indexOf("layer.bind(params")
        assertTrue("效果必须在绘制前绑定", bind > at)
        val hook = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt")
        val entry = body(hook, "applyV2Effect")
        assertTrue(
            "与旧链同口径按边插值",
            entry.contains("EffectOverlayPolicy.visibilityAt(") &&
                entry.contains("edge.to, edge, t,") &&
                entry.contains("aodWallpaper = aodGlassWallpaper()"),
        )
        assertTrue("诊断要带解析后的效果 id", entry.contains("id=\${slot.id}") && entry.contains("build="))
        assertTrue("真正落到效果层绑定", entry.contains("applyEffect(layer, vis, zoom)"))
    }
}
