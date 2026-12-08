package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 场景胶囊接线契约：胶囊独立于附加信息行，只有 LIVE_UPDATE 才出，两侧共用绘制件。
 */
class AodSceneCapsuleContractTest {

    // 换行归一：工作区文件可能是 CRLF，多行断言不归一会全假红。
    private fun src(path: String) =
        File("src/main/kotlin/com/coloros16/liquidglass/$path").readText().replace("\r\n", "\n")

    @Test
    fun `胶囊不进附加信息行`() {
        val layer = src("hook/aod/AodTransitionLayer.kt")
        assertFalse("场景文案不得再顶掉电量行", layer.contains("val sceneLine"))
        assertTrue("胶囊单独传给绘制件", layer.contains("sceneCapsule,"))
        assertTrue("只在息屏面出胶囊", layer.contains("infoScene && surface == SceneState.AOD"))
        assertTrue("附加信息行仍走电量", layer.contains("if (infoBattery) AodInfoRow.text"))
    }

    @Test
    fun `绘制件支持胶囊且默认不画`() {
        val painter = src("ui/aod/ClockGlyphPainter.kt")
        assertTrue("参数默认 null 保持旧行为", painter.contains("sceneCapsule: AodSceneCapsule? = null"))
        assertTrue("胶囊有独立绘制", painter.contains("private fun drawSceneCapsule("))
        assertTrue("胶囊画在附加信息行下方", painter.contains("infoBaseline = baseline"))
    }

    @Test
    fun `只接实时活动`() {
        val feed = src("hook/aod/AodSceneInfoFeed.kt")
        assertTrue("按 LIVE_UPDATE 过滤", feed.contains("activity.kind != SeedlingKind.LIVE_UPDATE"))
        assertTrue("内容变化才打日志", feed.contains("if (key == lastKey) return"))
        assertFalse("无轮询", feed.contains("Thread.sleep"))
    }

    @Test
    fun `预览用样例胶囊只随开关与息屏态出现`() {
        val preview = src("ui/aod/AodPreviewView.kt")
        assertTrue("预览读场景化开关", preview.contains("var aodSceneInfo: Boolean = false"))
        assertTrue(
            "样例胶囊受开关与静止息屏门控",
            preview.contains("if (!aodSceneInfo || scene != SceneState.AOD || effEdgeNow() != null) return null"),
        )
        assertTrue("样例内容走资源串", preview.contains("R.string.settings_aod_scene_preview_title"))
        assertTrue("场景钟传入胶囊", preview.contains("sceneCapsule = previewSceneCapsule()"))
        assertTrue("非场景息屏钟也传入", preview.contains("infoBatteryEnabled = aodInfoBattery,\n                    sceneCapsule = previewSceneCapsule(),"))
        val delegate = src("ui/aod/AodPreviewEditDelegate.kt")
        assertTrue("代理层透传胶囊", delegate.contains("sceneCapsule: AodSceneCapsule? = null"))
        assertTrue("最终进同一绘制件", delegate.contains("sceneCapsule = sceneCapsule, tilt = tilt, glass = glass"))
        val controller = src("ui/aod/AodDisplayController.kt")
        assertTrue("开关变化刷新预览", controller.contains("preview.aodSceneInfo = effects.aodSceneInfo"))
        val strings = File("src/main/res/values/strings.xml").readText()
        assertTrue("示例标题存在", strings.contains("settings_aod_scene_preview_title"))
        assertTrue("示例副题存在", strings.contains("settings_aod_scene_preview_subtitle"))
    }

    @Test
    fun `胶囊标题副题走同一单行化`() {
        val capsule = src("engine/edit/AodSceneCapsule.kt")
        assertTrue("标题截断", capsule.contains("AodSceneLine.oneLine(title, TITLE_MAX_CHARS)"))
        assertTrue("副题回落正文", capsule.contains("?: AodSceneLine.oneLine(body, SUBTITLE_MAX_CHARS)"))
        assertTrue("进度限 1..99", capsule.contains("it in 1..99"))
    }
}
