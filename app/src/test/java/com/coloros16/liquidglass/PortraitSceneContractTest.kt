package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.PortraitSource
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.effect.EffectSettings
import com.coloros16.liquidglass.ui.aod.AodSceneCatalog
import com.coloros16.liquidglass.ui.aod.AodStyleCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 人像绘影接线契约：场景声明、左上时钟锚点、425ms 过渡与预览渲染入口。 */
class PortraitSceneContractTest {

    private val settings = EffectSettings.parse("")
    private val catalog =
        File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodSceneCatalog.kt").readText()
    private val preview =
        File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt").readText()

    private fun spec() = AodSceneCatalog.forStyle(AodStyleCatalog.ID_PORTRAIT)

    @Test
    fun portraitStyleHasSceneSpec() {
        val spec = spec()
        assertNotNull("人像绘影必须进场景目录", spec)
        assertTrue("必须标记 portrait 族", spec!!.portrait)
        assertEquals("aod.portrait", spec.contract.id)
    }

    @Test
    fun otherStylesAreNotPortrait() {
        assertFalse(AodSceneCatalog.forStyle(AodStyleCatalog.ID_SAIL)!!.portrait)
        assertFalse(AodSceneCatalog.forStyle(AodStyleCatalog.ID_STARMOON)!!.portrait)
        assertFalse(AodSceneCatalog.forStyle(AodStyleCatalog.ID_HANDPAINT)!!.portrait)
    }

    @Test
    fun aodClockAnchorIsTopLeft() {
        val anchor = spec()!!.clockAnchors.getValue(SceneState.AOD)
        assertTrue("左边距应在屏宽 30% 内，实际 ${anchor.centerX}", anchor.centerX < 0.30f)
        assertTrue("上边距应在屏高 25% 内，实际 ${anchor.centerY}", anchor.centerY < 0.25f)
        assertTrue("字号应接近 54dp 真值，实际 ${anchor.scale}", anchor.scale in 0.45f..0.62f)
    }

    @Test
    fun lockHomeUsesPortraitTransition() {
        val id = AodStyleCatalog.ID_PORTRAIT
        assertEquals(
            PortraitSource.TRANSITION_MS,
            AodSceneCatalog.durationOf(id, TransitionEdge.LOCK_TO_HOME),
        )
        assertEquals(
            PortraitSource.TRANSITION_MS,
            AodSceneCatalog.durationOf(id, TransitionEdge.HOME_TO_LOCK),
        )
        assertEquals(
            PortraitSource.TRANSITION_MS,
            AodSceneCatalog.previewDurationOf(id, TransitionEdge.LOCK_TO_HOME, settings),
        )
        assertEquals(
            PortraitSource.TRANSITION_MS,
            AodSceneCatalog.previewDurationOf(id, TransitionEdge.HOME_TO_LOCK, settings),
        )
    }

    @Test
    fun aodEdgesKeepSystemDurations() {
        val edges = listOf(
            TransitionEdge.AOD_TO_LOCK,
            TransitionEdge.LOCK_TO_AOD,
            TransitionEdge.AOD_TO_HOME,
            TransitionEdge.HOME_TO_AOD,
        )
        for (edge in edges) {
            assertEquals(
                "edge=$edge",
                SystemSceneMotion.durationOf(edge),
                AodSceneCatalog.durationOf(AodStyleCatalog.ID_PORTRAIT, edge),
            )
        }
    }

    @Test
    fun previewConsumesPortraitFamily() {
        assertTrue("forStyle 必须有 portrait 分支", catalog.contains("portrait = true"))
        assertTrue("预览必须有 portrait 绘制入口", preview.contains("drawPortraitScene"))
        assertTrue("预览必须消费官方缩放真值", preview.contains("PortraitSource.frameAt"))
        assertTrue("预览必须用官方左上布局", preview.contains("PortraitSource.clockCenterPx"))
        assertTrue("预览必须量时间串宽高", preview.contains("ClockGlyphPainter.measureTime"))
    }
}
