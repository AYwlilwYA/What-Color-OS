package com.coloros16.liquidglass

import com.coloros16.liquidglass.sf.SfBand
import com.coloros16.liquidglass.sf.SfFrameLedger
import org.junit.Assert.*
import org.junit.Test

class SfBandTest {
    private fun encode(parts: List<SfBand>?) = SfBand.encode(parts, -2f, 7f, 12f, 8f, 9f, 13f)

    @Test fun partialRedrawDoesNotEraseStaticCards() {
        val a = Any()
        val b = Any()
        val ledger = SfFrameLedger<Any, Pair<Any, Int>> { it.first }
        ledger.put(1, a to 1)
        ledger.put(2, a to 2)
        ledger.put(3, b to 3)
        val first = ledger.snapshot { true }
        ledger.put(1, a to 4)
        assertEquals(listOf(1, 2, 3), first.map { it.second })
        assertEquals(listOf(4, 2, 3), ledger.snapshot { true }.map { it.second })
        assertTrue(ledger.removeHost(a))
        assertEquals(listOf(b to 3), ledger.snapshot { true })
        assertTrue(ledger.snapshot { it !== b }.isEmpty())
        assertTrue(ledger.snapshot { true }.isEmpty())
    }

    @Test fun ringKeepsHoleAndLocalOrigin() {
        val rows = encode(listOf(
            SfBand(0, 0, 12, 2), SfBand(0, 2, 3, 6), SfBand(9, 2, 12, 6), SfBand(0, 6, 12, 8),
        ))
        assertEquals(4, rows.size)
        for (y in 0..7) for (x in 0..11) {
            val count = rows.count { x - 2 >= it[2] && x - 2 < it[4] && y + 7 >= it[3] && y + 7 < it[5] }
            assertEquals(if (y in 2..5 && x in 3..8) 0 else 1, count)
        }
        assertTrue(rows.all { it.size == 32 && it[0] == 13f && it[1] == 1f && it.drop(6).all { v -> v == 0f } })
    }

    @Test fun shapeChangesAtFixedBounds() {
        val notch = encode(listOf(SfBand(0, 0, 4, 4), SfBand(0, 4, 12, 8)))
        val islands = encode(listOf(SfBand(0, 0, 4, 8), SfBand(8, 0, 12, 8)))
        assertFalse(notch.contentDeepEquals(islands))
        assertTrue(islands.all { it[4] <= 2f || it[2] >= 6f })
        assertEquals(4f, encode(null).single()[6], 0f)
    }

    @Test fun invalidMaskCannotFillItsBoundingBox() {
        assertTrue(encode(emptyList()).isEmpty())
        assertTrue(encode(listOf(SfBand(0, 1, 13, 3))).isEmpty())
        assertTrue(encode(List(SfBand.LIMIT + 1) { SfBand(0, 0, 1, 1) }).isEmpty())
    }
}
