package com.coloros16.liquidglass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 锁屏自绘时钟不得压住通知。
 *
 * 主通道 = 布局 hook 让系统按自绘钟几何排通知（见 `KeyguardClockLayoutContractTest`）；
 * 兜底通道 = 读通知容器位置作安全线并把时钟块底边夹在它上方，只在布局未跟随时启用。
 */
class LockNotifSafeLineContractTest {

    private val layer = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt",
    ).readText()

    private val stage = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt",
    ).readText()

    @Test
    fun layerExposesSafeLineBinding() {
        assertTrue("安全线字段", layer.contains("private var notifSafeTopPx = 0f"))
        assertTrue("绑定入口", layer.contains("fun bindNotifSafeTop(topPx: Float)"))
        assertTrue("变化才重绘", layer.contains("if (next == notifSafeTopPx) return"))
    }

    @Test
    fun clockClampedAboveNotificationOnlyOnLockStill() {
        assertTrue(
            "只在锁屏静止帧夹紧",
            layer.contains("if (surface == SceneState.LOCK)") &&
                layer.contains("!lockLayoutTransition && notifSafeTopPx > 0f && !ClockLayoutBridge.isLayoutFollowing()"),
        )
        assertTrue("底边越过才上移", layer.contains("if (blockBottom > notifSafeTopPx) cy -= blockBottom - notifSafeTopPx"))
        assertTrue("安全线和通知布局共用块高", layer.contains("val blockBottom = cy + lockHalf"))
    }

    @Test
    fun stageReadsNotificationContainerTop() {
        assertTrue("读通知容器", stage.contains("private fun lockNotifSafeTop(") && stage.contains("findLockNotifications(layer)"))
        assertTrue("屏幕坐标换算", stage.contains("getLocationOnScreen(notifLoc)") && stage.contains("getLocationOnScreen(layerLoc)"))
        assertTrue("读取通知堆栈真实留白", stage.contains("getMethod(\"getTopPadding\")"))
        assertTrue("获取失败回退内边距", stage.contains("?: notif.paddingTop"))
        assertTrue("带内边距", stage.contains("notifLoc[1] + stackPadding - layerLoc[1]"))
        assertTrue("有诊断日志", stage.contains("lock-notif-safe top="))
    }

    @Test
    fun safeLineOnlyBoundOnLockStill() {
        assertTrue(
            "锁屏静止才绑",
            stage.contains("state == SceneState.LOCK && edge == null && driveSystemViews"),
        )
        assertTrue(
            "布局已跟随时不再绑（安全线只作兜底）",
            stage.contains("!ClockLayoutBridge.isLayoutFollowing()"),
        )
        assertTrue("AOD/转场绑 0", stage.contains("layer.bindNotifSafeTop(safeTop)"))
    }

    @Test
    fun clampMathMatchesHandComputation() {
        // 手算：底边 = cy + fontPx*0.75；安全线 800、fontPx 200、cy 700 ⇒ 底边 850，上移 50。
        val fontPx = 200f
        val safe = 800f
        var cy = 700f
        val blockBottom = cy + fontPx * 0.75f
        if (blockBottom > safe) cy -= blockBottom - safe
        assertEquals(650f, cy, 0.01f)
        // 不越过时不动。
        cy = 500f
        val bottom2 = cy + fontPx * 0.75f
        if (bottom2 > safe) cy -= bottom2 - safe
        assertEquals(500f, cy, 0.01f)
    }

    @Test
    fun safeLineZeroDisablesClamp() {
        assertFalse("0 表示未知不启用", layer.contains("notifSafeTopPx >= 0f &&"))
    }
}
