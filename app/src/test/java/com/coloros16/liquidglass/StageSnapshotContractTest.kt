package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ClockAnchor
import com.coloros16.liquidglass.engine.ClockPose
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.StageRenderSnapshot
import com.coloros16.liquidglass.engine.StageSnapshotEvaluator
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 唯一渲染输入契约：V2 幕布从 [StageRenderSnapshot] 读参数，不得再写死动态开关/自转/混色。
 */
class StageSnapshotContractTest {

    private val controller = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/v2/AodStageV2Controller.kt",
    ).readText()

    private val stage = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt",
    ).readText()

    private val preview = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt",
    ).readText()

    private val snapshotSource = File(
        "src/main/kotlin/com/coloros16/liquidglass/engine/StageRenderSnapshot.kt",
    ).readText()

    @Test
    fun curtainRenderHasNoHardcodedStyleParams() {
        val body = controller.substring(
            controller.indexOf("private fun render(edge: TransitionEdge, t: Float)"),
            controller.indexOf("private fun currentStyleId()"),
        )
        assertFalse("不得写死自转角", body.contains("spinDeg = 0f"))
        assertFalse("不得写死动态开关", body.contains("allowDynamic = false"))
        assertFalse("不得写死混色", body.contains("colorMix = 0f"))
    }

    @Test
    fun curtainRenderConsumesSnapshot() {
        assertTrue("世界层走快照入口", controller.contains("AodStageHook.applyV2World(layer, edge, t, snapshot)"))
        assertTrue(
            "时钟姿态进快照",
            controller.contains("AodStageHook.applyV2Clock(layer, edge, t, layers.aodClockScale, snapshot)"),
        )
        assertTrue("内容层透明度读快照", controller.contains("layer.bindContentAlpha(snapshot.contentAlpha)"))
        assertTrue("基础字段装配", controller.contains("StageSnapshotEvaluator.fillWorld("))
    }

    @Test
    fun clockBindsFromSnapshotOnly() {
        val body = stage.substring(
            stage.indexOf("fun applyV2Clock("),
            stage.indexOf("fun applyV2World("),
        )
        assertTrue("姿态写进快照", body.contains("StageSnapshotEvaluator.fillClock(snapshot, pose)"))
        assertTrue(
            "自绘钟从快照绑定",
            body.contains("syncSelfClockFromSnapshot(layer, surface, clockStateOf(surface, edge), snapshot.clock, edge, t)"),
        )
        assertFalse("幕布不得直接绑锚点对象", body.contains("syncSelfClock(layer, surface"))
    }

    @Test
    fun worldEntryReadsSnapshotFields() {
        val body = stage.substring(
            stage.indexOf("fun applyV2World("),
            stage.indexOf("fun applyV2Effect("),
        )
        assertTrue("动态开关写真值", body.contains("displayEntry().allowDynamic"))
        assertTrue("自转角写真值", body.contains("lensSpin(motion, dynamic, lens, edge.to, boundEdge, t, window)"))
        assertTrue("混色写真值", body.contains("motion.colorMix"))
        assertTrue("渲染读快照自转", body.contains("snapshot.spinDeg"))
        assertTrue("渲染读快照动态", body.contains("snapshot.allowDynamic"))
        assertTrue("渲染读快照混色", body.contains("snapshot.colorMix"))
        assertTrue("渲染读快照缩放", body.contains("snapshot.wallpaperScale"))
    }

    @Test
    fun fillWorldCopiesLayerSample() {
        val out = StageRenderSnapshot()
        val layers = SystemSceneMotion.Layers().apply {
            wallpaperScale = 1.1f
            aodAlpha = 0.8f
            dim = 0.42f
        }
        StageSnapshotEvaluator.fillWorld(
            out, "aod.sail", SceneState.AOD, TransitionEdge.LOCK_TO_AOD, 0.5f, layers, 0.6f, 1.05f,
        )
        assertEquals("aod.sail", out.styleId)
        assertEquals(SceneState.AOD, out.state)
        assertEquals(TransitionEdge.LOCK_TO_AOD, out.edge)
        assertEquals(0.5f, out.t, 0f)
        assertEquals(0.8f, out.aodAlpha, 0f)
        assertEquals(0.42f, out.dim, 0f)
        assertEquals(0.6f, out.contentAlpha, 0f)
        assertEquals(1.05f, out.wallpaperScale, 0f)
    }

    @Test
    fun fillWorldStateCarriesRealValues() {
        val out = StageRenderSnapshot()
        StageSnapshotEvaluator.fillWorldState(out, allowDynamic = true, spinDeg = 37.5f, colorMix = 0.6f)
        assertTrue(out.allowDynamic)
        assertEquals(37.5f, out.spinDeg, 0f)
        assertEquals(0.6f, out.colorMix, 0f)
    }

    @Test
    fun fillClockCopiesPoseAndResetsOnNull() {
        val out = StageRenderSnapshot()
        val pose = ClockAnchor(
            centerX = 0.31f, centerY = 0.22f, scale = 0.8f, alpha = 0.9f,
            rotationDeg = -3f, stretchX = 1.2f, stretchY = 0.9f,
            tiltX = 4f, tiltY = -2f, perspective = 1.8f,
        )
        StageSnapshotEvaluator.fillClock(out, pose)
        assertEquals(0.31f, out.clock.centerX, 0f)
        assertEquals(0.22f, out.clock.centerY, 0f)
        assertEquals(0.8f, out.clock.scale, 0f)
        assertEquals(0.9f, out.clock.alpha, 0f)
        assertEquals(-3f, out.clock.rotationDeg, 0f)
        assertEquals(1.2f, out.clock.stretchX, 0f)
        assertEquals(0.9f, out.clock.stretchY, 0f)
        assertEquals(4f, out.clock.tiltX, 0f)
        assertEquals(-2f, out.clock.tiltY, 0f)
        assertEquals(1.8f, out.clock.perspective, 0f)

        StageSnapshotEvaluator.fillClock(out, null)
        assertEquals(0.5f, out.clock.centerX, 0f)
        assertEquals(0f, out.clock.alpha, 0f)
        assertNull(out.edge)
    }

    @Test
    fun snapshotReuseDoesNotLeakPreviousFrame() {
        val out = StageRenderSnapshot()
        StageSnapshotEvaluator.fillWorldState(out, allowDynamic = true, spinDeg = 12f, colorMix = 0.4f)
        out.reset()
        assertFalse(out.allowDynamic)
        assertEquals(0f, out.spinDeg, 0f)
        assertEquals(0f, out.colorMix, 0f)
        assertEquals(1f, out.contentAlpha, 0f)
    }

    @Test
    fun previewConsumesSameSnapshot() {
        assertTrue("预览持有同一快照", preview.contains("private val snapshot = StageRenderSnapshot()"))
        assertTrue(
            "分层同源",
            preview.contains("private val layers: SystemSceneMotion.Layers get() = snapshot.layers"),
        )
        assertTrue(
            "转场参数同源",
            preview.contains("private val params: TransitionParams get() = snapshot.params"),
        )
        assertTrue("帧装配走同一求值器", preview.contains("StageSnapshotEvaluator.fillWorld("))
        assertTrue(
            "动态状态进快照",
            preview.contains(
                "StageSnapshotEvaluator.fillWorldState(snapshot, allowAodDynamic, lensTransitionAngle, aodMotion.colorMix)",
            ),
        )
        assertTrue(
            "时钟姿态进快照",
            preview.contains("StageSnapshotEvaluator.fillClock(snapshot, clockMachine.pose)"),
        )
        assertTrue("时钟绘制读快照", preview.contains("val pose = snapshot.clock"))
    }

    @Test
    fun deviceCurtainSharesSnapshotContainers() {
        assertTrue(
            "分层同源",
            controller.contains("private val layers: SystemSceneMotion.Layers get() = snapshot.layers"),
        )
        assertTrue(
            "转场参数同源",
            controller.contains("private val params: TransitionParams get() = snapshot.params"),
        )
    }

    @Test
    fun snapshotOwnsLayerAndParamContainers() {
        assertTrue(snapshotSource.contains("val layers: SystemSceneMotion.Layers = SystemSceneMotion.Layers()"))
        assertTrue(snapshotSource.contains("val params: TransitionParams = TransitionParams()"))
        assertTrue("复用不泄漏上帧分层", snapshotSource.contains("layers.copyFrom(other.layers)"))
        assertTrue("复用不泄漏上帧参数", snapshotSource.contains("params.copyFrom(other.params)"))
    }

    @Test
    fun fillClockCopiesMutablePose() {
        val out = StageRenderSnapshot()
        val pose = ClockPose().apply {
            centerX = 0.4f
            centerY = 0.6f
            scale = 1.1f
            alpha = 0.7f
            rotationDeg = 5f
            stretchX = 1.3f
            stretchY = 0.8f
            tiltX = 3f
            tiltY = -1f
            perspective = 1.6f
        }
        StageSnapshotEvaluator.fillClock(out, pose)
        assertEquals(0.4f, out.clock.centerX, 0f)
        assertEquals(0.6f, out.clock.centerY, 0f)
        assertEquals(1.1f, out.clock.scale, 0f)
        assertEquals(0.7f, out.clock.alpha, 0f)
        assertEquals(5f, out.clock.rotationDeg, 0f)
        assertEquals(1.3f, out.clock.stretchX, 0f)
        assertEquals(0.8f, out.clock.stretchY, 0f)
        assertEquals(3f, out.clock.tiltX, 0f)
        assertEquals(-1f, out.clock.tiltY, 0f)
        assertEquals(1.6f, out.clock.perspective, 0f)
    }
}
