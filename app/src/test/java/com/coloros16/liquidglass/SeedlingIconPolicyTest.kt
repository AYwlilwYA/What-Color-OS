package com.coloros16.liquidglass

import com.coloros16.liquidglass.hook.SeedlingIconPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeedlingIconPolicyTest {
    @Test fun capBothAxesBeforeDecoding() {
        assertEquals(1, SeedlingIconPolicy.sampleSize(128, 80))
        assertEquals(2, SeedlingIconPolicy.sampleSize(90, 129))
        assertEquals(16, SeedlingIconPolicy.sampleSize(2048, 1))
        assertNull(SeedlingIconPolicy.sampleSize(2049, 1))
        assertNull(SeedlingIconPolicy.sampleSize(-1, Int.MAX_VALUE))
        assertNull(SeedlingIconPolicy.sampleSize(1, 0))
    }

    @Test fun positionsBeatGenericImageRegardlessOfMapOrder() {
        val content = listOf("icon" to 1, "firstIcon" to 2, "right_image" to 3)
        for (order in listOf(content, content.reversed())) {
            val cells = SeedlingIconPolicy.imageCells(order.toMap())
            assertEquals(2, cells.left)
            assertEquals(3, cells.right)
        }
    }

    @Test fun singleRightImageIsNeverDuplicatedOnLeft() {
        val cells = SeedlingIconPolicy.imageCells(mapOf("lastIcon" to 9))
        assertNull(cells.left)
        assertEquals(9, cells.right)
    }

    @Test fun unknownRolesCannotReserveTrailingOrGuessAmongMany() {
        val multiple = SeedlingIconPolicy.imageCells(mapOf("a" to 1, "b" to 2))
        assertNull(multiple.left)
        assertNull(multiple.right)
        assertNull(SeedlingIconPolicy.imageCells(mapOf("background" to 3)).left)
        assertNull(SeedlingIconPolicy.imageCells(mapOf("statusIcon" to 1, "right" to 2)).right)
        assertEquals(3, SeedlingIconPolicy.imageCells(mapOf("icon" to 3)).left)
        assertNull(SeedlingIconPolicy.imageCells((1..33).associate { "icon$it" to it }).left)
    }
}
