package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class PinnedStreamGroupingCacheTest {

    @Test
    fun `same immutable snapshot and pinned ids reuse the grouping result`() {
        val groups = listOf(AddonStreamGroup("Provider", "provider", emptyList()))
        val cache = PinnedStreamGroupingCache()

        val first = cache.get(groups, emptyList(), hasSmartStreams = false)
        val second = cache.get(groups, emptyList(), hasSmartStreams = false)

        assertSame(first, second)
    }

    @Test
    fun `new groups snapshot invalidates grouping even when contents are equal`() {
        val groups = listOf(AddonStreamGroup("Provider", "provider", emptyList()))
        val replacement = groups.map { it.copy() }
        val cache = PinnedStreamGroupingCache()

        val first = cache.get(groups, emptyList(), hasSmartStreams = false)
        val second = cache.get(replacement, emptyList(), hasSmartStreams = false)

        assertNotSame(groups, replacement)
        assertNotSame(first, second)
        assertEquals(first, second)
    }

    @Test
    fun `pinned ids changes invalidate the cached split`() {
        val groups = listOf(AddonStreamGroup("Provider", "provider", emptyList()))
        val cache = PinnedStreamGroupingCache()

        val first = cache.get(groups, emptyList(), hasSmartStreams = false)
        val second = cache.get(groups, listOf("provider"), hasSmartStreams = false)

        assertNotSame(first, second)
    }

    @Test
    fun `smart stream mode bypasses pinned grouping and restores it when disabled`() {
        val groups = listOf(AddonStreamGroup("Provider", "provider", emptyList()))
        val cache = PinnedStreamGroupingCache()

        val normal = cache.get(groups, emptyList(), hasSmartStreams = false)
        val smart = cache.get(groups, emptyList(), hasSmartStreams = true)
        val restored = cache.get(groups, emptyList(), hasSmartStreams = false)

        assertEquals(1, normal.remainingGroups.size)
        assertEquals(emptyList(), smart.pinnedGroups)
        assertEquals(emptyList(), smart.remainingGroups)
        assertNotSame(normal, restored)
        assertEquals(normal, restored)
    }
}
