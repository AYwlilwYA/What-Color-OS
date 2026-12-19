package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 自绘钟几何参与原生锁屏布局的接线契约。 */
class KeyguardClockLayoutContractTest {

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

    @Test
    fun bridgeStaysPureJvm() {
        val src = read("src/main/kotlin/com/coloros16/liquidglass/engine/ClockLayoutBridge.kt")
        assertTrue("几何桥不得引用 android", !src.contains("import android."))
        assertTrue("必须提供发布", src.contains("fun publish("))
        assertTrue("必须提供交回", src.contains("fun clear()"))
        assertTrue("必须提供消费方门控", src.contains("fun isLayoutFollowing()"))
    }

    @Test
    fun layerPublishesDrawnGeometryAndClearsOnHandBack() {
        val src = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt")
        assertTrue("绘制后必须发布几何", src.contains("ClockLayoutBridge.publish("))
        val bind = body(src, "bindSelfClock")
        assertTrue(
            "交回系统钟必须清桥",
            bind.contains("if (clock == null) {") && bind.contains("releaseLockLayout()"),
        )
        val release = body(src, "release")
        assertTrue("撤层必须清桥", release.contains("releaseLockLayout()"))
        assertTrue("只清本层", body(src, "releaseLockLayout").contains("ClockLayoutBridge.clear(layoutOwner)"))
        assertTrue("脱离窗口清桥", body(src, "onDetachedFromWindow").contains("releaseLockLayout()"))
        val draw = body(src, "drawSelfClock")
        assertTrue("发布必须在绘制入口", draw.contains("ClockLayoutBridge.publish("))
        assertTrue("只有锁屏面才允许参与锁屏布局", draw.contains("surface == SceneState.LOCK"))
        assertTrue("通知区底边变化请求重排", draw.contains("KeyguardClockLayoutHook.requestLayout(this)"))
    }

    @Test
    fun safeLineOnlyFallsBackWhenLayoutNotFollowing() {
        val src = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt")
        val sync = body(src, "syncSelfClock")
        assertTrue("安全线必须被布局跟随门控", sync.contains("!ClockLayoutBridge.isLayoutFollowing()"))
        assertTrue("兜底安全线必须保留", sync.contains("lockNotifSafeTop(layer)"))
        val lockNotif = body(src, "lockNotifSafeTop")
        assertTrue("兜底实现不得删除", lockNotif.isNotEmpty())
    }

    @Test
    fun hookTargetsNativeLayoutControlSources() {
        val src = read("src/main/kotlin/com/coloros16/liquidglass/hook/KeyguardClockLayoutHook.kt")
        assertTrue("C16 唯一几何来源", src.contains("getStyleClockBottomPositionForNotification"))
        assertTrue("C15 两个 padding 入口", src.contains("stackScrollerPaddingExpanded"))
        assertTrue("C15 通知可用高度入口", src.contains("getLockscreenNotifPadding"))
        assertTrue("bypass 分支必须透传", src.contains("mBypassEnabled"))
        assertTrue("分屏分支必须透传", src.contains("mIsSplitShade"))
        assertTrue("只读桥的当前值", src.contains("ClockLayoutBridge.isActive()"))
        assertTrue("息屏面必须挡在布局外", src.contains("ClockLayoutBridge.isLockFace()"))
        assertTrue("必须读自绘钟底边", src.contains("ClockLayoutBridge.bottomPx()"))
        assertTrue("C15 通知 padding 用绝对底边（与原生同分支）", src.contains("return bottom"))
        assertTrue("日志必须带原生原值", src.contains("original="))
        assertTrue("装成后登记消费方", src.contains("ClockLayoutBridge.setConsumerAvailable(true)"))
        assertTrue("系统实际消费后确认", src.contains("ClockLayoutBridge.markConsumed()"))
        assertTrue("原生通知面板口径", src.contains("positionClockAndNotifications"))
        assertTrue("主线程合并请求", src.contains("if (pending ||") && src.contains("main.post {"))
        assertTrue("不得轮询", !src.contains("while (") && !src.contains("Thread.sleep"))
    }

    @Test
    fun hookIsInstalledInSystemUiEntry() {
        val src = read("src/main/kotlin/com/coloros16/liquidglass/entry/XposedEntry.kt")
        assertTrue("入口必须装载", src.contains("KeyguardClockLayoutHook"))
    }
}
