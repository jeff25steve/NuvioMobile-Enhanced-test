package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class DuplicateSafeLazyKeysTest {
    @Test
    fun `duplicate lazy keys receive stable occurrence suffixes`() {
        val result = listOf("duplicate", "other", "duplicate")
            .withDuplicateSafeLazyKeys { value -> value }

        assertEquals(listOf("duplicate#0", "other", "duplicate#1"), result.map { it.lazyKey })
    }

    @Test
    fun `generated keys never collide with existing literal keys`() {
        val input = listOf("item", "item#0", "item", "item#1")
        val result = input.withDuplicateSafeLazyKeys { it }
        val keys = result.map { it.lazyKey }

        assertEquals(keys.size, keys.toSet().size)
        assertEquals("item#0", keys[1])
        assertEquals("item#1", keys[3])
        assertEquals(keys, input.withDuplicateSafeLazyKeys { it }.map { it.lazyKey })
    }

    @Test
    fun `distinct base keys with identical string forms stay distinct`() {
        val input: List<Any> = listOf(1, "1", 1, "1")
        val keys = input.withDuplicateSafeLazyKeys { it }.map { it.lazyKey }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `key cache reuses one projection for the same source instance`() {
        val source = listOf("duplicate", "other", "duplicate")
        var keyCalls = 0
        val cache = DuplicateSafeLazyKeysCache<String> { value ->
            keyCalls += 1
            value
        }

        val first = cache.getOrCreate(source)
        val second = cache.getOrCreate(source)

        assertSame(first, second)
        assertEquals(6, keyCalls)
    }

    @Test
    fun `key cache rebuilds projection when source instance changes`() {
        val source = listOf("duplicate", "other", "duplicate")
        val replacement = source.map { it }
        val cache = DuplicateSafeLazyKeysCache<String> { it }

        val first = cache.getOrCreate(source)
        val second = cache.getOrCreate(replacement)

        assertNotSame(first, second)
        assertEquals(first.map { it.lazyKey }, second.map { it.lazyKey })
    }
}
