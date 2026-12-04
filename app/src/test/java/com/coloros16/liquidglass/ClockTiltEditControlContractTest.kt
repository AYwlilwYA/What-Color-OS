package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ClockPerspective
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 3D 时钟编辑控件与小组件内容视觉：滑杆接线、倾斜命中框、共享卡片渲染。 */
class ClockTiltEditControlContractTest {

    private fun root(): File {
        var dir: File = File(System.getProperty("user.dir") ?: ".")
        while (dir.parentFile != null && !File(dir, "settings.gradle.kts").exists()) {
            dir = dir.parentFile ?: break
        }
        return dir
    }

    private fun src(rel: String): String {
        val f = File(root(), "app/src/main/kotlin/com/coloros16/liquidglass/$rel")
        assertTrue("找不到源码 $rel", f.isFile)
        return f.readText()
    }

    private fun strings(): String =
        File(root(), "app/src/main/res/values/strings.xml").readText()

    @Test
    fun panelExposesThreeTiltSliders() {
        val panel = src("ui/aod/AodInlineEditPanel.kt")
        assertTrue(panel.contains("R.string.settings_aod_edit_3d_group"))
        assertTrue(panel.contains("R.string.settings_aod_edit_tilt_x"))
        assertTrue(panel.contains("R.string.settings_aod_edit_tilt_y"))
        assertTrue(panel.contains("R.string.settings_aod_edit_perspective"))
        assertTrue(panel.contains("layout.clockTiltX = (progress - maxAngle).toFloat()"))
        assertTrue(panel.contains("layout.clockTiltY = (progress - maxAngle).toFloat()"))
        assertTrue(panel.contains("layout.clockPerspective = perspectiveOf(progress)"))
        assertTrue(panel.contains("ClockPerspective.MAX_ANGLE_DEG"))
    }

    @Test
    fun resetsCoverTiltAndPerspective() {
        val panel = src("ui/aod/AodInlineEditPanel.kt")
        val reset = panel.substring(panel.indexOf("inline clock layout reset"))
        assertTrue(panel.contains("layout.clockTiltX = fresh.clockTiltX"))
        assertTrue(panel.contains("layout.clockPerspective = fresh.clockPerspective"))
        assertTrue(reset.isNotEmpty())
    }

    @Test
    fun tiltLabelsAndDescriptionsExist() {
        val s = strings()
        for (key in listOf(
            "settings_aod_edit_3d_group",
            "settings_aod_edit_3d_desc",
            "settings_aod_edit_3d_reset",
            "settings_aod_edit_tilt_x",
            "settings_aod_edit_tilt_y",
            "settings_aod_edit_perspective",
        )) {
            assertTrue("缺字符串 $key", s.contains("name=\"$key\""))
        }
    }

    @Test
    fun bothCanvasesMeasureTiltedBounds() {
        for (rel in listOf("ui/aod/AodPreviewEditDelegate.kt", "ui/aod/AodEditView.kt")) {
            val text = src(rel)
            assertTrue("$rel 没走倾斜外接框", text.contains("ClockPerspective.bounds("))
            assertTrue("$rel 传的内容宽高与绘制件要同源", text.contains("size * 2f"))
        }
    }

    @Test
    fun boundsGrowUnderTiltAndStayFlatAtIdentity() {
        val flat = ClockPerspective.bounds(100f, 200f, 50f, 20f, 100f, 40f, ClockPerspective.FLAT)
        assertEquals(50f, flat[0], 1e-3f)
        assertEquals(180f, flat[1], 1e-3f)
        assertEquals(150f, flat[2], 1e-3f)
        assertEquals(220f, flat[3], 1e-3f)
        val yaw = ClockPerspective.bounds(
            100f, 200f, 50f, 20f, 100f, 40f,
            ClockPerspective.Tilt(rotateYDeg = 45f),
        )
        val pitch = ClockPerspective.bounds(
            100f, 200f, 50f, 20f, 100f, 40f,
            ClockPerspective.Tilt(rotateXDeg = 45f),
        )
        assertTrue("倾斜后框必须与原框不同", kotlin.math.abs(yaw[2] - flat[2]) > 1f)
        assertTrue("俯仰必须改变纵向外接框", kotlin.math.abs(pitch[3] - flat[3]) > 1f)
        for (b in listOf(yaw, pitch)) {
            assertTrue("外接框必须包住中心", b[0] < 100f && b[2] > 100f && b[1] < 200f && b[3] > 200f)
            assertTrue("宽高必须为正", b[2] > b[0] && b[3] > b[1])
        }
    }

    @Test
    fun sharedPlatePainterDrawsWidgetFace() {
        val painter = src("ui/aod/WidgetPlatePainter.kt")
        assertTrue(painter.contains("face: WidgetFace? = null"))
        assertTrue(painter.contains("primaryPaint"))
        assertTrue("缺进度条", painter.contains("face.progress"))
        assertTrue("缺副行", painter.contains("face.secondary"))
        for (rel in listOf("ui/aod/AodPreviewEditDelegate.kt", "ui/aod/AodEditView.kt")) {
            val text = src(rel)
            assertTrue("$rel 没传 WidgetFace", text.contains("WidgetFacePreview.faceOf("))
        }
    }

    @Test
    fun previewFaceSourceUsesRealBatteryAndPlaceholders() {
        val text = src("ui/aod/WidgetFacePreview.kt")
        assertTrue(text.contains("BatteryManager.BATTERY_PROPERTY_CAPACITY"))
        assertTrue(text.contains("ACTION_BATTERY_CHANGED"))
        assertTrue(text.contains("WidgetFace.steps(null)"))
        assertTrue("TTL 惰性缓存", text.contains("BATTERY_TTL_MS"))
        assertFalse("预览源不许轮询", text.contains("while (true)"))
        assertFalse("预览源不许 sleep", text.contains("Thread.sleep"))
    }
}
