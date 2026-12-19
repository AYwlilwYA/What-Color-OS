package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 桌面文件夹玻璃：退化几何守卫、页面滚动信号、开合动画落位补录的源码契约。
 *
 * 动画期 getGlobalVisibleRect 会给出窄条/屏外矩形，覆盖完整映射后玻璃按错误采样窗录制；
 * 帧回调静止 6 帧即停，之后没有任何重录触发点，错误几何会一直留到下一次重绘。
 */
class LauncherFolderRegionContractTest {

    private val src: String by lazy {
        File("../app/src/main/kotlin/com/coloros16/liquidglass/hook/LauncherHook.kt").readText()
    }

    private fun fnBody(name: String): String {
        val marker = "private fun $name("
        assertTrue("源码缺少 $name", src.contains(marker))
        return src.substringAfter(marker).substringBefore("\n    }")
    }

    @Test
    fun degenerateGuardRunsBeforeMapWrite() {
        val body = fnBody("registerBlurRegion")
        val guard = body.indexOf("isDegenerateRegion(region, bw, bh)")
        val write = body.indexOf("screenRegionMap[key] = RegionEntry(")
        assertTrue("守卫必须存在", guard >= 0)
        assertTrue("守卫必须在写表之前：guard=$guard write=$write", write > guard)
    }

    @Test
    fun degenerateRegionKeepsPreviousMapping() {
        val body = fnBody("registerBlurRegion")
        val block = body.substringAfter("if (isDegenerateRegion(region, bw, bh)) {")
            .substringBefore("\n        }")
        assertTrue("已有映射时必须保留而非覆盖", block.contains("previous == null"))
        assertTrue("保留路径必须重新武装运动追踪", block.contains("motionIdleFrames = 0"))
        assertTrue("保留路径不得写表", !block.contains("screenRegionMap[key] ="))
    }

    @Test
    fun degenerateRegionMeasuresScreenVisibleArea() {
        val body = fnBody("isDegenerateRegion")
        assertTrue("必须按屏幕裁剪", body.contains("displayMetrics"))
        assertTrue("必须取屏内交集",
            body.contains("maxOf(region.left") && body.contains("minOf(region.right"))
        assertTrue("面积比必须走可读常量", body.contains("REGION_MIN_VISIBLE_AREA_RATIO"))
    }

    @Test
    fun changedRegistrationRearmsMotionTrackerOnlyOnce() {
        val body = fnBody("registerBlurRegion")
        val steady = body.substringAfter("previous.region == region").substringBefore("screenRegionMap[key] = RegionEntry(")
        assertTrue("相同位置重复绘制必须直接返回", steady.contains("previous.lastSeenMs =") && steady.contains("return"))
        assertTrue("同一位置重复绘制不得重启跟帧", !steady.contains("kickMotionTracker()"))
        val tail = body.substringAfter("screenRegionMap[key] = RegionEntry(")
        assertTrue("新登记和几何变化必须清零静止计数", tail.contains("motionIdleFrames = 0"))
        assertTrue("新登记和几何变化必须重新武装", tail.contains("kickMotionTracker()"))
    }

    @Test
    fun wallpaperOffsetSignalRearmsAndInvalidates() {
        val hook = fnBody("mountWallpaperOffsets")
        val signal = hook.indexOf("onWallpaperOffsetSignal(x, y)")
        val assign = hook.indexOf("wallpaperOffsetX = x")
        assertTrue("offset 信号必须存在", signal >= 0)
        assertTrue("offset 信号必须先于视差赋值：signal=$signal assign=$assign", assign > signal)
        val body = fnBody("onWallpaperOffsetSignal")
        assertTrue("仅在变化时处理", body.contains("if (!changed) return"))
        assertTrue("必须回主线程重新武装",
            body.contains("motionIdleFrames = 0") && body.contains("kickMotionTracker()"))
        assertTrue("必须触发重录", body.contains("postInvalidateRegistered()"))
        assertTrue("高频 offset 必须节流", body.contains("SCROLL_INVALIDATE_MIN_INTERVAL_MS"))
    }

    @Test
    fun folderSettleInvalidateScheduledAfterZoomAnimation() {
        val body = fnBody("handleWallpaperZoomCommand")
        val fastPath = body.substringBefore("val durRaw")
        assertTrue("起止相等分支也要补录", fastPath.contains("scheduleFolderSettleInvalidate"))
        assertTrue("动画结束必须补录（时长+余量）",
            body.contains("scheduleFolderSettleInvalidate(durationMs + FOLDER_SETTLE_INVALIDATE_MS)"))
        val sched = fnBody("scheduleFolderSettleInvalidate")
        assertTrue("重复调度必须先撤旧回调", sched.contains("removeCallbacks(folderSettleInvalidate)"))
        assertTrue("必须延迟执行", sched.contains("postDelayed(folderSettleInvalidate"))
    }

    @Test
    fun scrollTrackingReattachesOnNewViewTree() {
        val body = fnBody("ensureScrollTracking")
        assertTrue("按 VTO 实例去重", body.contains("scrollTrackingVtos.containsKey(vto)"))
        assertTrue("死树不得挂监听", body.contains("!vto.isAlive"))
        assertTrue("挂上后必须登记实例", body.contains("scrollTrackingVtos[vto] = true"))
        assertTrue("滚动必须重新武装",
            body.contains("motionIdleFrames = 0") && body.contains("kickMotionTracker()"))
    }

    @Test
    fun overflowNeverDiscardsActiveMapAndCaptureCallbacksDoNotPoll() {
        assertTrue(!src.contains("screenRegionMap.clear()"))
        assertTrue(!src.contains("shaderOwnerSet.clear()"))
        assertTrue(!src.contains("postDelayed({ kickMotionTracker()"))
        assertTrue(src.contains("vto.addOnWindowFocusChangeListener"))
        assertTrue(src.contains("if (prev == null) scheduleFolderSettleInvalidate(200L)"))
    }
}
