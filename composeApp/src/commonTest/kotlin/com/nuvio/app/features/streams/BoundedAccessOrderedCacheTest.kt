package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BoundedAccessOrderedCacheTest {
    @Test
    fun `evicts only the least recently used entry when capacity is exceeded`() {
        val cache = BoundedAccessOrderedCache<String, String>(2)
        cache.put("first", "one")
        cache.put("second", "two")

        assertEquals("one", cache.get("first"))
        cache.put("third", "three")

        assertEquals("one", cache.get("first"))
        assertNull(cache.get("second"))
        assertEquals("three", cache.get("third"))
    }

    @Test
    fun `reading an entry protects it from the next eviction`() {
        val cache = BoundedAccessOrderedCache<Int, String>(3)
        cache.put(1, "one")
        cache.put(2, "two")
        cache.put(3, "three")

        assertEquals("one", cache.get(1))
        cache.put(4, "four")

        assertEquals("one", cache.get(1))
        assertNull(cache.get(2))
        assertEquals("three", cache.get(3))
        assertEquals("four", cache.get(4))
    }

    @Test
    fun `replacing an entry refreshes its recency without growing the cache`() {
        val cache = BoundedAccessOrderedCache<String, String>(2)
        cache.put("first", "old")
        cache.put("second", "two")
        cache.put("first", "updated")
        cache.put("third", "three")

        assertEquals("updated", cache.get("first"))
        assertNull(cache.get("second"))
        assertEquals("three", cache.get("third"))
    }

    @Test
    fun `removal and clear release entries`() {
        val cache = BoundedAccessOrderedCache<String, String>(2)
        cache.put("first", "one")
        cache.put("second", "two")
        cache.remove("first")

        assertNull(cache.get("first"))
        cache.clear()
        assertNull(cache.get("second"))
    }
}
