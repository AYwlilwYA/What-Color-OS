package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 息屏完全自绘契约：自绘内容在场时，系统息屏根的内容子树必须整体让位。
 *
 * 只隐子视图、不动根自身背景；退场动画期不许回显；撤层必须还原。
 */
class AodSystemContentHideContractTest {

    private fun stage(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt",
    ).readText()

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

    @Test
    fun hideSwitchIsOn() {
        assertTrue(
            "必须可整体关回系统内容",
            stage().contains("private const val HIDE_SYSTEM_AOD_CONTENT = true"),
        )
    }

    /** 目标必须是息屏根（aod_off_layout），不是窗口根也不是黑壳容器。 */
    @Test
    fun targetsSystemAodRoot() {
        val b = body(stage(), "findSystemAodRoots")
        assertTrue(b.contains("id(ID_AOD_ROOT)"))
        assertTrue(b.contains("collectViewsWithId(tree, rootId, out, 0)"))
        assertTrue("按 id 收集全部同 id 根", body(stage(), "collectViewsWithId").contains("view.id == rootId"))
    }

    /**
     * 只隐内容子视图：根背景（黑底/透明）保持原样。
     *
     * 必须用 alpha 归零而不是 INVISIBLE —— 子视图不可见后 `View.skipInvalidate` 会吞掉失效，
     * 息屏根拿不到屏幕状态请求，显示会从 DOZE_SUSPEND 掉成 OFF（实测）。
     */
    @Test
    fun hidesChildrenNotRoot() {
        val s = stage()
        val hide = body(s, "hideSystemAodChildren")
        assertTrue("逐个子视图处理", hide.contains("root.getChildAt(i)"))
        assertTrue("alpha 归零隐藏", hide.contains("child.alpha = 0f"))
        assertFalse("不许改成不可见，会吞掉失效", hide.contains("child.visibility ="))
        assertTrue("跳过本层自身", hide.contains("child === layer"))
        assertTrue("跳过本层旧代次", hide.contains("child.tag == LAYER_TAG"))
        assertFalse("不得整体隐藏根", hide.contains("root.visibility ="))
        assertFalse("不得改根透明度", hide.contains("root.alpha ="))
    }

    /** 还原时机：根不可见或撤层；退场动画期根仍可见时保持隐藏。 */
    @Test
    fun restoreOnlyWhenRootGoneOrTeardown() {
        val b = body(stage(), "syncSystemAodContent")
        assertTrue(b.contains("forceRestore || !r.isShown || r.visibility != View.VISIBLE"))
        assertTrue("撤层强制还原", stage().contains("syncSystemAodContent(layer, active = false, forceRestore = true)"))
    }

    /** 三条落位路径都经 syncSelfClock，自绘绑定与系统让位必须同进同出。 */
    @Test
    fun tiesHideToSelfClockBinding() {
        val b = body(stage(), "syncSelfClock")
        assertTrue("非息屏面恢复系统内容", b.contains("syncSystemAodContent(layer, active = false)"))
        assertTrue("自绘在场才隐系统内容", b.contains("active = clock != null && (surface == EditSurface.AOD || enteringAod)"))
        assertTrue("进入息屏的边也按息屏现场让位", b.contains("val enteringAod = edge != null && edge.to == SceneState.AOD"))
    }

    /** 桌面→息屏实测 0.55s 纯黑：系统新建的息屏根带不透明黑底、后入窗口根压在我方层上。 */
    @Test
    fun entryEdgeHidesFreshAodRoot() {
        val b = body(stage(), "syncSelfClock").replace("\r\n", "\n")
        val at = b.indexOf("val enteringAod")
        assertTrue("先判边", at >= 0)
        val tail = b.substring(at)
        val call = tail.indexOf("syncSystemAodContent(")
        assertTrue("边判定之后跟随让位调用", call >= 0)
        assertTrue("让位条件含进入息屏的边", tail.substring(call).contains("|| enteringAod"))
    }

    @Test
    fun teardownRestoresBothPaths() {
        val s = stage()
        val hits = Regex("syncSystemAodContent\\(layer, active = false, forceRestore = true\\)").findAll(s).count()
        assertTrue("解挂与热重载撤层都要还原，实际 $hits", hits >= 2)
    }

    /** 换款会重建息屏根：缓存的旧实例必须判失效并重找，否则新根内容照旧显示（双钟）。 */
    @Test
    fun staleRootIsRefound() {
        val b = body(stage(), "syncSystemAodContent")
        assertTrue("缓存根不在场必须重找", b.contains("roots.none { it.isShown && it.isAttachedToWindow }"))
        assertTrue("换实例先还原旧根", b.contains("if (r !in fresh) restoreSystemAodChildren(r)"))
        assertTrue("换实例登记新根", b.contains("systemAodRoots[layer] = fresh"))
        assertTrue("重找按 id 收全量", b.contains("findSystemAodRoots(layer)"))
    }

    /** 事件驱动：隐/还原只挂在时钟写入链上，不许自己起定时器。 */
    @Test
    fun noPolling() {
        val s = stage()
        val b = body(s, "syncSystemAodContent") + body(s, "hideSystemAodChildren") +
            body(s, "restoreSystemAodChildren")
        assertFalse(b.contains("Thread.sleep"))
        assertFalse(Regex("while\\s*\\(").containsMatchIn(b))
        assertFalse(b.contains("postDelayed"))
    }

    /** AOD 面自绘钟在场时，系统锁屏钟也要压掉：照片款实测会留一颗锁屏钟与自绘钟同屏。 */
    @Test
    fun hidesLockClockWithSelfClock() {
        val b = body(stage(), "syncSelfClock")
        assertTrue("非息屏面还原锁屏钟", b.contains("syncLockClockHidden(layer, active = false)"))
        assertTrue(
            "自绘在场才压锁屏钟（锁屏面在 V2 门下只还原）",
            b.contains("syncLockClockHidden(layer, active = clock != null, allowHide = allowHide)") &&
                b.contains("val allowHide = !TransitionSignalBus.gateOpen() || surface == EditSurface.AOD"),
        )
    }

    /** 压的是锁屏钟本体（keyguard_style_clock），且只在仍被我们压住时还原原透明度。 */
    @Test
    fun lockClockUsesLockClockViewAndRestoresOrigin() {
        val hide = body(stage(), "hideLockClock")
        assertTrue("记住原透明度", hide.contains("hiddenLockClocks.putIfAbsent(clock, clock.alpha)"))
        assertTrue("按锁屏钟锚点取视图", body(stage(), "syncLockClockHidden").contains("findLockClock(stage)"))
        assertTrue("只还原仍为 0 的那颗", body(stage(), "syncLockClockHidden").contains("if (clock.alpha == 0f) clock.alpha = origin"))
        assertFalse("不许起定时器", hide.contains("postDelayed"))
        assertFalse("不许轮询", Regex("while\\s*\\(").containsMatchIn(hide))
    }

    /** 清账前必须逐项还原：当前视图找不到时也不许把锁屏钟 alpha 留在 0。 */
    @Test
    fun lockClockRestoreNeverLeaksOnClear() {
        val s = stage()
        val restore = body(s, "restoreSystemClocksForV2")
        assertTrue("收尾走逐项还原", restore.contains("restored += restoreHiddenLockClocks()"))
        val helper = body(s, "restoreHiddenLockClocks")
        assertTrue("遍历账本", helper.contains("for ((clock, origin) in hiddenLockClocks)"))
        assertTrue("只还原仍为 0 的", helper.contains("if (clock.alpha == 0f)"))
        assertTrue("还原原透明度", helper.contains("clock.alpha = origin"))
        assertTrue("还原后清账", helper.contains("hiddenLockClocks.clear()"))
        val sync = body(s, "syncLockClockHidden")
        assertTrue("强制还原同样逐项还原", sync.contains("if (forceRestore) restoreHiddenLockClocks()"))
        assertFalse("不许静默清账", sync.contains("hiddenLockClocks.clear()"))
    }

    @Test
    fun lockClockRestoredOnTeardown() {
        val s = stage()
        val hits = Regex("syncLockClockHidden\\(layer, active = false, forceRestore = true\\)").findAll(s).count()
        assertTrue("解挂与热重载撤层都要还原，实际 $hits", hits >= 2)
    }

    /**
     * 系统进 AOD 定态会把锁屏钟淡回可见：压回必须挂在绘制前回调上（系统一露头即清零），
     * 不许用延迟任务猜时机 —— 实测固定 2.5s 补压会漏出近两秒双钟。
     */
    @Test
    fun lockClockGuardIsEventDriven() {
        val b = body(stage(), "installLockClockGuard")
        assertTrue("挂绘制前回调", b.contains("addOnPreDrawListener"))
        assertTrue("每帧就地压回", b.contains("hideLockClock(clock)"))
        assertTrue("换实例按 id 重取", b.contains("isAttachedToWindow"))
        assertFalse("不许定时器", b.contains("postDelayed"))
        assertFalse("不许轮询", Regex("while\\s*\\(").containsMatchIn(b))
        assertFalse("不许 sleep", b.contains("Thread.sleep"))
        assertTrue("撤层解挂回调", body(stage(), "removeLockClockGuard").contains("removeOnPreDrawListener"))
        assertTrue("还原链先解挂", body(stage(), "syncLockClockHidden").contains("removeLockClockGuard(layer)"))
    }
}
