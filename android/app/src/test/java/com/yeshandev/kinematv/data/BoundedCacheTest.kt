package com.yeshandev.kinematv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedCacheTest {
    @Test
    fun keepsOnlyTheMostRecentEntries() {
        val cache = BoundedCache<String, Int>(3)
        cache["a"] = 1
        cache["b"] = 2
        cache["c"] = 3
        cache["d"] = 4
        assertEquals(3, cache.size)
        assertNull(cache["a"])
        assertEquals(4, cache["d"])
    }

    @Test
    fun readingAnEntryKeepsItLonger() {
        val cache = BoundedCache<String, Int>(2)
        cache["a"] = 1
        cache["b"] = 2
        assertEquals(1, cache["a"])
        cache["c"] = 3
        assertTrue(cache.containsKey("a"))
        assertFalse(cache.containsKey("b"))
    }

    @Test
    fun getOrPutMakesAValueOnce() {
        val cache = BoundedCache<String, Int>(2)
        var made = 0
        assertEquals(7, cache.getOrPut("k") { made++; 7 })
        assertEquals(7, cache.getOrPut("k") { made++; 8 })
        assertEquals(1, made)
    }

    @Test
    fun replacingAnEntryDoesNotGrowTheCache() {
        val cache = BoundedCache<String, Int>(2)
        cache["a"] = 1
        cache["a"] = 2
        cache["b"] = 3
        assertEquals(2, cache.size)
        assertEquals(2, cache["a"])
    }
}
