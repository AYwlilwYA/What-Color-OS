package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.edit.WidgetCatalog
import com.coloros16.liquidglass.engine.edit.WidgetFace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 小组件内容换算：占位、进度、千分位与天气符号。 */
class WidgetFaceTest {

    @Test
    fun `电量给百分比与充电态`() {
        val face = WidgetFace.battery(68, charging = true)
        assertEquals(WidgetCatalog.BATTERY, face.typeId)
        assertEquals("68%", face.primary)
        assertEquals("充电中", face.secondary)
        assertEquals(0.68f, face.progress, 1e-4f)
        assertTrue(face.active)
    }

    @Test
    fun `电量缺失给占位不隐藏`() {
        val face = WidgetFace.battery(null, charging = false)
        assertEquals("--%", face.primary)
        assertEquals(-1f, face.progress, 1e-4f)
        assertFalse(face.active)
    }

    @Test
    fun `步数千分位与目标进度`() {
        val face = WidgetFace.steps(3412)
        assertEquals("3,412", face.primary)
        assertEquals("步", face.secondary)
        assertEquals(3412f / WidgetFace.DEFAULT_STEP_GOAL, face.progress, 1e-4f)
        assertFalse(face.active)
        assertTrue(WidgetFace.steps(9000).active)
    }

    @Test
    fun `步数缺失给占位`() {
        assertEquals("--", WidgetFace.steps(null).primary)
        assertEquals(-1f, WidgetFace.steps(null).progress, 1e-4f)
    }

    @Test
    fun `媒体空标题回退未在播放`() {
        val face = WidgetFace.music(null, null, playing = false)
        assertEquals("未在播放", face.primary)
        assertEquals("音乐", face.secondary)
        assertFalse(face.active)
        val playing = WidgetFace.music("歌名", "歌手", playing = true)
        assertEquals("歌名", playing.primary)
        assertEquals("歌手", playing.secondary)
        assertTrue(playing.active)
    }

    @Test
    fun `天气符号按描述映射`() {
        assertEquals("☀", WidgetFace.glyphOf("26° 晴"))
        assertEquals("☂", WidgetFace.glyphOf("小雨"))
        assertEquals("❄", WidgetFace.glyphOf("小雪"))
        assertEquals("⚡", WidgetFace.glyphOf("雷阵雨"))
        assertEquals("☁", WidgetFace.glyphOf("多云"))
        assertEquals("☁", WidgetFace.glyphOf(null))
        assertEquals("--", WidgetFace.weather(null).primary)
    }

    @Test
    fun `天气拆温度与描述`() {
        val face = WidgetFace.weather("12° 阴")
        assertEquals("12°", face.primary)
        assertEquals("阴", face.secondary)
        assertEquals("☁", face.glyph)
        assertEquals("--", WidgetFace.weather(null).primary)
        assertEquals("天气", WidgetFace.weather(null).secondary)
        assertEquals("小雨", WidgetFace.weather("小雨").primary)
    }

    @Test
    fun `千分位分组边界`() {
        assertEquals("999", WidgetFace.group(999))
        assertEquals("1,000", WidgetFace.group(1000))
        assertEquals("1,234,567", WidgetFace.group(1234567))
    }

    @Test
    fun `自绘层画真实内容而不是类型名`() {
        val layer = File(
            "src/main/kotlin/com/coloros16/liquidglass/hook/aod/LockWidgetLayer.kt",
        ).readText()
        assertTrue("按类型取内容", layer.contains("WidgetFace.battery") && layer.contains("WidgetFace.steps"))
        assertTrue("媒体与天气内容", layer.contains("WidgetFace.music") && layer.contains("WidgetFace.weather"))
        assertTrue("排版交共用实现", layer.contains("WidgetPlatePainter.draw"))
        assertTrue("事件驱动数据源", layer.contains("AodStepState.ensure") && layer.contains("AodMediaState.ensure"))
        assertFalse("不再只画类型名", layer.contains("drawText(name"))
        assertFalse("无轮询", layer.contains("while (true)") || layer.contains("postDelayed"))
    }

    @Test
    fun `共用排版画图标砖与进度条`() {
        val painter = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/WidgetPlatePainter.kt",
        ).readText()
        assertTrue("图标砖与进度条", painter.contains("drawRoundRect(iconRect") && painter.contains("face.progress"))
        assertTrue("文本截断", painter.contains("ellipsize"))
    }
}
