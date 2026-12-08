package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.SpecialAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 特殊效果素材文本：prefs 里的固定三键 JSON，坏文本一律当无素材。 */
class SpecialAssetTest {

    @Test
    fun roundTripKeepsAllFields() {
        val asset = SpecialAsset.Asset(name = "主体蒙版", png = "iVBORw0KGgo=", rev = 7)
        val parsed = SpecialAsset.parse(SpecialAsset.toText(asset))
        assertEquals(asset, parsed)
        assertTrue(parsed!!.usable)
    }

    @Test
    fun emptyOrMissingPngIsUnusable() {
        assertNull(SpecialAsset.parse(null))
        assertNull(SpecialAsset.parse(""))
        assertNull(SpecialAsset.parse("   "))
        assertNull(SpecialAsset.parse("""{"name":"a","png":"","rev":1}"""))
        assertNull(SpecialAsset.parse("""{"name":"a","rev":1}"""))
        assertNull(SpecialAsset.parse("not json at all"))
    }

    @Test
    fun missingRevDefaultsToZero() {
        val parsed = SpecialAsset.parse("""{"name":"p","png":"AAAA"}""")
        assertEquals("p", parsed!!.name)
        assertEquals("AAAA", parsed.png)
        assertEquals(0, parsed.rev)
        assertTrue(parsed.usable)
    }

    @Test
    fun brokenRevDoesNotKillAsset() {
        val parsed = SpecialAsset.parse("""{"name":"p","png":"AAAA","rev":oops}""")
        assertEquals(0, parsed!!.rev)
    }

    @Test
    fun identityChangesWithAnyTextChange() {
        val a = SpecialAsset.toText(SpecialAsset.Asset("n", "AAAA", 1))
        val b = SpecialAsset.toText(SpecialAsset.Asset("n", "AAAB", 1))
        assertTrue(SpecialAsset.identity(a) != SpecialAsset.identity(b))
        assertEquals(SpecialAsset.identity(a), SpecialAsset.identity(a))
        assertEquals(0, SpecialAsset.identity(null))
        assertEquals(0, SpecialAsset.identity(""))
    }

    @Test
    fun unusableAssetIsReportedByFlag() {
        assertFalse(SpecialAsset.Asset().usable)
    }
}
