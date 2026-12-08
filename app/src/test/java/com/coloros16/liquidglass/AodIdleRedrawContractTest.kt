package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 静止期不该自己续帧：重推同参还 invalidate，会让宿主每次绘制都长出新的一帧。
 *
 * 同时约束边落位后的收尾：锁屏/桌面舞台不能按末帧参数一直铺压暗与效果层。
 */
class AodIdleRedrawContractTest {

    private val layer = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt",
    ).readText()

    private val hook = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt",
    ).readText()

    private fun layerFn(start: String, end: String): String {
        assertTrue("层里找不到 $start", layer.contains(start))
        return layer.substringAfter(start).substringBefore(end)
    }

    private fun hookFn(start: String, end: String): String {
        assertTrue("hook 里找不到 $start", hook.contains(start))
        return hook.substringAfter(start).substringBefore(end)
    }

    @Test
    fun bindOnlyInvalidatesOnChange() {
        val fn = layerFn("fun bind(", "fun bindEffect(")
        assertTrue("播放期必须每帧续帧（动画靠 invalidate 推进）", fn.contains("playing ||"))
        assertTrue("同参重推不许再要帧", Regex("if \\(changed\\) invalidate\\(\\)").containsMatchIn(fn))
        val bare = fn.lines().count { it.trim() == "invalidate()" }
        assertTrue("bind 不允许无条件 invalidate（会把静止期续成无限重绘），实际 $bare 条", bare == 0)
    }

    @Test
    fun bindWorldOnlyInvalidatesOnChange() {
        val fn = layerFn("fun bindWorld(", "fun release(")
        assertTrue("世界层输入没变就不该再要帧", Regex("if \\(changed\\) invalidate\\(\\)").containsMatchIn(fn))
        val bare = fn.lines().count { it.trim() == "invalidate()" }
        assertTrue("bindWorld 不允许无条件 invalidate，实际 $bare 条", bare == 0)
    }

    @Test
    fun releaseOnlyInvalidatesWhenSomethingWasCleared() {
        // 窗口按函数边界截断：release 与 onDraw 之间还夹着别的绑定函数，
        // 它们的 invalidate 不属于 release 的账（bind 类自己已做变化判定）。
        val fn = layerFn("fun release(", "override fun onDraw(").substringBefore("fun bindNotifSafeTop(")
        assertTrue("重复撤离不该续帧", Regex("if \\(had\\) invalidate\\(\\)").containsMatchIn(fn))
        val bare = fn.lines().count { it.trim() == "invalidate()" }
        assertTrue("release 不允许无条件 invalidate，实际 $bare 条", bare == 0)
    }

    @Test
    fun guardBranchesResetSettleLedger() {
        val fn = hookFn("private fun pump(", "private fun applyStatic(")
        // 撤层类分支把层清空了，收尾记账必须一起清：条件恢复时静止态要重新落一遍，否则世界层不回来
        for (key in listOf("stage-pump-gate", "stage-surface-off", "stage-secure", "stage-nobridge")) {
            val at = fn.indexOf(key)
            assertTrue("pump 里找不到 $key 分支", at >= 0)
            val branch = fn.substring(at, fn.indexOf("return false", at))
            assertTrue("$key 撤层后必须清 settledLayers", branch.contains("settledLayers.remove(layer)"))
            assertTrue("$key 撤层后必须清 doneEdges", branch.contains("doneEdges.remove(layer)"))
        }
    }

    @Test
    fun secureGateOnlyWithdrawsWhenLayerCouldCoverIt() {
        val fn = hookFn("private fun secureInputUnderLayer(", "private fun id(")
        assertTrue("安全门必须按层级判，不能见到密码盘就撤整条转场", fn.contains("drawsAbove(v, layer)"))
        assertTrue("层级不可比时必须退回保守撤层", fn.contains("return true"))
        val gate = hookFn("private fun drawsAbove(", "private fun id(")
        assertTrue("同窗口内先比高度 Z", gate.contains("elevation + pa[i].translationZ"))
        assertTrue("同高度 Z 再比子序号", gate.contains("parent.indexOfChild(pa[i]) > parent.indexOfChild(pb[i])"))
        assertTrue("不同窗口不可比，必须返回 false（保守）", gate.contains("pa.first() !== pb.first()"))
        assertFalse(
            "祖先链是根在前、自身在后：比根必须取 first()，取 last() 等于拿两个视图自比，恒不相等 ⇒ 永远判「不可比」",
            gate.contains("pa.last() !== pb.last()"),
        )
        val pump = hookFn("private fun pump(", "private fun applyStatic(")
        assertTrue("pump 必须改用按层级判的安全门", pump.contains("secureInputUnderLayer(layer)"))
        assertFalse("不许退回「见到就撤」的旧判据", pump.contains("secureInputVisible(layer)"))
        assertTrue("撤层诊断必须保留（判据 N 靠它区分环境原因）", pump.contains("stage-secure"))
    }

    @Test
    fun settledStaticFrameIsNotReapplied() {
        val fn = hookFn("if (edge == null || !params.active) {", "val running = clockTails[layer]")
        val hit = "if (settledLayers[layer] == settledKey(null, staticState(layer))) return false"
        assertTrue(
            "无边静止态必须按「边 + 面」记账，命中即跳过整帧",
            fn.contains(hit),
        )
        assertTrue(
            "收尾记账必须在写层之前判，否则照样每帧重铺一遍",
            fn.indexOf(hit) < fn.indexOf("applyStatic(layer)"),
        )
        assertTrue(
            "无边收尾也要留一条诊断，否则与「从没进过泵」在日志上不可分",
            fn.contains("stage-static") && fn.contains("active=\${params.active}"),
        )
    }

    @Test
    fun completedEdgeSettlesOnNonAodStage() {
        val fn = hookFn("private fun pump(", "private fun applyStatic(")
        val settleAt = fn.indexOf("val settleNow")
        assertTrue("必须判边是否落位（t 到 1）", settleAt >= 0 && fn.substring(settleAt).contains("edgeDone"))
        assertTrue(
            "补尾与时钟动画没走完不许收尾",
            Regex("settleNow =[\\s\\S]*?!cs\\.playing[\\s\\S]*?!clockTails\\.containsKey\\(layer\\)")
                .containsMatchIn(fn),
        )
        assertTrue(
            "只有非息屏舞台收尾：息屏根里的世界层静止期本来就要画",
            Regex("settleNow =[\\s\\S]*?staticState\\(layer\\) != SceneState\\.AOD").containsMatchIn(fn),
        )
        assertTrue(
            "收尾必须走静止态（世界/效果/压暗一起复位），不能继续按末帧参数铺",
            fn.indexOf("applyStatic(layer)", settleAt) > settleAt,
        )
        assertTrue(
            "落位帧要先交付一帧再收尾（端点不能被吞）",
            fn.contains("if (doneEdges[layer] == edge)"),
        )
        assertTrue(
            "收尾后同一条边不许再重铺",
            fn.contains("if (settledLayers[layer] == settledKey(edge, staticState(layer))) return false"),
        )
        assertTrue(
            "回到播放路径必须清掉收尾记账",
            fn.substring(settleAt).contains("settledLayers.remove(layer)"),
        )
    }

    @Test
    fun settleEmitsOneShotDiagnostic() {
        // 收尾是静默状态迁移：不落一条日志，冷启后判不了「到底有没有收尾」
        val block = hook
            .substringAfter("if (doneEdges[layer] == edge) {")
            .substringBefore("doneEdges[layer] = edge")
        assertTrue("收尾块必须先落静止态", block.contains("applyStatic(layer)"))
        assertTrue("收尾必须留一条 stage-settle 诊断", block.contains("stage-settle"))
        assertTrue(
            "日志要带边与面，否则判不了是哪条边落的位",
            block.contains("edge=\$edge") && block.contains("state="),
        )
    }

    /**
     * 判重键必须含全部输入：静止值随面变（息屏 0.62 压暗 + 世界层 / 锁屏 0.30）。
     *
     * 只记边的话，层从息屏根换到窗口根（或反过来）时旧账仍命中 ⇒ 换面后第一次泵会跳过静止态，
     * 息屏缺世界层、锁屏留着 0.62。三种落位（边被开关挡住 / 无边静止 / 收尾）都要带面。
     */
    @Test
    fun settleLedgerKeyCarriesSurface() {
        assertTrue(
            "落位账本键必须含边、面与效果槽",
            hook.contains("private data class SettledKey(") &&
                hook.contains("val surface: SceneState,") &&
                hook.contains("val effect: String,"),
        )
        val fn = hookFn("private fun pump(", "private fun applyStatic(")
        val keyed = Regex("settledKey\\((?:null|edge), staticState\\(layer\\)\\)").findAll(fn).count()
        assertTrue("三处落位各要有比较 + 记账，至少 3 处带面，实际 $keyed", keyed >= 3)
        assertFalse("不许退回只比边的旧写法", Regex("settledLayers\\[layer\\] == edge\\b").containsMatchIn(fn))
        assertFalse(
            "不许用 containsKey + null 判无边静止（它把面丢了）",
            fn.contains("settledLayers.containsKey(layer)"),
        )
    }

    /**
     * 建边事件在 binder 线程上调过来，取 Choreographer 会抛 IllegalStateException。
     *
     * 旧写法先记账后取实例 ⇒ 抛异常后回调留在账本里，主线程后续武装被当成「已在位」，
     * 内部时间轴再也起不来（真机表现：LOCK_TO_HOME 只有端点帧）。
     */
    @Test
    fun choreographerArmedOnlyWhenThreadHasLooper() {
        val fn = hookFn("private fun startChoreographer(", "private fun stopChoreographer(")
        val getAt = fn.indexOf("Choreographer.getInstance()")
        val ledgerAt = fn.indexOf("choreoCallbacks[layer] = callback")
        assertTrue("必须先取 Choreographer 再记账", getAt >= 0 && ledgerAt > getAt)
        assertTrue("取实例必须兜异常，不能把异常抛给建边回调", fn.contains("stage-choreo-nolooper"))
        assertTrue(
            "投递失败要清账本，否则后续武装永远命中「已在位」",
            fn.contains("choreoCallbacks.remove(layer)"),
        )
        assertFalse(
            "doFrame 续帧不许裸取实例（线程无 Looper 时会把帧链断在异常里）",
            fn.contains("Choreographer.getInstance().postFrameCallback"),
        )
    }

    /**
     * 锁屏舞台必须压在锁屏内容根之下：内容（时钟/通知）在 panel_view_pager 里。
     *
     * 挂到 bouncer 前一位虽然不挡密码盘，但会盖住整块锁屏内容 —— 预览侧把锁屏内容画在世界层之上，
     * 两侧不一致时真机解锁会看到时钟「一帧消失」。密码盘容器远在 pager 之后，仍在我们之上。
     */
    @Test
    fun lockStageMountsBelowLockContent() {
        val fn = hookFn("private fun mountPointOf(", "private fun wmRootClasses(")
        assertTrue("锁屏面必须走内容根之下的挂载点", fn.contains("return lockMountPoint(stage)"))
        val lock = hookFn("private fun lockMountPoint(", "private fun wmRootClasses(")
        assertTrue("必须解析面板 pager 作为内容根", lock.contains("ID_PANEL_PAGER"))
        assertTrue("内容根必须是窗口根的直接子节点", lock.contains("pager.parent === stage"))
        assertTrue("pager 之前插入（层压在内容之下）", lock.contains("return MountPoint(stage, idx)"))
        assertTrue("内容根不可达时回退首子位", lock.contains("return MountPoint(stage, 0)"))
        assertFalse(
            "锁屏面不许再挂到 bouncer 前一位（会盖住锁屏内容）",
            lock.contains("bouncerIndex"),
        )
    }

    /**
     * 锁屏↔桌面的离场侧必须按边起点墙钟求值，不能按 t×边长。
     *
     * 样式时长（启航款 LOCK_TO_HOME=3840ms）只用于自播；系统泵把整条边压到几百毫秒时，
     * 任何「按 t 查表」的写法都会把绝对 200ms 退场缩成几十毫秒并产生跨帧台阶。
     */
    @Test
    fun lockExitUsesEdgeStartElapsed() {
        val fn = hookFn("private fun stageEdgeMs(", "private fun edgeDurationMs(")
        assertFalse("分母分支已被墙钟求值取代，不许回退成按泵切换边长", fn.contains("pumpSawMovement()"))
        assertTrue("自播仍用样式时长", fn.contains("playEdgeMs"))

        val pump = hookFn("private fun pump(", "private fun applyStatic(")
        val sampleAt = pump.indexOf("SystemSceneMotion.sample(edge, params.t, sceneLayers, edgeMs = edgeMs")
        val patchAt = pump.indexOf("applyLockExitElapsed(edge, elapsedNow)")
        assertTrue("退场覆盖必须在求值之后（否则被 sample 复位）", sampleAt >= 0 && patchAt > sampleAt)

        val patch = hookFn("private fun applyLockExitElapsed(", "private fun markEdgeStart(")
        assertTrue("只覆盖锁屏↔桌面两条边", patch.contains("LOCK_TO_HOME") && patch.contains("HOME_TO_LOCK"))
        val elapsedAt = pump.indexOf("val elapsedNow")
        assertTrue(
            "elapsed 必须与求值同一个取时点（帧尾取值会让日志 el 与 ex 对不上公式）",
            elapsedAt in 0 until sampleAt,
        )
        assertTrue("按边起点墙钟求进度", patch.contains("SystemSceneMotion.lockExitEased("))
        assertTrue("起点未知必须退回 t 口径", patch.contains("if (elapsedMs < 0L) return"))
        assertTrue("同边不许回涨", patch.contains("if (eased < lockExitLastEased) return"))
        assertTrue("解锁只退锁屏内容", patch.contains("sceneLayers.lockAlpha = 1f - eased"))
        assertTrue("上滑回锁只退桌面内容", patch.contains("sceneLayers.homeAlpha = 1f - eased"))
        val elseAt = patch.indexOf("} else {")
        assertTrue("必须按边分支覆盖", elseAt > 0)
        assertFalse(
            "上滑回锁的锁屏属进场，覆盖会让浮现归零",
            patch.substring(elseAt).contains("lockAlpha"),
        )

        val note = hookFn("fun noteSystemEdge(", "private fun clockVisibility(")
        assertTrue("系统边建边时记起点", note.contains("markEdgeStart(edge)"))
        assertTrue("撤边时清起点", note.contains("clearEdgeStart()"))
        val play = hookFn("fun playSystemEdge(", "fun noteSystemEdge(")
        assertTrue("自播路径也要有起点", play.contains("markEdgeStart(edge)"))

        // 退场窗只有系统边前四分之一、整条边约 300ms：常规 120ms 采样会整段跳过它
        assertTrue("逐帧日志必须带实际边长 em=", hook.contains("em=\$edgeMs"))
        assertTrue("逐帧日志必须带边起点 elapsed el=", hook.contains("el=\$elapsedNow"))
        assertTrue(
            "系统泵接管的锁屏边必须逐帧采样",
            hook.contains("val fastMs = if (lockExit && pumpFed) 0L else FAST_THROTTLE_MS"),
        )
        assertTrue("logFast 必须支持按次采样间隔", hook.contains("minMs: Long = FAST_THROTTLE_MS"))
    }
}
