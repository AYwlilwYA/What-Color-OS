package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ClockPerspective
import com.coloros16.liquidglass.engine.edit.LockLayoutSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 3D 时钟接线：配置持久化 → 锚点合成 → 状态机插值 → 绘制矩阵。 */
class ClockTiltWiringContractTest {

    private fun read(path: String): String = File(path).readText()

    @Test
    fun `配置持久化并回读`() {
        val s = LockLayoutSettings()
        s.clockTiltX = 22f
        s.clockTiltY = -35f
        s.clockPerspective = 1.6f
        val text = s.toText()
        assertTrue("落盘含三键", text.contains("clock.tilt_x=22.0") &&
            text.contains("clock.tilt_y=-35.0") && text.contains("clock.perspective=1.6"))
        val back = LockLayoutSettings.parse(text, s.surface)
        assertEquals(22f, back.clockTiltX, 1e-4f)
        assertEquals(-35f, back.clockTiltY, 1e-4f)
        assertEquals(1.6f, back.clockPerspective, 1e-4f)
    }

    @Test
    fun `配置范围夹紧`() {
        val s = LockLayoutSettings()
        s.clockTiltX = 200f
        s.clockTiltY = -200f
        s.clockPerspective = 0.01f
        assertEquals(ClockPerspective.MAX_ANGLE_DEG, s.clockTiltX, 1e-4f)
        assertEquals(-ClockPerspective.MAX_ANGLE_DEG, s.clockTiltY, 1e-4f)
        assertEquals(ClockPerspective.MIN_DISTANCE, s.clockPerspective, 1e-4f)
    }

    @Test
    fun `锚点合成带透视`() {
        val text = read("src/main/kotlin/com/coloros16/liquidglass/engine/ClockAnchorCompose.kt")
        assertTrue("取配置三值", text.contains("settings.clockTiltX") &&
            text.contains("settings.clockTiltY") && text.contains("settings.clockPerspective"))
    }

    @Test
    fun `状态机三处都插值透视`() {
        val text = read("src/main/kotlin/com/coloros16/liquidglass/engine/ClockStateMachine.kt")
        val count = Regex("pose\\.tiltX = lerp").findAll(text).count()
        assertEquals("onTransition / blend / tick 三处", 3, count)
        assertTrue(text.contains("pose.perspective = lerp"))
    }

    @Test
    fun `绘制件应用透视矩阵`() {
        val text = read("src/main/kotlin/com/coloros16/liquidglass/ui/aod/ClockGlyphPainter.kt")
        assertTrue("构造矩阵", text.contains("ClockPerspective.matrix("))
        assertTrue("setValues 透传", text.contains("projected.setValues("))
        assertTrue("围绕中心变换", text.contains("canvas.translate(cx, cy)") && text.contains("canvas.translate(-cx, -cy)"))
        assertTrue("抗锯齿与亚像素", text.contains("isSubpixelText = true"))
    }

    @Test
    fun `hook 与预览两侧都传透视`() {
        val layer = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt")
        assertTrue("hook 绘制传 tilt", layer.contains("ClockPerspective.Tilt(clock.tiltX"))
        val self = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/SelfDrawnClock.kt")
        assertTrue("自绘钟带三值", self.contains("val tiltX: Float") && self.contains("val perspective: Float"))
        val preview = read("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewEditDelegate.kt")
        assertTrue("预览静态传 tilt", preview.contains("ClockPerspective.Tilt(s.clockTiltX"))
        assertTrue("预览转场插值 tilt", preview.contains("rotateXDeg = lerp(fromSettings.clockTiltX"))
        val edit = read("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodEditView.kt")
        assertTrue("编辑页传 tilt", edit.contains("ClockPerspective.Tilt(s.clockTiltX"))
    }
}
