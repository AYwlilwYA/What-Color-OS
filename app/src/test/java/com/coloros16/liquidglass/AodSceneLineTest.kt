package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.edit.AodSceneLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 场景化信息行契约：取正文优先、去换行、截断、进度兜底。 */
class AodSceneLineTest {

    private fun input(
        body: String = "",
        subtitle: String = "",
        title: String = "",
        compact: String = "",
        percent: Int? = null,
    ) = AodSceneLine.Input(body, subtitle, title, compact, percent)

    @Test
    fun `正文优先`() {
        assertEquals(
            "预计 12 分钟后到达",
            AodSceneLine.text(input(body = "预计 12 分钟后到达", subtitle = "司机已接单", title = "滴滴出行")),
        )
    }

    @Test
    fun `正文空回退副题`() {
        assertEquals("司机已接单", AodSceneLine.text(input(subtitle = "司机已接单", title = "滴滴出行")))
    }

    @Test
    fun `全空用胶囊文字`() {
        assertEquals("外卖配送中", AodSceneLine.text(input(compact = "外卖配送中")))
    }

    @Test
    fun `换行压成单行`() {
        assertEquals("预计 12 分钟后 到达", AodSceneLine.text(input(body = "预计 12\n分钟后\t到达")))
    }

    @Test
    fun `超长截断加省略号`() {
        val long = "预计 12 分钟后到达，请注意查收餐品并保持电话畅通以免骑士联系不上你"
        val out = AodSceneLine.text(input(body = long))!!
        assertEquals(AodSceneLine.MAX_CHARS + 1, out.length)
        assertEquals('…', out.last())
    }

    @Test
    fun `无文字回退进度`() {
        assertEquals("进行中 42%", AodSceneLine.text(input(percent = 42)))
    }

    @Test
    fun `空输入返回空`() {
        assertNull(AodSceneLine.text(null))
        assertNull(AodSceneLine.text(input()))
        assertNull(AodSceneLine.text(input(percent = 0)))
        assertNull(AodSceneLine.text(input(percent = 100)))
    }
}
