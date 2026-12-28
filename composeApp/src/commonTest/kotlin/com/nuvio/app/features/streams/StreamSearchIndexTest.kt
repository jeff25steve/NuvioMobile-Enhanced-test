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
    fun indexedStreamListsAreReusedForUnchangedProviderGroups() {
        val firstStream = StreamItem(name = "1080p movie", addonName = "A", addonId = "a")
        val secondStream = StreamItem(name = "1080p episode", addonName = "B", addonId = "b")
        val groupA = AddonStreamGroup("A", "a", listOf(firstStream))
        val groupB = AddonStreamGroup("B", "b", listOf(secondStream))
        val previous = StreamSearchIndex(listOf(groupA, groupB)).indexedGroups
        val updatedGroupB = groupB.copy(
            streams = listOf(StreamItem(name = "4K episode", addonName = "B", addonId = "b")),
        )
        val addedGroupC = AddonStreamGroup(
            "C",
            "c",
            listOf(StreamItem(name = "1080p series", addonName = "C", addonId = "c")),
        )

        val next = reconcileIndexedStreamGroups(
            groups = listOf(groupA, updatedGroupB, addedGroupC),
            previous = previous,
        )

        assertSame(previous[0].indexedStreams, next[0].indexedStreams)
        assertNotSame(previous[1].indexedStreams, next[1].indexedStreams)
        assertEquals(listOf("4K episode"), next[1].indexedStreams.map { it.stream.name })
        assertEquals(listOf("1080p series"), next[2].indexedStreams.map { it.stream.name })
    }

    @Test
    fun unchangedProviderResultsAreReusedWhenAnotherProviderArrives() {
        val first = StreamItem(name = "1080p first", addonName = "A", addonId = "a")
        val second = StreamItem(name = "1080p second", addonName = "B", addonId = "b")
        val initialGroups = listOf(
            AddonStreamGroup("A", "a", listOf(first)),
            AddonStreamGroup("B", "b", listOf(second)),
        )
        val cache = StreamSearchIndexCache()
        val initial = cache.filter(initialGroups, listOf("1080"))
        val third = StreamItem(name = "1080p third", addonName = "C", addonId = "c")

        val updated = cache.filter(
            initialGroups + AddonStreamGroup("C", "c", listOf(third)),
            listOf("1080"),
        )

        assertSame(initial[0].streams, updated[0].streams)
        assertSame(initial[1].streams, updated[1].streams)
        assertEquals(listOf(third), updated[2].streams)
    }

    @Test
    fun replacingOneProviderRefiltersOnlyThatProviderForTheSameQuery() {
        val first = StreamItem(name = "1080p first", addonName = "A", addonId = "a")
        val second = StreamItem(name = "720p second", addonName = "B", addonId = "b")
        val initialGroups = listOf(
            AddonStreamGroup("A", "a", listOf(first)),
            AddonStreamGroup("B", "b", listOf(second)),
        )
        val cache = StreamSearchIndexCache()
        val initial = cache.filter(initialGroups, listOf("1080"))
        val replacement = StreamItem(name = "1080p replacement", addonName = "B", addonId = "b")

        val updated = cache.filter(
            listOf(
                initialGroups[0],
                initialGroups[1].copy(streams = listOf(replacement)),
            ),
            listOf("1080"),
        )

        assertSame(initial[0].streams, updated[0].streams)
        assertEquals(listOf(replacement), updated[1].streams)
        assertNotSame(initial[1].streams, updated[1].streams)
    }

    @Test
    fun metadataOnlyProviderUpdatesReuseFilteredStreamsAndRefreshGroupState() {
        val first = StreamItem(name = "1080p first", addonName = "A", addonId = "a")
        val loadingGroup = AddonStreamGroup(
            addonName = "A",
            addonId = "a",
            streams = listOf(first),
            isLoading = true,
            error = "Still loading",
        )
        val cache = StreamSearchIndexCache()
        val initial = cache.filter(listOf(loadingGroup), listOf("1080"))
        val completedGroup = loadingGroup.copy(isLoading = false, error = null)

        val updated = cache.filter(listOf(completedGroup), listOf("1080"))

        assertSame(initial[0].streams, updated[0].streams)
        assertEquals(false, updated[0].isLoading)
        assertEquals(null, updated[0].error)
    }


    @Test
    fun reorderingProviderGroupsKeepsTheNewOrderAndReusesTheirFilteredStreams() {
        val first = StreamItem(name = "1080p first", addonName = "A", addonId = "a")
        val second = StreamItem(name = "1080p second", addonName = "B", addonId = "b")
        val initialGroups = listOf(
            AddonStreamGroup("A", "a", listOf(first)),
            AddonStreamGroup("B", "b", listOf(second)),
        )
        val cache = StreamSearchIndexCache()
        val initial = cache.filter(initialGroups, listOf("1080"))

        val updated = cache.filter(initialGroups.reversed(), listOf("1080"))

        assertEquals(listOf("b", "a"), updated.map(AddonStreamGroup::addonId))
        assertSame(initial[1].streams, updated[0].streams)
        assertSame(initial[0].streams, updated[1].streams)
    }

    @Test
    fun changingSearchTermsRefiltersEveryProviderWithoutReusingStaleMatches() {
        val first = StreamItem(name = "1080p first", addonName = "A", addonId = "a")
        val second = StreamItem(name = "4K second", addonName = "B", addonId = "b")
        val groups = listOf(
            AddonStreamGroup("A", "a", listOf(first)),
            AddonStreamGroup("B", "b", listOf(second)),
        )
        val cache = StreamSearchIndexCache()

        val initial = cache.filter(groups, listOf("1080"))
        val updated = cache.filter(groups, listOf("4k"))

        assertEquals(listOf(first), initial[0].streams)
        assertEquals(emptyList(), updated[0].streams)
        assertEquals(listOf(second), updated[1].streams)
    }

    @Test
    fun duplicateProviderIdsUseSeparateOccurrenceKeysAndNeverShareDifferentStreamLists() {
        val first = AddonStreamGroup(
            addonName = "A first",
            addonId = "duplicate",
            streams = listOf(StreamItem(name = "1080p first", addonName = "A", addonId = "duplicate")),
        )
        val second = AddonStreamGroup(
            addonName = "A second",
            addonId = "duplicate",
            streams = listOf(StreamItem(name = "720p second", addonName = "A", addonId = "duplicate")),
        )
        val previous = StreamSearchIndex(listOf(first, second)).indexedGroups
        val replacementSecond = second.copy(
            streams = listOf(StreamItem(name = "4K second", addonName = "A", addonId = "duplicate")),
        )

        val updated = reconcileIndexedStreamGroups(
            groups = listOf(first, replacementSecond),
            previous = previous,
        )

        assertNotSame(updated[0].indexedStreams, updated[1].indexedStreams)
        assertSame(previous[0].indexedStreams, updated[0].indexedStreams)
        assertNotSame(previous[1].indexedStreams, updated[1].indexedStreams)
        assertEquals(listOf("1080p first"), updated[0].indexedStreams.map { it.stream.name })
        assertEquals(listOf("4K second"), updated[1].indexedStreams.map { it.stream.name })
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

    @Test
    fun equivalentSearchesKeepResultsUntilTheStreamSnapshotChanges() {
        val first = StreamItem(name = "1080p HDR", addonName = "A", addonId = "a")
        val group = AddonStreamGroup("A", "a", listOf(first))
        val groups = listOf(group)
        val cache = StreamSearchIndexCache()
        val initial = cache.filter(groups, listOf("1080p", "hdr"))
        val equivalent = listOf("hdr", "1080", "1080p", "hdr")
        assertSame(initial, cache.filter(groups, equivalent))

        val loading = group.copy(isLoading = true)
        val updated = cache.filter(listOf(loading), equivalent)
        assertSame(initial.single().streams, updated.single().streams)
        assertEquals(true, updated.single().isLoading)
        val replacement = group.copy(streams = listOf(first.copy(name = "1080p SDR")))
        assertEquals(emptyList(), cache.filter(listOf(replacement), equivalent).single().streams)
    }

    @Test
    fun onlyUnprovenTermsApplyToEarlierMatchesButNewProvidersNeedEveryTerm() {
        val oldTerms = listOf("1080p", "hevc")
        val refined = listOf("1080p", "hevc", "1080", "hdr")
        assertEquals(listOf("hdr"), additionalStreamSearchTerms(oldTerms, refined))
        assertEquals(null, additionalStreamSearchTerms(refined, oldTerms))
        assertEquals(null, additionalStreamSearchTerms(oldTerms, listOf("720", "hevc")))

        val first = StreamItem(name = "1080p HEVC HDR", addonName = "A", addonId = "a")
        val other = first.copy(name = "720p HDR")
        val original = AddonStreamGroup("A", "a", listOf(other, first, other, first))
        val arriving = AddonStreamGroup("B", "b", listOf(other, first))
        val cache = StreamSearchIndexCache()
        cache.filter(listOf(original), oldTerms)
        val groups = listOf(arriving, original.copy(isLoading = false))
        val result = cache.filter(groups, refined)
        assertEquals(listOf(first), result.first().streams)
        assertEquals(listOf(first, first), result.last().streams)
        assertEquals(StreamSearchIndex(groups).filter(refined), result)
        assertEquals(StreamSearchIndex(groups).filter(listOf("hdr")), cache.filter(groups, listOf("hdr")))
    }

    @Test
    fun narrowingSearchChecksOnlyPreviousMatches() {
        val streams = List(1000) { index ->
            StreamItem(name = if (index % 100 == 0) "1080p HDR" else "720p", addonName = "A", addonId = "a")
        }
        val index = StreamSearchIndex(listOf(AddonStreamGroup("A", "a", streams)))
        val previous = index.filter(listOf("1080")).single().streams
        var checked = 0
        val narrowed = filterIndexedStreamItems(index.indexedGroups.single().indexedStreams, previous) { indexed ->
            checked++
            indexed.searchableText.contains("hdr")
        }
        assertEquals(10, checked)
        assertEquals(previous, narrowed)
    }

    @Test
    fun progressiveTypingAlwaysMatchesAFullSearchIncludingBackspaceAndProviderChanges() {
        val repeated = StreamItem(name = "1080p HDR", addonName = "A", addonId = "a")
        val first = AddonStreamGroup(
            "A", "a", listOf(
                repeated,
                StreamItem(name = "720p HDR", addonName = "A", addonId = "a"),
                repeated,
                StreamItem(name = "720p SDR", addonName = "A", addonId = "a"),
                StreamItem(name = "480p SDR", addonName = "A", addonId = "a"),
            ),
        )
        val second = AddonStreamGroup("B", "b", listOf(StreamItem(name = "1080p SDR", addonName = "B", addonId = "b")))
        val initial = listOf(first, second)
        val changed = initial + AddonStreamGroup("C", "c", listOf(StreamItem(name = "1080p HDR", addonName = "C", addonId = "c")))
        val cache = StreamSearchIndexCache()
        for ((groups, terms) in listOf(
            initial to listOf("1"), initial to listOf("1080"), initial to listOf("1080", "h"),
            initial to listOf("1080", "hdr"), changed to listOf("1080", "hdr"),
            changed to listOf("1080"), changed to listOf("720"), changed to listOf("hdr"),
            initial to listOf("hdr", "1080"), initial to listOf("1080", "hdr"),
        )) {
            assertEquals(StreamSearchIndex(groups).filter(terms), cache.filter(groups, terms))
        }
    }

}
