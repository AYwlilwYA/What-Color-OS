package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.edit.AodSceneCapsule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 场景胶囊内容契约：标题回落、副题回落、上限截断、进度范围。 */
class AodSceneCapsuleTest {

    @Test
    fun `标题缺省回落胶囊文字`() {
        val c = AodSceneCapsule.compose(null, "副题", null, "外卖配送中", null)
        assertEquals("外卖配送中", c?.title)
        assertEquals("副题", c?.subtitle)
    }

    @Test
    fun `无任何标题返回空`() {
        assertNull(AodSceneCapsule.compose(" ", null, "", null, 40))
    }

    @Test
    fun `副标题缺省回落正文`() {
        val c = AodSceneCapsule.compose("骑手配送中", null, "骑手距你 1.2 公里", null, null)
        assertEquals("骑手距你 1.2 公里", c?.subtitle)
    }

    @Test
    fun `标题超长截断加省略号`() {
        val long = "一二三四五六七八九十一二三四五六七八"
        val c = AodSceneCapsule.compose(long, null, null, null, null)
        assertTrue(c!!.title.endsWith("…"))
        assertEquals(AodSceneCapsule.TITLE_MAX_CHARS + 1, c.title.length)
    }

    @Test
    fun `进度只保留 1 到 99`() {
        assertNull(AodSceneCapsule.compose("t", null, null, null, 0)?.progressPercent)
        assertNull(AodSceneCapsule.compose("t", null, null, null, 100)?.progressPercent)
        assertEquals(65, AodSceneCapsule.compose("t", null, null, null, 65)?.progressPercent)
    }

    @Test
    fun `空白压缩成单行`() {
        val c = AodSceneCapsule.compose("骑手\n配送中", "预计\t12 分钟", null, null, null)
        assertEquals("骑手 配送中", c?.title)
        assertEquals("预计 12 分钟", c?.subtitle)
    }
}
