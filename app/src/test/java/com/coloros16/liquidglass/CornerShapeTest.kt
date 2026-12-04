package com.coloros16.liquidglass

import com.coloros16.liquidglass.config.CornerRadii
import com.coloros16.liquidglass.config.CornerShape
import com.coloros16.liquidglass.config.CornerShapePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CornerShapeTest {

    @Test
    fun serializeParseRoundTrip() {
        val r = CornerRadii(12.4f, 20.6f, 0f, 33.2f)
        assertEquals("12,21,0,33", r.serialize())
        assertEquals(CornerRadii(12f, 21f, 0f, 33f), CornerRadii.parse(r.serialize(), CornerRadii.ZERO))
    }

    @Test
    fun parseRejectsMalformedInput() {
        val fallback = CornerRadii.uniform(7f)
        assertEquals(fallback, CornerRadii.parse(null, fallback))
        assertEquals(fallback, CornerRadii.parse("1,2,3", fallback))
        assertEquals(fallback, CornerRadii.parse("1,2,3,4,5", fallback))
        assertEquals(fallback, CornerRadii.parse("1,x,3,4", fallback))
        assertEquals(fallback, CornerRadii.parse("1,2,NaN,4", fallback))
    }

    @Test
    fun parseAcceptsSpaces() {
        assertEquals(CornerRadii(1f, 2f, 3f, 4f), CornerRadii.parse(" 1 , 2 , 3 , 4 ", CornerRadii.ZERO))
    }

    @Test
    fun array8FollowsPathOrder() {
        val r = CornerRadii(1f, 2f, 3f, 4f)
        assertEquals(
            listOf(1f, 1f, 2f, 2f, 3f, 3f, 4f, 4f),
            r.toArray8().toList(),
        )
    }

    @Test
    fun minMaxAndUniform() {
        val r = CornerRadii(1f, 5f, 3f, 9f)
        assertEquals(1f, r.minRadius)
        assertEquals(9f, r.maxRadius)
        assertFalse(r.isUniform)
        assertTrue(CornerRadii.uniform(4f).isUniform)
    }

    @Test
    fun clampedCapsEveryCorner() {
        assertEquals(
            CornerRadii(0f, 2f, 0f, 2f),
            CornerRadii(-1f, 2f, 0f, 99f).clamped(2f),
        )
    }

    @Test
    fun radiiPxScalesByShortSide() {
        val r = CornerShape.radiiPx(CornerRadii(500f, 250f, 0f, 100f), 200f, 100f)
        assertEquals(50f, r.leftTop)
        assertEquals(25f, r.rightTop)
        assertEquals(0f, r.rightBottom)
        assertEquals(10f, r.leftBottom)
    }

    @Test
    fun radiiPxCapsAtHalfShortSide() {
        val r = CornerShape.radiiPx(CornerRadii(999f, 999f, 999f, 999f), 200f, 80f)
        assertEquals(40f, r.leftTop)
        assertEquals(40f, r.rightTop)
        assertEquals(40f, r.rightBottom)
        assertEquals(40f, r.leftBottom)
    }

    @Test
    fun radiiPxZeroSizeReturnsZero() {
        assertEquals(CornerRadii.ZERO, CornerShape.radiiPx(CornerRadii.uniform(300f), 0f, 100f))
    }

    @Test
    fun presetsAreUniqueAndInRange() {
        val ids = CornerShapePreset.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        for (preset in CornerShapePreset.entries) {
            val r = preset.radiiPermille
            for (v in listOf(r.leftTop, r.rightTop, r.rightBottom, r.leftBottom)) {
                assertTrue("$preset $v", v >= 0f && v <= CornerShape.PERMILLE_MAX)
            }
        }
    }

    @Test
    fun presetLookupFallsBackToDefault() {
        assertEquals(CornerShapePreset.ROUND, CornerShapePreset.fromIdOrNull("round"))
        assertNull(CornerShapePreset.fromIdOrNull(""))
        assertNull(CornerShapePreset.fromIdOrNull("custom"))
        assertEquals(CornerShapePreset.DEFAULT, CornerShapePreset.fromId("custom"))
    }
}
