package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.KeyedSlotCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyedSlotCacheTest {

    @Test
    fun putThenGetReturnsValue() {
        val c = KeyedSlotCache<String>()
        c.put("a", "1")
        assertEquals("1", c.get("a"))
        assertNull(c.get("b"))
    }

    @Test
    fun evictsLeastRecentlyUsedBeyondCapacity() {
        val c = KeyedSlotCache<String>(maxEntries = 3)
        c.put("a", "1")
        c.put("b", "2")
        c.put("c", "3")
        c.get("a")
        c.put("d", "4")
        assertEquals(3, c.size())
        assertEquals("1", c.get("a"))
        assertNull("最久未用的 b 被淘汰", c.get("b"))
        assertEquals("4", c.get("d"))
    }

    @Test
    fun getRefreshesRecency() {
        val c = KeyedSlotCache<String>(maxEntries = 2)
        c.put("a", "1")
        c.put("b", "2")
        c.get("a")
        c.put("c", "3")
        assertEquals("1", c.get("a"))
        assertNull(c.get("b"))
    }

    @Test
    fun clearDropsEverything() {
        val c = KeyedSlotCache<String>()
        c.put("a", "1")
        c.put("b", "2")
        c.clear()
        assertEquals(0, c.size())
        assertNull(c.get("a"))
    }

    @Test
    fun latestWithPrefixPrefersMostRecentlyUsedMatch() {
        val c = KeyedSlotCache<String>()
        c.put("id|327x720|pz=1000", "one")
        c.put("id|327x720|pz=1100", "two")
        c.put("other|327x720|pz=1100", "other")
        c.get("id|327x720|pz=1000")
        val hit = c.latestWithPrefix("id|327x720|") { true }
        assertEquals("id|327x720|pz=1000", hit?.first)
        assertEquals("one", hit?.second)
    }

    @Test
    fun latestWithPrefixSkipsUnusableValues() {
        val c = KeyedSlotCache<String>()
        c.put("id|327x720|pz=1000", "bad")
        c.put("id|327x720|pz=1100", "good")
        val hit = c.latestWithPrefix("id|327x720|") { it != "bad" }
        assertEquals("good", hit?.second)
    }

    @Test
    fun latestWithPrefixReturnsNullWhenNothingMatches() {
        val c = KeyedSlotCache<String>()
        c.put("a", "1")
        assertNull(c.latestWithPrefix("b", { true }))
    }

    @Test
    fun prefixMatchIsLiteralNotRegex() {
        val c = KeyedSlotCache<String>()
        c.put("id|327x720|pz=1100", "v")
        assertTrue(c.latestWithPrefix("id|327x720|", { true }) != null)
        assertNull("点号不是通配符", c.latestWithPrefix("id.327x720", { true }))
    }
}
