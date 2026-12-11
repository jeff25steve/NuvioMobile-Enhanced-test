package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class StreamSearchIndexTest {

    @Test
    fun `search matches every term across combined stream fields case insensitively`() {
        val expected = StreamItem(
            name = "1080p WEB-DL",
            title = "The Example Film",
            description = "Dual Audio",
            sourceName = "Premium Source",
            addonName = "Provider One",
            addonId = "provider.one",
            behaviorHints = StreamBehaviorHints(filename = "Example.Film.2026.mkv"),
            badges = listOf(StreamBadge(name = "HDR10")),
        )
        val notMatching = StreamItem(
            name = "720p WEB-DL",
            description = "Single audio",
            addonName = "Provider Two",
            addonId = "provider.two",
        )
        val groups = listOf(
            AddonStreamGroup(
                addonName = "Provider One",
                addonId = "provider.one",
                streams = listOf(expected, notMatching),
            ),
            AddonStreamGroup(
                addonName = "Provider Empty",
                addonId = "provider.empty",
                streams = emptyList(),
                isLoading = true,
                error = "Still loading",
            ),
        )

        val filtered = StreamSearchIndex(groups).filter(listOf("1080", "audio", "hdr10", "2026"))

        assertEquals(2, filtered.size)
        assertEquals(listOf(expected), filtered[0].streams)
        assertEquals("provider.empty", filtered[1].addonId)
        assertEquals(true, filtered[1].isLoading)
        assertEquals("Still loading", filtered[1].error)
    }

    @Test
    fun `search preserves original group and stream ordering`() {
        val first = StreamItem(name = "1080p first", addonName = "A", addonId = "a")
        val second = StreamItem(name = "1080p second", addonName = "A", addonId = "a")
        val third = StreamItem(name = "1080p third", addonName = "B", addonId = "b")
        val groups = listOf(
            AddonStreamGroup("A", "a", listOf(first, second)),
            AddonStreamGroup("B", "b", listOf(third)),
        )

        val filtered = StreamSearchIndex(groups).filter(listOf("1080"))

        assertEquals(listOf("a", "b"), filtered.map(AddonStreamGroup::addonId))
        assertEquals(listOf(first, second), filtered[0].streams)
        assertEquals(listOf(third), filtered[1].streams)
    }

    @Test
    fun `search cache reuses results for the same query and source list instance`() {
        val groups = listOf(
            AddonStreamGroup(
                addonName = "Provider",
                addonId = "provider",
                streams = listOf(StreamItem(name = "1080p", addonName = "Provider", addonId = "provider")),
            ),
        )
        val cache = StreamSearchIndexCache()

        val first = cache.filter(groups, listOf("1080"))
        val second = cache.filter(groups, listOf("1080"))

        assertSame(first, second)
    }

    @Test
    fun `search cache rebuilds when source group list instance changes`() {
        val groups = listOf(
            AddonStreamGroup(
                addonName = "Provider",
                addonId = "provider",
                streams = listOf(StreamItem(name = "1080p", addonName = "Provider", addonId = "provider")),
            ),
        )
        val replacement = groups.map { it }
        val cache = StreamSearchIndexCache()

        val first = cache.filter(groups, listOf("1080"))
        val second = cache.filter(replacement, listOf("1080"))

        assertNotSame(groups, replacement)
        assertNotSame(first, second)
        assertEquals(first, second)
    }

    @Test
    fun `blank search returns original groups and clears the prepared result cache`() {
        val groups = listOf(
            AddonStreamGroup(
                addonName = "Provider",
                addonId = "provider",
                streams = listOf(StreamItem(name = "1080p", addonName = "Provider", addonId = "provider")),
            ),
        )
        val cache = StreamSearchIndexCache()

        val first = cache.filter(groups, listOf("1080"))
        val blank = cache.filter(groups, emptyList())
        val afterBlank = cache.filter(groups, listOf("1080"))

        assertSame(groups, blank)
        assertNotSame(first, afterBlank)
        assertEquals(first, afterBlank)
    }
}
