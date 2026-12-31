package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamAutoPlaySelectorTest {
    @Test
    fun boundedTimeoutPreservesActualRegexMatchWhenAvailabilityPreviewOmitsPendingRows() {
        val direct = stream("Mixed", url = "https://example.test/1080.mkv", name = "1080p")
        val pending = stream("Mixed", name = "2160p", infoHash = "ab".repeat(20),
            cacheState = StreamDebridCacheState.CHECKING)
        val checked = pending.copy(debridCacheStatus = pending.debridCacheStatus?.copy(state = StreamDebridCacheState.CACHED))
        val preview = AddonStreamGroup("Mixed", "addon:Mixed", listOf(direct), isLoading = true, availabilityPreview = true)
        val final = preview.copy(streams = listOf(direct, checked), isLoading = false, availabilityPreview = false)
        fun evaluate(rows: List<StreamItem>, regex: String) = StreamAutoPlaySelector.evaluateAutoPlayStream(
            streams = rows, mode = StreamAutoPlayMode.REGEX_MATCH, regexPattern = regex,
            source = StreamAutoPlaySource.ALL_SOURCES, installedAddonNames = setOf("Mixed"),
            selectedAddons = emptySet(), selectedPlugins = emptySet(), debridEnabled = true,
            activeResolverProviderId = "premiumize",
        )
        val previewNoMatch = evaluate(preview.streams, "2160p")
        assertNull(previewNoMatch.stream)
        assertFalse(previewNoMatch.hasPendingDebridCandidate)
        assertFalse(shouldSettleTimedOutAutoPlay(previewNoMatch, listOf(preview)))
        assertTrue(evaluate(listOf(direct, pending), "2160p").hasPendingDebridCandidate)
        val previewMatch = evaluate(preview.streams, "1080p")
        assertTrue(previewMatch.stream === direct)
        assertTrue(shouldSettleTimedOutAutoPlay(previewMatch, listOf(preview)))
        val finalMatch = evaluate(final.streams, "2160p")
        assertTrue(finalMatch.stream === checked)
        assertTrue(shouldSettleTimedOutAutoPlay(finalMatch, listOf(final)))
    }

    @Test
    fun bingeEvaluationStopsAtTheFirstAdmittedReadyStream() {
        val other = stream("Allowed", url = "https://example.test/other", bingeGroup = "other")
        val excluded = stream("Excluded", url = "https://example.test/excluded", bingeGroup = "next")
        val pending = stream("Allowed", infoHash = "abc", cacheState = StreamDebridCacheState.CHECKING, bingeGroup = "next")
        val ready = stream("Allowed", url = "https://example.test/ready", bingeGroup = "next")
        val prefix = listOf(other, excluded, pending, ready)
        var reads = 0
        val rows = object : AbstractList<StreamItem>() {
            override val size = 10_000
            override fun get(index: Int): StreamItem {
                reads++
                return prefix.getOrNull(index) ?: other
            }
        }
        fun evaluate(group: String, prefer: Boolean = true) = StreamAutoPlaySelector.evaluateAutoPlayStream(
            rows, StreamAutoPlayMode.REGEX_MATCH, "[", StreamAutoPlaySource.INSTALLED_ADDONS_ONLY,
            installedAddonNames = setOf("Allowed", "Excluded"), selectedAddons = setOf("Allowed"),
            selectedPlugins = emptySet(), preferredBingeGroup = group, preferBingeGroupInSelection = prefer,
            bingeGroupOnly = true, activeResolverProviderId = "premiumize",
        )
        val result = evaluate(" next ")
        assertTrue(result.stream === ready)
        assertEquals(listOf(ready), result.readyStreams)
        assertFalse(result.hasPendingDebridCandidate)
        assertEquals(prefix.size, reads)
        assertEquals(StreamAutoPlayEvaluation(), evaluate("  "))
        assertEquals(StreamAutoPlayEvaluation(), evaluate("next", prefer = false))
        assertEquals(prefix.size, reads)
    }

    @Test
    fun progressiveOrderReadsEachStableSourceOnceAndPromotesLateDirectStreams() {
        var reads = 0
        fun counted(item: StreamItem) = object : AbstractList<StreamItem>() {
            override val size = 100
            override fun get(index: Int): StreamItem {
                reads++
                return item
            }
        }
        val names = List(32) { "Provider$it" }
        val order = StreamGroupOrder(names, emptySet())
        var groups = order.order(names.map { group(it, it) })
        names.forEachIndexed { index, name ->
            val next = groups.mapIndexed { i, previous ->
                if (index == i) previous.copy(streams = counted(stream(name, url = "https://example.org/$name")))
                else previous
            }
            groups = order.order(next)
            assertTrue(groups === next)
        }
        assertEquals(3_200, reads)
        val before = groups
        val direct = groups.last().copy(streams = counted(stream(names.last(), directDebrid = true)))
        val promoted = order.order(groups.dropLast(1) + direct)
        assertTrue(promoted.first() === direct)
        assertEquals(3_201, reads)
        assertTrue(order.order(promoted) === promoted)
        assertEquals(3_201, reads)
        // The order can see a different snapshot if a StateFlow update retries.
        assertTrue(order.order(before) === before)
        assertTrue(promoted.first() === direct)
    }

    @Test
    fun scraperMergesProbeOnlyIncomingRowsWhenThePriorGroupMatches() {
        var reads = 0
        fun counted(count: Int) = object : AbstractList<StreamItem>() {
            private val item = stream("Plugin", url = "https://example.org/row")
            override val size = count
            override fun get(index: Int): StreamItem {
                reads++
                return item
            }
        }
        val order = StreamGroupOrder(listOf("First"), emptySet())
        val first = group("a", "First")
        val plugin = group("plugin", "Plugin", streams = counted(100))
        val before = order.order(listOf(first, plugin))
        assertEquals(100, reads)
        val larger = plugin.copy(streams = counted(110))
        val after = order.order(listOf(first, larger), before, counted(10))
        assertTrue(after.last() === larger)
        assertEquals(110, reads)
        val direct = stream("Plugin", directDebrid = true)
        val promoted = larger.copy(streams = listOf(direct) + larger.streams)
        assertTrue(order.order(listOf(first, promoted), after, listOf(direct)).first() === promoted)
        // The previous slot now belongs to another group. Recheck the whole group.
        val readsBeforeRetry = reads
        val retry = order.order(listOf(first, larger), before, counted(10))
        assertTrue(retry.last() === larger)
        assertEquals(readsBeforeRetry + 110, reads)
    }

    @Test
    fun progressiveOrderingMatchesStableBucketsForMixedProviders() {
        val random = kotlin.random.Random(4719)
        val preferred = setOf("priority", DOWNLOADED_ADDON_ID)
        val installed = listOf("B", "A", "B")
        val order = StreamGroupOrder(installed, preferred)
        fun source(): AddonStreamGroup {
            val name = listOf("A", "B", "Plugin").random(random)
            val id = listOf("priority", "debrid:service", "addon:A", "plugin", DOWNLOADED_ADDON_ID).random(random)
            val row = stream(name, directDebrid = random.nextBoolean())
            return group(id, name, streams = listOf(if (random.nextBoolean()) row else row.copy(addonId = "plugin")))
        }
        fun priority(group: AddonStreamGroup): Int = when {
            group.isLocalDownload -> -3
            group.addonId in preferred -> -2
            group.addonId.startsWith("debrid:") ||
                group.streams.any { it.isAddonDebridCandidate && it.isDirectDebridStream } -> -1
            else -> installed.indexOf(group.addonName).takeIf { it >= 0 } ?: Int.MAX_VALUE
        }
        var groups = List(16) { source() }
        repeat(250) { step ->
            if (step % 11 == 0) groups = List(random.nextInt(20)) { source() }
            if (step % 3 == 0) groups = groups.shuffled(random)
            val slot = random.nextInt(groups.size + 1)
            val next = groups.mapIndexed { index, old -> if (index == slot) source() else old }
            val expected = next.sortedBy { priority(it) }
            groups = order.order(next)
            assertEquals(expected.size, groups.size)
            expected.forEachIndexed { index, group -> assertTrue(group === groups[index]) }
        }
    }

    @Test
    fun `first-only selection does not inspect unused stream tail in first or regex mode`() {
        val direct = stream("Direct", url = "https://example.test/first.mp4", name = "Movie 1080p")
        val excluded = stream("Other", url = "https://example.test/excluded.mp4", name = "Movie 1080p")
        for (mode in listOf(StreamAutoPlayMode.FIRST_STREAM, StreamAutoPlayMode.REGEX_MATCH)) {
            var reads = 0
            val candidates = object : AbstractList<StreamItem>() {
                override val size = 1_000
                override fun get(index: Int): StreamItem {
                    reads++
                    return if (index == 0) excluded else direct
                }
            }
            val result = StreamAutoPlaySelector.selectAutoPlayStream(
                streams = candidates,
                mode = mode,
                regexPattern = "1080p",
                source = StreamAutoPlaySource.INSTALLED_ADDONS_ONLY,
                installedAddonNames = setOf("Direct", "Other"),
                selectedAddons = setOf("Direct"),
                selectedPlugins = emptySet(),
            )
            assertEquals(direct, result)
            assertEquals(2, reads, "Only excluded then first ready stream should be inspected in $mode.")
        }
    }

    @Test
    fun `manual mode avoids scanning unused sources unless binge-only was requested`() {
        val direct = stream("Direct", url = "https://example.test/first.mp4", bingeGroup = "next")
        var reads = 0
        val candidates = object : AbstractList<StreamItem>() {
            override val size = 1_000
            override fun get(index: Int): StreamItem { reads++; return direct }
        }
        assertNull(StreamAutoPlaySelector.selectAutoPlayStream(
            candidates, StreamAutoPlayMode.MANUAL, "", StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Direct"), selectedAddons = emptySet(), selectedPlugins = emptySet(),
        ))
        assertEquals(0, reads)
        assertEquals(StreamAutoPlayEvaluation(), StreamAutoPlaySelector.evaluateAutoPlayStream(
            candidates, StreamAutoPlayMode.MANUAL, "", StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Direct"), selectedAddons = emptySet(), selectedPlugins = emptySet(),
        ))
        assertEquals(0, reads)
        assertEquals(direct, StreamAutoPlaySelector.selectAutoPlayStream(
            candidates, StreamAutoPlayMode.MANUAL, "", StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Direct"), selectedAddons = emptySet(), selectedPlugins = emptySet(),
            preferredBingeGroup = "next", preferBingeGroupInSelection = true, bingeGroupOnly = true,
        ))
        assertEquals(1, reads)
    }

    @Test
    fun `first-only regex selection preserves invalid-pattern rejection even with preferred group`() {
        val preferred = stream("Direct", url = "https://example.test/preferred.mp4", bingeGroup = "next")
        assertNull(StreamAutoPlaySelector.selectAutoPlayStream(
            listOf(preferred), StreamAutoPlayMode.REGEX_MATCH, "[", StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Direct"), selectedAddons = emptySet(), selectedPlugins = emptySet(),
            preferredBingeGroup = "next", preferBingeGroupInSelection = true,
        ))
    }


    @Test
    fun `binge-only evaluation keeps pending matching debrid candidates open`() {
        val unrelatedPending = stream(
            addonName = "Torrentio",
            name = "Other episode",
            bingeGroup = "other-group",
            infoHash = "hash-other",
            cacheState = StreamDebridCacheState.CHECKING,
        )
        val matchingPending = stream(
            addonName = "Torrentio",
            name = "Next episode",
            bingeGroup = "same-group",
            infoHash = "hash-next",
            cacheState = StreamDebridCacheState.CHECKING,
        )

        val evaluation = StreamAutoPlaySelector.evaluateAutoPlayStream(
            streams = listOf(unrelatedPending, matchingPending),
            mode = StreamAutoPlayMode.MANUAL,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Torrentio"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            preferredBingeGroup = "same-group",
            preferBingeGroupInSelection = true,
            bingeGroupOnly = true,
            debridEnabled = true,
            activeResolverProviderId = "premiumize",
        )

        assertNull(evaluation.stream)
        assertTrue(evaluation.hasPendingDebridCandidate)
    }

    @Test
    fun `manual mode can select only a ready preferred binge group when explicitly requested`() {
        val unrelated = stream(
            addonName = "AddonA",
            url = "https://example.com/unrelated.m3u8",
            bingeGroup = "other-group",
        )
        val preferred = stream(
            addonName = "AddonB",
            url = "https://example.com/preferred.m3u8",
            bingeGroup = "same-group",
        )

        val evaluation = StreamAutoPlaySelector.evaluateAutoPlayStream(
            streams = listOf(unrelated, preferred),
            mode = StreamAutoPlayMode.MANUAL,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("AddonA", "AddonB"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            preferredBingeGroup = "same-group",
            preferBingeGroupInSelection = true,
            bingeGroupOnly = true,
        )

        assertEquals(preferred, evaluation.stream)
        assertEquals(listOf(preferred), evaluation.readyStreams)
        assertFalse(evaluation.hasPendingDebridCandidate)
    }

    @Test
    fun `orders preferred groups before direct addon and plugin groups while preserving ties`() {
        val groups = listOf(
            group("plugin-first", "PluginFirst"),
            group("addon-a-first", "AddonA"),
            group("preferred-addon", "AddonA"),
            group("debrid-id", "Debrid", addonId = "debrid:provider"),
            group("addon-b", "AddonB"),
            group(
                "direct-addon",
                "DirectAddon",
                addonId = "addon:DirectAddon",
                streams = listOf(stream(addonName = "DirectAddon", directDebrid = true)),
            ),
            group("preferred-plugin", "PluginPreferred"),
            group("plugin-second", "PluginSecond"),
            group("addon-a-second", "AddonA"),
        )

        val ordered = StreamAutoPlaySelector.orderAddonStreams(
            groups = groups,
            installedOrder = listOf("AddonB", "AddonA", "AddonB", "DirectAddon"),
            preferredGroupIds = setOf("preferred-addon", "preferred-plugin"),
        )

        assertEquals(
            listOf(
                groups[2],
                groups[6],
                groups[3],
                groups[5],
                groups[4],
                groups[1],
                groups[8],
                groups[0],
                groups[7],
            ),
            ordered,
        )
    }

    @Test
    fun `local downloads stay first when progressive groups are reordered`() {
        val preferred = group("preferred", "Preferred", streams = listOf(
            stream("Preferred", url = "https://example.com/network.mkv"),
        ))
        val debrid = group("debrid", "Debrid", addonId = "debrid:provider", streams = listOf(
            stream("Debrid", url = "https://example.com/debrid.mkv"),
        ))
        val local = stream("Downloaded", url = "file:///movie.mkv").copy(addonId = DOWNLOADED_ADDON_ID)
        val localGroup = group("local", "Downloaded", addonId = DOWNLOADED_ADDON_ID, streams = listOf(local))
        val secondLocal = group("local2", "Downloaded", addonId = DOWNLOADED_ADDON_ID, streams = listOf(
            stream("Downloaded", url = "file:///other.mkv").copy(addonId = DOWNLOADED_ADDON_ID),
        ))
        val plugin = group("plugin", "Plugin", streams = listOf(
            stream("Plugin", url = "https://example.com/plugin.mkv"),
        ))
        val groups = listOf(preferred, debrid, localGroup, plugin, secondLocal)
        for (installedOrder in listOf(emptyList(), listOf("Preferred", "Preferred"))) {
            for (preferredIds in listOf(setOf("preferred"), setOf("preferred", DOWNLOADED_ADDON_ID))) {
                val ordered = StreamAutoPlaySelector.orderAddonStreams(groups, installedOrder, preferredIds)
                assertEquals(listOf(localGroup, secondLocal, preferred, debrid, plugin), ordered)
                val evaluation = StreamAutoPlaySelector.evaluateAutoPlayStream(
                    streams = ordered.flatMap { it.streams },
                    mode = StreamAutoPlayMode.FIRST_STREAM,
                    regexPattern = "",
                    source = StreamAutoPlaySource.ALL_SOURCES,
                    installedAddonNames = installedOrder.toSet(),
                    selectedAddons = emptySet(),
                    selectedPlugins = emptySet(),
                )
                assertEquals(local, evaluation.stream)
            }
        }
    }

    @Test
    fun `without installed order keeps non-debrid group order`() {
        val groups = listOf(
            group("plugin-first", "PluginFirst"),
            group("debrid-first", "Debrid", addonId = "debrid:first"),
            group("addon", "AddonA"),
            group(
                "direct-addon",
                "DirectAddon",
                addonId = "addon:DirectAddon",
                streams = listOf(stream(addonName = "DirectAddon", directDebrid = true)),
            ),
            group("plugin-second", "PluginSecond"),
        )

        val ordered = StreamAutoPlaySelector.orderAddonStreams(
            groups = groups,
            installedOrder = emptyList(),
        )

        assertEquals(
            listOf("debrid:first", "addon:DirectAddon", "plugin-first", "addon", "plugin-second"),
            ordered.map { it.addonId },
        )
    }

    @Test
    fun `installed addon source respects selected addon filters`() {
        val excluded = stream(addonName = "AddonA", url = "https://example.com/excluded.m3u8")
        val selected = stream(addonName = "AddonB", url = "https://example.com/selected.m3u8")
        val plugin = stream(addonName = "Plugin", url = "https://example.com/plugin.m3u8")

        val result = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(excluded, plugin, selected),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.INSTALLED_ADDONS_ONLY,
            installedAddonNames = setOf("AddonA", "AddonB"),
            selectedAddons = setOf("AddonB"),
            selectedPlugins = emptySet(),
        )

        assertEquals(selected, result)
    }

    @Test
    fun `binge group preference stays first and excludes structurally equal duplicates`() {
        val preferred = stream(
            addonName = "AddonA",
            url = "https://example.com/preferred.m3u8",
            bingeGroup = "same-group",
        )
        val duplicate = preferred.copy()
        val later = stream(
            addonName = "AddonB",
            url = "https://example.com/later.m3u8",
        )

        val evaluation = StreamAutoPlaySelector.evaluateAutoPlayStream(
            streams = listOf(preferred, duplicate, later),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("AddonA", "AddonB"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            preferredBingeGroup = "same-group",
            preferBingeGroupInSelection = true,
        )

        assertEquals(preferred, evaluation.stream)
        assertEquals(listOf(preferred, later), evaluation.readyStreams)
    }

    @Test
    fun `bingeGroup-first selects matching stream before first stream mode`() {
        val first = stream(
            addonName = "AddonA",
            url = "https://example.com/first.m3u8",
            name = "1080p",
            bingeGroup = "other-group",
        )
        val preferred = stream(
            addonName = "AddonB",
            url = "https://example.com/preferred.m3u8",
            name = "720p",
            bingeGroup = "same-group",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(first, preferred),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("AddonA", "AddonB"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            preferredBingeGroup = "same-group",
            preferBingeGroupInSelection = true,
        )

        assertEquals(preferred, selected)
    }

    @Test
    fun `falls back to normal mode when no bingeGroup match exists`() {
        val first = stream(
            addonName = "AddonA",
            url = "https://example.com/first.m3u8",
            name = "First",
            bingeGroup = "group-a",
        )
        val second = stream(
            addonName = "AddonB",
            url = "https://example.com/second.m3u8",
            name = "Second",
            bingeGroup = "group-b",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(first, second),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("AddonA", "AddonB"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            preferredBingeGroup = "missing-group",
            preferBingeGroupInSelection = true,
        )

        assertEquals(first, selected)
    }

    @Test
    fun `bingeGroup-first respects source and addon plugin filters`() {
        val filteredOutAddonMatch = stream(
            addonName = "AddonFilteredOut",
            url = "https://example.com/addon-match.m3u8",
            bingeGroup = "same-group",
        )
        val allowedPluginMatch = stream(
            addonName = "PluginAllowed",
            url = "https://example.com/plugin-match.m3u8",
            bingeGroup = "same-group",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(filteredOutAddonMatch, allowedPluginMatch),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ENABLED_PLUGINS_ONLY,
            installedAddonNames = setOf("AddonFilteredOut"),
            selectedAddons = emptySet(),
            selectedPlugins = setOf("PluginAllowed"),
            preferredBingeGroup = "same-group",
            preferBingeGroupInSelection = true,
        )

        assertEquals(allowedPluginMatch, selected)
    }

    @Test
    fun `blank preferredBingeGroup behaves as disabled`() {
        val first = stream(
            addonName = "AddonA",
            url = "https://example.com/first.m3u8",
            bingeGroup = "group-a",
        )
        val second = stream(
            addonName = "AddonB",
            url = "https://example.com/second.m3u8",
            bingeGroup = "group-b",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(first, second),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("AddonA", "AddonB"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            preferredBingeGroup = "   ",
            preferBingeGroupInSelection = true,
        )

        assertEquals(first, selected)
    }

    @Test
    fun `manual mode remains manual even with matching bingeGroup`() {
        val matched = stream(
            addonName = "AddonA",
            url = "https://example.com/match.m3u8",
            bingeGroup = "same-group",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(matched),
            mode = StreamAutoPlayMode.MANUAL,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("AddonA"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            preferredBingeGroup = "same-group",
            preferBingeGroupInSelection = true,
        )

        assertNull(selected)
    }

    @Test
    fun `first stream mode can select direct debrid candidate without resolved URL`() {
        val directDebrid = stream(
            addonName = "Torbox Instant",
            url = null,
            name = "TB Instant",
            directDebrid = true,
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(directDebrid),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = emptySet(),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
        )

        assertEquals(directDebrid, selected)
    }

    @Test
    fun `first stream mode does not auto select external url browser link`() {
        val external = stream(
            addonName = "External Addon",
            externalUrl = "https://example.com/watch",
            name = "Watch on site",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(external),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("External Addon"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
        )

        assertNull(selected)
    }

    @Test
    fun `timeout evaluation keeps pending regex debrid candidate open`() {
        val pending = stream(
            addonName = "Torrentio",
            name = "The Show 1080p",
            infoHash = "hash-pending",
            cacheState = StreamDebridCacheState.CHECKING,
        )

        val evaluation = StreamAutoPlaySelector.evaluateAutoPlayStream(
            streams = listOf(pending),
            mode = StreamAutoPlayMode.REGEX_MATCH,
            regexPattern = "1080p",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Torrentio"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            debridEnabled = true,
            activeResolverProviderId = "premiumize",
        )

        assertNull(evaluation.stream)
        assertTrue(evaluation.hasPendingDebridCandidate)
    }

    @Test
    fun `timeout evaluation still selects direct link while debrid candidate is pending`() {
        val pending = stream(
            addonName = "Torrentio",
            name = "The Show 1080p",
            infoHash = "hash-pending",
            cacheState = StreamDebridCacheState.CHECKING,
        )
        val direct = stream(
            addonName = "Direct Addon",
            url = "https://example.com/video.mp4",
            name = "The Show 1080p",
        )

        val evaluation = StreamAutoPlaySelector.evaluateAutoPlayStream(
            streams = listOf(pending, direct),
            mode = StreamAutoPlayMode.REGEX_MATCH,
            regexPattern = "1080p",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Torrentio", "Direct Addon"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            debridEnabled = true,
            activeResolverProviderId = "premiumize",
        )

        assertEquals(direct, evaluation.stream)
        assertFalse(evaluation.hasPendingDebridCandidate)
    }

    @Test
    fun `direct debrid candidate must match active resolver`() {
        val torbox = stream(
            addonName = "Comet",
            name = "TB Instant",
            directDebrid = true,
            directDebridService = "torbox",
        )

        val evaluation = StreamAutoPlaySelector.evaluateAutoPlayStream(
            streams = listOf(torbox),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Comet"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            debridEnabled = true,
            activeResolverProviderId = "premiumize",
        )

        assertNull(evaluation.stream)
        assertFalse(evaluation.hasPendingDebridCandidate)
    }

    @Test
    fun `nested exclusions do not crash regex selection`() {
        val stream = stream(
            addonName = "Direct Addon",
            url = "https://example.com/video.mp4",
            name = "Movie 1080p WEB",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(stream),
            mode = StreamAutoPlayMode.REGEX_MATCH,
            regexPattern = "^(?!.*\\b(CAM(?!RIP)|TS)\\b).*1080p",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Direct Addon"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
        )

        assertEquals(stream, selected)
    }

    private fun group(
        id: String,
        addonName: String,
        addonId: String = id,
        streams: List<StreamItem> = emptyList(),
    ): AddonStreamGroup = AddonStreamGroup(
        addonName = addonName,
        addonId = addonId,
        streams = streams,
    )

    private fun stream(
        addonName: String,
        url: String? = null,
        externalUrl: String? = null,
        name: String? = null,
        bingeGroup: String? = null,
        directDebrid: Boolean = false,
        directDebridService: String = "torbox",
        infoHash: String? = null,
        cacheState: StreamDebridCacheState? = null,
    ): StreamItem = StreamItem(
        name = name,
        url = url,
        externalUrl = externalUrl,
        infoHash = infoHash,
        addonName = addonName,
        addonId = "addon:$addonName",
        clientResolve = if (directDebrid) {
            StreamClientResolve(
                type = "debrid",
                service = directDebridService,
                isCached = true,
                infoHash = "hash",
            )
        } else {
            null
        },
        debridCacheStatus = cacheState?.let { state ->
            StreamDebridCacheStatus(
                providerId = "premiumize",
                providerName = "Premiumize",
                state = state,
            )
        },
        behaviorHints = StreamBehaviorHints(
            bingeGroup = bingeGroup,
        ),
    )
}
