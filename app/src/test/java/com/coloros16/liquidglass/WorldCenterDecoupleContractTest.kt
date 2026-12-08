package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ContentAnchor
import com.coloros16.liquidglass.engine.WorldCenterPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 世界层圆心与时钟脱钩的契约：圆心只取样式锚点。
 *
 * 内容构图和时钟是两个独立编辑对象，圆心一旦叠加时钟的编辑偏移，挪时钟就会把镜片/照片
 * 一起带走，交接时内容跟着位移。两侧（预览 / hook）必须走同一份策略。
 */
class WorldCenterDecoupleContractTest {

    private fun read(vararg parts: String): String =
        File(listOf("src", "main", "kotlin", "com", "coloros16", "liquidglass", *parts).joinToString(File.separator))
            .readText()

    @Test
    fun lensTakesStyleAnchor() {
        val c = WorldCenterPolicy.lensCenter(ContentAnchor(centerX = 0.3f, centerY = 0.62f))
        assertEquals(0.3f, c.first, 1e-6f)
        assertEquals(0.62f, c.second, 1e-6f)
    }

    @Test
    fun photoTakesStyleAnchor() {
        val c = WorldCenterPolicy.photoCenter(ContentAnchor(centerX = 0.52f, centerY = 0.41f))
        assertEquals(0.52f, c.first, 1e-6f)
        assertEquals(0.41f, c.second, 1e-6f)
    }

    /** 锚点缺失取缺省，两侧共用同一对缺省值，避免各写一套。 */
    @Test
    fun missingAnchorFallsBackToSharedDefaults() {
        val lens = WorldCenterPolicy.lensCenter(null)
        assertEquals(0.5f, lens.first, 1e-6f)
        assertEquals(0.6f, lens.second, 1e-6f)
        val photo = WorldCenterPolicy.photoCenter(null)
        assertEquals(0.5f, photo.first, 1e-6f)
        assertEquals(0.435f, photo.second, 1e-6f)
    }

    /** 阳性对照：旧口径「跟时钟」会把圆心拉走 448px，新口径必须钉在样式锚点上。 */
    @Test
    fun positiveControlOldFollowWouldMoveCenter448Px() {
        val style = ContentAnchor(centerX = 0.5f, centerY = 0.435f)
        val clockX = 0.3f
        val clockY = 0.6f
        val w = 1080f
        val h = 2376f
        val oldDx = (clockX - style.centerX) * w
        val oldDy = (clockY - style.centerY) * h
        val oldDist = kotlin.math.sqrt(oldDx * oldDx + oldDy * oldDy)
        assertTrue("旧口径偏差应约 448px（实测 $oldDist）", oldDist > 440f && oldDist < 456f)

        val c = WorldCenterPolicy.photoCenter(style)
        assertEquals("挪时钟后圆心仍在样式锚点 x", style.centerX, c.first, 1e-6f)
        assertEquals("挪时钟后圆心仍在样式锚点 y", style.centerY, c.second, 1e-6f)
        val dist = kotlin.math.sqrt(
            ((c.first - style.centerX) * w) * ((c.first - style.centerX) * w) +
                ((c.second - style.centerY) * h) * ((c.second - style.centerY) * h),
        )
        assertEquals("修后圆心与样式锚点零偏差", 0f, dist, 1e-3f)
    }

    /** hook 两支都只读样式锚点，不再问时钟状态机。 */
    @Test
    fun hookWorldLayerReadsStyleAnchorOnly() {
        val src = read("hook", "aod", "AodWorldLayer.kt")
        assertEquals(
            "镜片与照片两支的 anchor 都必须取自 spec.contentAnchor",
            2,
            Regex("val anchor = spec\\.contentAnchor").findAll(src).count(),
        )
        assertTrue("镜片支必须走策略", src.contains("WorldCenterPolicy.lensCenter(anchor)"))
        assertTrue("照片支必须走策略", src.contains("WorldCenterPolicy.photoCenter(anchor)"))
        assertFalse("世界层不读时钟样式锚点", src.contains("spec.clockAnchors"))
        assertFalse("圆心不得再判时钟锚点就绪", src.contains("hasAnchor(SceneState.AOD)"))
        assertFalse("圆心不得再读实况时钟锚点", src.contains("DesktopClockAnchorBridge"))
        assertFalse("圆心不得再问款式是否跟随时钟", src.contains("photoFollowsClock"))
    }

    /** 预览两支同样只读样式锚点，编辑偏移不参与圆心。 */
    @Test
    fun previewCenterIgnoresClockOffset() {
        val src = read("ui", "aod", "AodPreviewView.kt")
        val fn = src.substringAfter("private fun worldCenter(").substringBefore("private fun drawSailScene(")
        assertTrue("镜片和照片改用独立内容锚点", Regex("worldCenter\\((?:true|false), spec\\.contentAnchor\\)").findAll(src).count() == 2)
        assertFalse("圆心私有件不得再取时钟编辑偏移", fn.contains("clockOffset"))
        assertTrue("镜片支走策略", fn.contains("WorldCenterPolicy.lensCenter"))
        assertTrue("照片支走策略", fn.contains("WorldCenterPolicy.photoCenter"))
        assertEquals(
            "两个调用点（镜片 / 照片）",
            2,
            Regex("worldCenter\\((?:true|false),").findAll(src).count(),
        )
    }

    /** 场景目录为镜片/照片/月球款显式声明独立内容锚点，不得从时钟锚点派生。 */
    @Test
    fun catalogDeclaresIndependentContentAnchors() {
        val src = read("ui", "aod", "AodSceneCatalog.kt")
        assertEquals(
            "镜片款、照片款与月球款各声明一份内容锚点",
            3,
            Regex("contentAnchor = ContentAnchor\\(").findAll(src).count(),
        )
        val decls = Regex("contentAnchor = ([^,\\n]+)").findAll(src).map { it.groupValues[1] }.toList()
        assertTrue("内容锚点不得引用时钟锚点表（实得 $decls）", decls.none { it.contains("clockAnchor") })
        assertTrue("启航镜片款必须带内容锚点，缺省会退回 LENS_Y=0.6 造成构图跳变", src.contains("lens = true"))
    }

    /** 手绘世界层圆心是固定画布几何，与手绘时钟锚点（花下方）是两个对象。 */
    @Test
    fun handPaintCenterIndependentOfClockAnchor() {
        val source = read("engine", "HandPaintSource.kt")
        assertTrue("手绘画布中心固定为版式常量", source.contains("const val CENTER_Y = HandPaintLayout.CANVAS_CENTER_Y"))
        val hook = read("hook", "aod", "AodWorldLayer.kt")
        val preview = read("ui", "aod", "AodPreviewView.kt")
        assertTrue("hook 侧贴图用固定画布中心", hook.contains("HandPaintSource.CENTER_Y"))
        assertTrue("预览侧贴图用同一常量", preview.contains("HandPaintSource.CENTER_Y"))
        val catalog = read("ui", "aod", "AodSceneCatalog.kt")
        assertTrue("手绘时钟在花下方，不与花心同位", catalog.contains("centerY = HandPaintLayout.CLOCK_CENTER_Y"))
    }

    /** 策略是纯 JVM：不引 android.*，预览与 hook 才能共用。 */
    @Test
    fun policyIsPureJvm() {
        val src = read("engine", "WorldCenterPolicy.kt")
        assertFalse("引擎件禁 android 依赖", src.contains("import android."))
        assertFalse("策略不得接收时钟坐标参数", src.contains("clockX"))
    }

    /** 真机取证要能分辨「样式锚点」与「时钟锚点」，日志里必须同时带两者。 */
    @Test
    fun hookLogsStyleAnchorForVerifier() {
        val hook = read("hook", "aod", "AodStageHook.kt")
        val sync = hook.substringAfter("\"stage-anchor-sync\"").substringBefore("syncHomeAnchor")
        assertTrue("锚点同步日志要带样式锚点 base=", sync.contains("base=\$baseText"))
        val verifier = File("../scripts/aod_coldstart_verify.py").readText()
        assertTrue("冷启验证器要能判隐藏时钟", verifier.contains("def check_hidden_clock"))
        assertTrue("冷启验证器要能判圆心脱钩", verifier.contains("def check_world_center"))
        assertTrue("两个新判据都要进总判决", verifier.contains("for check in (check_hidden_clock, check_world_center)"))
    }
}
