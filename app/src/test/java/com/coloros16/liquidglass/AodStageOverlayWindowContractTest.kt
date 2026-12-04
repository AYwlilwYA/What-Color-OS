package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 锁屏→桌面独立舞台窗口：锁屏面板在解锁瞬间整窗销毁，层必须挂到不随面板销毁的窗口上。
 *
 * 真机取证：解锁中间帧 `NotificationShade` 的 `mHasSurface=false` / `mViewVisibility=0x4`，
 * 挂在上面的自绘层零绘制；同刻 `STATUS_BAR_SUB_PANEL`（base 181000）仍可见。
 */
class AodStageOverlayWindowContractTest {

    private fun stage(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()

    @Test
    fun lockToHomeUsesDedicatedWindow() {
        val src = stage()
        assertTrue(
            "锁屏→桌面必须走独立窗口挂载，不能挂锁屏面板根",
            src.contains("edge == TransitionEdge.LOCK_TO_HOME && mountOverlayStage(edge, root.context)"),
        )
        assertTrue(
            "独立窗口挂载失败要回落锁屏根，不能把这条边整条丢掉",
            src.contains("logThrottled(\"stage-overlay-unavailable\""),
        )
        assertTrue(
            "已挂在锁屏面板上的层要搬到独立窗口（面板这条边会被整窗销毁）",
            src.contains("migrateToOverlayStage(edge)"),
        )
    }

    @Test
    fun overlayWindowIsSystemUiSubPanel() {
        val src = stage()
        assertTrue("窗口层要高于通知面板（2017=STATUS_BAR_SUB_PANEL，base 181000）",
            src.contains("OVERLAY_WINDOW_TYPE = 2017"))
        assertTrue("窗口不许抢焦点/触摸，否则上滑手势被吃掉",
            src.contains("FLAG_NOT_FOCUSABLE") && src.contains("FLAG_NOT_TOUCHABLE"))
        assertTrue("要全屏铺满并支持硬件加速",
            src.contains("FLAG_LAYOUT_IN_SCREEN") && src.contains("FLAG_HARDWARE_ACCELERATED"))
        assertTrue("底色必须透明，否则会盖住真桌面", src.contains("PixelFormat.TRANSLUCENT"))
    }

    @Test
    fun overlayFadesOnlyAtTail() {
        val src = stage()
        assertTrue(
            "淡出必须走 engine 策略（数值由 StageOverlayFadePolicyTest 钉住）",
            src.contains("StageOverlayFadePolicy.alpha(edge, params.t, sceneLayers.homeAlpha)"),
        )
        assertTrue("淡出必须落在层内内容上", src.contains("layer.bindContentAlpha(fade)"))
        assertTrue("窗口本身保持不透明，否则自绘钟跟着一起淡没",
            src.contains("if (overlay.alpha != 1f) overlay.alpha = 1f"))
        val policy = File("src/main/kotlin/com/coloros16/liquidglass/engine/StageOverlayFadePolicy.kt").readText()
        assertTrue("内容段走完才淡", policy.contains("TAIL_START = 0.72f"))
        assertTrue(
            "淡出必须在边结束前完成（落位帧会切回锁屏静止态，淡不完会闪一帧锁屏）",
            policy.contains("TAIL_END = 0.96f"),
        )
    }

    @Test
    fun overlayRemovedWhenEdgeEnds() {
        val src = stage()
        assertTrue("边跑完要撤窗口（下一轮消息撤，帧内不摘层）",
            src.contains("scheduleOverlayRemoval(\"edge-done\")"))
        assertTrue("热重载要先撤独立窗口", src.contains("removeOverlayStage(\"hot-reload\")"))
        assertTrue("旧代次窗口按 tag 认出来整窗摘掉", src.contains("root.tag == OVERLAY_TAG"))
    }

    @Test
    fun stageMountRunsOnMainThread() {
        val src = stage()
        assertTrue(
            "边通知来自 SystemUIBg 工作线程，窗口操作必须回主线程（工作线程没有 Looper，addView 直接抛）",
            src.contains("private fun postToMainIfNeeded"),
        )
        assertTrue(src.contains("if (postToMainIfNeeded { noteSystemEdge(edge) }) return"))
        assertTrue(src.contains("if (postToMainIfNeeded { prepareLockStage(edge) }) return"))
        assertTrue(src.contains("if (postToMainIfNeeded { playSystemEdge(edge) }) return"))
        assertTrue(src.contains("if (postToMainIfNeeded { removeOverlayStage(reason) }) return"))
    }

    @Test
    fun overlayPathIsEventDriven() {
        val src = stage()
        val start = src.indexOf("private fun mountOverlayStage")
        assertTrue("独立窗口实现必须在源码里", start > 0)
        val next = src.indexOf("\n    private fun ", start + 1)
        val block = src.substring(start, if (next > start) next else src.length)
        assertFalse("禁止 sleep 轮询", block.contains("Thread.sleep"))
        assertFalse("禁止定时器轮询", block.contains("postDelayed"))
        assertFalse("禁止忙等", block.contains("while (true)"))
    }
}
