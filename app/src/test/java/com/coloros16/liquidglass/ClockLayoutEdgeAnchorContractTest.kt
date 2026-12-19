package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.edit.ClockLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 唤醒首个布局不得拿息屏几何：锁屏边内按锁屏终态锚点发布底边。
 *
 * 证据：`_logs/2026-12-05-043653-p0c4-r2-wake.log` 54.292 边内首帧布局 bottom=1244（息屏姿态），
 * 边末 00.017 才回落 498；修复后边内发布 498，通知排布不随逐帧姿态漂移。
 */
class ClockLayoutEdgeAnchorContractTest {

    private val layer = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt",
    ).readText()

    private val stage = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt",
    ).readText()

    @Test
    fun layerKeepsLockTargetAnchor() {
        assertTrue("锚点字段", layer.contains("private var lockLayoutAnchor: ClockAnchor? = null"))
        assertTrue("绑定入口", layer.contains("fun bindLockLayoutAnchor(anchor: ClockAnchor?, offsetY: Float, transition: Boolean)"))
        assertTrue("NaN 视为未启用", layer.contains("private fun sameFloat(a: Float, b: Float)"))
    }

    @Test
    fun edgePublishesLockTargetNotPose() {
        assertTrue(
            "只在锁屏面边内替换",
            layer.contains("if (surface == SceneState.LOCK)") &&
                layer.contains("if (lockLayoutTransition) lockLayoutAnchor else null"),
        )
        assertTrue("按锚点字号换算", layer.contains("ClockLayout.fontPx(w, h, target.scale)"))
        assertTrue(
            "发布锁屏底边",
            layer.contains("ClockLayoutBridge.publish(lockCy - lockHalf, lockCy + lockHalf, true, layoutOwner)"),
        )
    }

    @Test
    fun settledStillPublishesRealPose() {
        assertTrue(
            "静止帧仍发布真实姿态",
            layer.contains("val lockCy = if (target != null) (target.centerY + lockLayoutOffset) * h else cy") &&
                layer.contains("anchor?.stretchY ?: clock.stretchY"),
        )
    }

    @Test
    fun handbackClearsAnchor() {
        assertTrue("交回清锚点", layer.substringAfter("if (clock == null) {").trimStart().startsWith("lockLayoutAnchor = null"))
        assertTrue("释放清锚点", layer.substringAfter("selfClock = null").substringBefore("releaseLockLayout()").contains("lockLayoutAnchor = null"))
    }

    @Test
    fun stageBindsComposedLockAnchorOnLockFace() {
        assertEquals(
            "两条自绘钟入口都绑",
            3,
            stage.split("bindEdgeAnchors(layer, surface, edge)").size,
        )
        assertTrue("按锁屏锚点取值", stage.contains("machine.anchorOf(SceneState.LOCK)"))
        assertTrue("锁屏面与到达锁屏的幕布都绑定", stage.contains("surface == EditSurface.LOCK || edge?.to == SceneState.LOCK"))
        assertTrue("边末计入静态编辑偏移", stage.contains("layer.bindLockLayoutAnchor(lock, clockElementOffset(EditSurface.LOCK).dy, edge != null)"))
    }

    @Test
    fun portraitEdgeStartsFromOfficialPosition() {
        assertTrue("起点锚点入口", layer.contains("fun bindAodStartAnchor(centerX: Float, centerY: Float, scale: Float)"))
        assertTrue(
            "只在人像款从息屏起跑时接起点",
            layer.contains("portraitStyle && edge != null && edge.from == SceneState.AOD"),
        )
        assertTrue("按同一时钟曲线衰减", layer.contains("SystemSceneMotion.clockCurve(edge).map(worldT.coerceIn(0f, 1f))"))
        assertTrue(
            "人像款起点按息屏终态（含漂移）量取",
            stage.contains("edge != null && worldSpec()?.portrait == true && machine.hasAnchor(SceneState.AOD)") &&
                stage.contains("(aod.centerY + drift)"),
        )
    }

    @Test
    fun lockBottomMatchesRecordedSettledValue() {
        // 实测（r2 静止锁屏）：font=174.1 cy=368.3 ⇒ 底边 498；边内按锚点发布必须得到同一个值。
        val font = ClockLayout.fontPx(1080f, 2376f, 0.62f)
        val bottom = 0.155f * 2376f + font * 0.75f
        assertEquals(174.1f, font, 0.1f)
        assertEquals(498, bottom.toInt())
    }
}
