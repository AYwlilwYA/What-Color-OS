package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.RasterMediaSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 光栅素材槽：三键 JSON 往返、空槽、A/B 成对判定。 */
class RasterMediaSlotsTest {

    @Test
    fun `三槽往返保真`() {
        val media = RasterMediaSlots.Media(cover = "AAA=", img1 = "BBB=", img2 = "CCC=")
        val back = RasterMediaSlots.parse(RasterMediaSlots.toText(media))
        assertEquals(media, back)
        assertTrue(back.hasPair)
    }

    @Test
    fun `空文本得空槽`() {
        assertTrue(RasterMediaSlots.parse(null).empty)
        assertTrue(RasterMediaSlots.parse("").empty)
        assertFalse(RasterMediaSlots.parse(null).hasPair)
    }

    @Test
    fun `只填图一不算成对`() {
        val media = RasterMediaSlots.Media(img1 = "BBB=")
        val back = RasterMediaSlots.parse(RasterMediaSlots.toText(media))
        assertEquals("BBB=", back.img1)
        assertNull(back.img2)
        assertFalse(back.hasPair)
    }

    @Test
    fun `base64 里的加号斜杠不乱序`() {
        val media = RasterMediaSlots.Media(img1 = "a+b/c==", img2 = "x/y+z==")
        val back = RasterMediaSlots.parse(RasterMediaSlots.toText(media))
        assertEquals("a+b/c==", back.img1)
        assertEquals("x/y+z==", back.img2)
    }

    @Test
    fun `版本身份随任一槽变化`() {
        val a = RasterMediaSlots.Media(img1 = "A", img2 = "B")
        val b = RasterMediaSlots.Media(img1 = "A", img2 = "C")
        assertTrue(RasterMediaSlots.identity(a) != RasterMediaSlots.identity(b))
    }
}
