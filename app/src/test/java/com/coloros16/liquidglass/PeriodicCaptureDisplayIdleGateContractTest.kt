package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 周期抓屏的熄屏 / 息屏显示（Dozing）门控契约。
 *
 * 真实现象：静态 AOD 期间每 ~33ms 入队一次整屏抓屏（contentChange=false、force=false），
 * SystemUI 进程 CPU ~111%；关模块同场景 1.5%。钉的是意图：屏幕不可交互时不抓屏、
 * 不让瞬态场景判定抬成高频、亮屏立即恢复。
 */
class PeriodicCaptureDisplayIdleGateContractTest {

    private fun hook(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/BlurDrawHook.kt",
    ).readText()

    private fun probeBlock(src: String): String {
        val fn = src.indexOf("private fun isDisplayIdleForCapture()")
        assertTrue("熄屏判定函数必须在", fn >= 0)
        return src.substring(fn, minOf(src.length, fn + 2600))
    }

    private fun runnableBlock(src: String): String {
        val fn = src.indexOf("private val periodicCaptureRunnable")
        assertTrue("周期抓屏 Runnable 必须在", fn >= 0)
        return src.substring(fn, minOf(src.length, fn + 6000))
    }

    @Test
    fun probeCoversScreenOffAndDoze() {
        val block = probeBlock(hook())
        assertTrue("必须读 PowerManager 交互态", block.contains("POWER_SERVICE"))
        assertTrue("必须读 isInteractive", block.contains("isInteractive"))
        assertTrue("必须识别 STATE_DOZE（息屏显示）", block.contains("STATE_DOZE"))
        assertTrue("必须识别 STATE_DOZE_SUSPEND", block.contains("STATE_DOZE_SUSPEND"))
        assertTrue("必须识别 STATE_OFF", block.contains("STATE_OFF"))
        assertTrue("必须走 TTL 缓存（每 tick 不得打 Binder）", block.contains("DISPLAY_IDLE_STATE_CACHE_MS"))
    }

    @Test
    fun probeFailureKeepsCapturing() {
        val block = probeBlock(hook())
        assertTrue(
            "context 取不到时必须保守返回 false（继续抓屏）",
            Regex("if \\(ctx == null\\) \\{\\s*false").containsMatchIn(block),
        )
        assertTrue("探测异常必须保守返回 false 并留诊断日志", block.contains("fallback false"))
    }

    @Test
    fun idleGatePrecedesForceSceneAndSkipsCapture() {
        val block = runnableBlock(hook())
        val idleCheck = block.indexOf("val displayIdle = isDisplayIdleForCapture()")
        val skip = block.indexOf("if (displayIdle) {")
        val force = block.indexOf("forceCaptureScene = isHeadsUpHostActive()")
        assertTrue("必须先取熄屏态", idleCheck >= 0)
        assertTrue("熄屏判定必须先于锁屏分支", skip in (idleCheck + 1) until force)
        assertTrue("熄屏判定必须先于 forceCaptureScene（AOD 通知宿主可能误点亮瞬态场景）", force > skip)
        val skipBody = block.substring(skip, block.indexOf("} else if (isKeyguardLockedNow()", skip))
        assertFalse("熄屏分支内不得整屏抓屏", skipBody.contains("triggerBackgroundCapture"))
        assertFalse("熄屏分支内不得区域抓屏", skipBody.contains("triggerRegionCapture"))
        assertTrue(
            "熄屏时不得抬成高频续跑",
            block.contains("kickPeriodicCapture((forceCaptureScene || preAgsShadeCapture) && !displayIdle)"),
        )
        assertTrue("锁屏跳过分支必须保留", block.contains("isKeyguardLockedNow() && !isHeadsUpHostActive() && !panelExpansionActive"))
    }

    @Test
    fun idleRunsLongIntervalAndWakeRestartsImmediately() {
        val src = hook()
        val kick = src.indexOf("private fun kickPeriodicCapture(")
        assertTrue("kickPeriodicCapture 必须在", kick >= 0)
        val kblock = src.substring(kick, minOf(src.length, kick + 1600))
        assertTrue(
            "熄屏时必须走长间隔（不得按即时/强制速率空转）",
            kblock.contains("isDisplayIdleForCapture() -> DISPLAY_IDLE_CAPTURE_INTERVAL_MS"),
        )
        // 字段声明与广播内赋值同形，取最后一处（广播接收器在文件后段）
        val inv = src.lastIndexOf("cachedDisplayIdleAt = 0L")
        assertTrue("亮灭屏广播必须失效熄屏缓存", inv >= 0)
        val tail = src.substring(inv, minOf(src.length, inv + 1600))
        assertTrue("亮屏必须重排已 post 的周期任务", tail.contains("removeCallbacks(periodicCaptureRunnable)"))
        assertTrue("亮屏必须立即重启周期抓屏", tail.contains("kickPeriodicCapture()"))
        assertTrue("亮屏必须补一帧新鲜背景（熄屏期快照已冻结）", tail.contains("triggerBackgroundCapture(contentChange = false)"))
    }

    @Test
    fun idleIntervalIsConservativeAndBounded() {
        val src = hook()
        val m = Regex("private const val DISPLAY_IDLE_CAPTURE_INTERVAL_MS = (\\d+)L").find(src)
        assertTrue("熄屏兜底间隔常量必须存在", m != null)
        val v = m!!.groupValues[1].toLong()
        assertTrue("不得短于 500ms（否则退化成高频空转）", v >= 500L)
        assertTrue("不得长于 5000ms（亮屏广播缺失时恢复过慢）", v <= 5000L)
    }

    @Test
    fun hiddenIslandStopsAndCanResumeOnRedraw() {
        val src = hook()
        val block = runnableBlock(src)
        assertTrue(block.contains("isPowerSaveGlassOff() || !hasPeriodicHost()"))
        assertTrue(src.contains("!view.isShown || view.windowVisibility != View.VISIBLE"))
        assertTrue(src.contains("view === SeedlingIslandWindow.islandRootView() && islandNeedsCapture()"))
        assertTrue(src.contains("!periodicCapturePosted && consumesPeriodicBackground(view)"))
        val island = File("src/main/kotlin/com/coloros16/liquidglass/hook/SeedlingIslandWindow.kt").readText()
        assertTrue(island.contains("v.bodyAlpha > 0.01f && !recallOnlyMode"))
        assertTrue(island.contains("isIslandVisible() && SeedlingTakeoverHook.takeoverGlassEnabled()"))
    }

    @Test
    fun islandReusesNotificationSchedulerAndMovesEvenOnSolidBackground() {
        val src = hook()
        assertFalse(src.contains("islandRegionCaptureRunning"))
        assertTrue(src.contains("islandNeedsCapture() && CapturePolicy.regionCaptureExperimentalEnabled()"))
        assertTrue(src.contains("island -> CapturePolicy.transientCaptureIntervalMs()"))
        assertTrue(src.contains("!island || regionSnapshot == null || hasPeriodicHost(excludeIsland = true)"))
        assertTrue(src.contains("regionSnapshot?.region == bg.region"))
    }
}
