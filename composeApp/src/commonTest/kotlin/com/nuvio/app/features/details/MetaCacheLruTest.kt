package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetaCacheLruTest {
    @Test
    fun `evicts least recently used entry when title limit is exceeded`() {
        val cache = MetaCacheLru<String>(maxEntries = 2)

        cache["a"] = "A"
        cache["b"] = "B"
        assertEquals("A", cache["a"])
        cache["c"] = "C"

        assertEquals(2, cache.size)
        assertEquals("A", cache["a"])
        assertNull(cache["b"])
        assertEquals("C", cache["c"])
    }

    @Test
    fun `evicts oldest entries until total episode weight is within limit`() {
        val cache = MetaCacheLru<List<Int>>(
            maxEntries = 10,
            maxWeight = 5,
            weigh = { it.size },
        )

        cache["one"] = listOf(1, 2, 3)
        cache["two"] = listOf(4, 5, 6)

        assertNull(cache["one"])
        assertEquals(listOf(4, 5, 6), cache["two"])
        assertEquals(3, cache.totalWeightForTest())
    }

    @Test
    fun `keeps a single oversized active item instead of evicting everything`() {
        val cache = MetaCacheLru<List<Int>>(
            maxEntries = 3,
            maxWeight = 2,
            weigh = { it.size },
        )

        cache["active"] = listOf(1, 2, 3)

        assertEquals(1, cache.size)
        assertEquals(listOf(1, 2, 3), cache["active"])
    }

    @Test
    fun `replacement updates weight without leaving stale accounting`() {
        val cache = MetaCacheLru<List<Int>>(
            maxEntries = 5,
            maxWeight = 4,
            weigh = { it.size },
        )

        cache["a"] = listOf(1, 2, 3)
        cache["a"] = listOf(1)
        cache["b"] = listOf(2, 3, 4)

        assertEquals(listOf(1), cache["a"])
        assertEquals(listOf(2, 3, 4), cache["b"])
        assertEquals(4, cache.totalWeightForTest())
    }

    @Test
    fun `retainOnly keeps the active title and resets weight`() {
        val cache = MetaCacheLru<List<Int>>(
            maxEntries = 5,
            maxWeight = 10,
            weigh = { it.size },
        )
        cache["active"] = listOf(1, 2)
        cache["idle"] = listOf(3, 4, 5)

        cache.retainOnly("active")

        assertEquals(1, cache.size)
        assertEquals(listOf(1, 2), cache["active"])
        assertNull(cache["idle"])
        assertEquals(2, cache.totalWeightForTest())

        cache.retainOnly("missing")
        assertEquals(0, cache.size)
        assertEquals(0, cache.totalWeightForTest())
    }

    @Test
    fun `clear resets cache and permits later inserts`() {
        val cache = MetaCacheLru<List<Int>>(maxEntries = 2, maxWeight = 4, weigh = { it.size })
        cache["a"] = listOf(1, 2)
        cache.clear()

        assertEquals(0, cache.size)
        assertEquals(0, cache.totalWeightForTest())
        cache["b"] = listOf(3)
        assertEquals(listOf(3), cache["b"])
        assertTrue(cache.size == 1)
    }
}
