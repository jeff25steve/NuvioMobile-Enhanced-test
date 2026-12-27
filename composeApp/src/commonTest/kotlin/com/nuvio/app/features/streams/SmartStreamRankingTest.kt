package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull
import kotlin.test.assertSame

class SmartStreamRankingTest {
    @Test
    fun previewReusesOnlyUnchangedRowsUnderTheSameTarget() {
        val device = SmartDeviceProfile(
            SmartScreenInfo(1920, 1080, emptySet(), true, false, false, externalDisplay = false, isTablet = false),
            onWifi = true,
            memoryMb = 8192,
        )
        val settings = SmartStreamSettings()
        val target = SmartStreamRanking.target(device, settings).copy(languages = listOf("en"))
        var visits = 0
        val preview = SmartAutoPlayPreview { rows, current ->
            visits += rows.size
            SmartStreamRanking.rankForAutoPlay(
                rows, settings, device, debridEnabled = true, isEpisode = false, bestOnly = true, target = current,
            ).ranked.firstOrNull()
        }
        val a = AddonStreamGroup("A", "a", listOf(stream("A", "1080p", "https://example.org/a")))
        val b = AddonStreamGroup("B", "b", listOf(stream("B", "720p", null)))
        val empty = AddonStreamGroup("C", "c", emptyList(), isLoading = true)
        val added = b.copy(streams = listOf(stream("B", "720p", "https://example.org/b")))
        preview.bestInfo(listOf(a, b, empty), target)
        assertEquals(2, visits)
        preview.bestInfo(listOf(empty, b, a.copy(isLoading = false)), target.copy())
        assertEquals(2, visits)
        preview.bestInfo(listOf(added, a), target)
        assertEquals(3, visits)
        preview.bestInfo(listOf(added, a), target.copy(languages = listOf("es")))
        assertEquals(5, visits)
    }

    @Test
    fun progressivePreviewVisitsEachPublishedListOnce() {
        val target = SmartTarget(1080, null, 4.0, 12.0, saveData = false)
        var visits = 0
        val preview = SmartAutoPlayPreview { rows, _ ->
            visits += rows.size
            null // An empty selection is reusable too.
        }
        val groups = MutableList(32) { AddonStreamGroup("Provider", "id:$it", emptyList(), isLoading = true) }
        var flatVisits = 0
        for (index in 0 until groups.lastIndex) {
            val rows = List(100) { stream("Provider", "1080p", null) }
            groups[index] = groups[index].copy(streams = rows, isLoading = false)
            flatVisits += groups.sumOf { it.streams.size }
            assertNull(preview.bestInfo(groups, target))
        }
        assertEquals(49_600, flatVisits)
        assertEquals(3_100, visits)
    }

    @Test
    fun scraperInsertionsScoreOnlyNewRowsAndKeepDisplayTies() {
        val target = SmartTarget(1080, null, 4.0, 12.0, saveData = false)
        var visits = 0
        val preview = SmartAutoPlayPreview { rows, _ ->
            visits += rows.size
            rows.firstOrNull()?.let { SmartRankedStream(it, SmartStreamQuality.cached(it), 10.0, 0) }
        }
        var rows = emptyList<StreamItem>()
        var change: ScraperInsertion? = null
        fun publish(source: String, label: String) {
            val item = stream("Plugin", label, "https://example.org/$source").copy(sourceName = source)
            change = null
            rows = rows.mergeScraperStreams(listOf(item)) { change = it }
            val group = AddonStreamGroup("Plugin", "plugin", rows)
            val actual = preview.bestInfo(listOf(group), target, change)
            assertEquals(SmartStreamQuality.cached(rows.first()), actual)
        }
        publish("Bravo", "1080p")
        publish("Delta", "720p")
        publish("Charlie", "720p")
        publish("Alpha", "720p")
        assertEquals(4, visits)
        // A retry or unrelated replacement cannot use the old insertion.
        val replacement = listOf(stream("Plugin", "1080p", "https://example.org/replacement"))
        val group = AddonStreamGroup("Plugin", "plugin", replacement)
        assertEquals(SmartStreamQuality.cached(replacement.first()), preview.bestInfo(listOf(group), target, change))
        assertEquals(5, visits)
        publish("ALPHA", "720p")
        assertNull(change)
        assertEquals(10, visits)
    }

    @Test
    fun progressivePreviewAgreesWithFullSettlementAcrossReordersAndReplacements() {
        val device = SmartDeviceProfile(
            SmartScreenInfo(1920, 1080, emptySet(), true, false, false, externalDisplay = false, isTablet = false),
            onWifi = true,
            memoryMb = 8192,
        )
        val settings = SmartStreamSettings()
        val target = SmartStreamRanking.target(device, settings)
        fun rank(rows: List<StreamItem>, bestOnly: Boolean, current: SmartTarget) =
            SmartStreamRanking.rankForAutoPlay(
                rows, settings, device, debridEnabled = false, isEpisode = true,
                preferredBingeGroup = "match", bestOnly = bestOnly, target = current,
            )
        val preview = SmartAutoPlayPreview { rows, current -> rank(rows, true, current).ranked.firstOrNull() }
        val random = kotlin.random.Random(5682)
        var groups = List(8) { AddonStreamGroup("Source", "addon:${it % 7}", emptyList()) }
        repeat(150) { step ->
            val replace = random.nextInt(groups.size)
            val rows = List(random.nextInt(12)) { index ->
                stream(
                    "Source",
                    listOf("1080p", "720p", "4K HEVC", "cam").random(random),
                    if (index % 5 == 0) null else "https://example.org/$step/$index",
                    cacheState = listOf(null, StreamDebridCacheState.NOT_CACHED, StreamDebridCacheState.CACHED).random(random),
                ).copy(behaviorHints = StreamBehaviorHints(bingeGroup = if (index % 4 == 0) "match" else null))
            }
            groups = groups.mapIndexed { i, group -> if (i == replace) group.copy(streams = rows) else group }
            if (step % 4 == 0) groups = groups.shuffled(random)
            val expected = rank(groups.flatMap { it.streams }, false, target).ranked.firstOrNull()?.info
            assertEquals(expected, preview.bestInfo(groups, target))
        }
    }

    @Test
    fun bestOnlyMatchesFullRankingAcrossFallbacksFiltersAndTies() {
        val device = SmartDeviceProfile(
            SmartScreenInfo(1920, 1080, emptySet(), true, false, false, externalDisplay = false, isTablet = false),
            onWifi = true,
            memoryMb = 8192,
        )
        val random = kotlin.random.Random(412)
        repeat(150) { trial ->
            val rows = List(random.nextInt(35)) { index ->
                stream(
                    "Provider",
                    listOf("1080p", "4K HEVC", "720p", "cam", "Unknown").random(random),
                    if (index % 7 == 0) null else "https://example.com/$trial/$index",
                    cacheState = listOf(null, StreamDebridCacheState.NOT_CACHED, StreamDebridCacheState.CACHED).random(random),
                ).copy(behaviorHints = StreamBehaviorHints(bingeGroup = if (index % 3 == 0) "same" else null))
            }
            val settings = SmartStreamSettings(filters = SmartStreamFilters(instantOnly = trial % 4 == 0))
            fun rank(bestOnly: Boolean) = SmartStreamRanking.rankForAutoPlay(
                streams = rows,
                settings = settings,
                device = device,
                debridEnabled = true,
                isEpisode = true,
                preferredBingeGroup = "same",
                bestOnly = bestOnly,
            )
            val full = rank(false)
            assertEquals(full.copy(ranked = full.ranked.take(1)), rank(true))
        }
    }


    @Test
    fun `known runtime metadata replaces the category fallback`() {
        assertEquals(15 * 60, SmartStreamRanking.runtimeSeconds(isEpisode = true, runtimeMinutes = 15))
        assertEquals(90 * 60, SmartStreamRanking.runtimeSeconds(isEpisode = false, runtimeMinutes = 90))
    }

    @Test
    fun `missing or implausible runtime metadata preserves the category fallback`() {
        assertEquals(45 * 60, SmartStreamRanking.runtimeSeconds(isEpisode = true))
        assertEquals(120 * 60, SmartStreamRanking.runtimeSeconds(isEpisode = false))
        assertEquals(45 * 60, SmartStreamRanking.runtimeSeconds(isEpisode = true, runtimeMinutes = 0))
        assertEquals(120 * 60, SmartStreamRanking.runtimeSeconds(isEpisode = false, runtimeMinutes = 24 * 60 + 1))
    }

    @Test
    fun `codec-specific 4k capability penalizes unsupported SDR codec too`() {
        val device = SmartDeviceProfile(
            screen = SmartScreenInfo(
                longSidePx = 3840,
                shortSidePx = 2160,
                hdrFormats = emptySet(),
                hevcHardware = true,
                av1Hardware = true,
                decodes4k = true,
                hevc4k = false,
                av1_4k = true,
                externalDisplay = false,
                isTablet = false,
            ),
            onWifi = true,
            memoryMb = 8192,
        )
        val settings = SmartStreamSettings(resolutionLimit = SmartResolutionLimit.P4K)
        val target = SmartStreamRanking.target(device, settings)
        val common = SmartStreamInfo(
            resolution = SmartResolution.UHD4K,
            hdr = null,
            codec = null,
            audio = emptySet(),
            source = null,
            sizeBytes = null,
            instant = SmartInstant.UNKNOWN,
            isLowQuality = false,
        )
        val hevcScore = SmartStreamRanking.score(
            common.copy(codec = SmartCodec.HEVC),
            device,
            target,
            runtimeSeconds = 120 * 60,
        )
        val av1Score = SmartStreamRanking.score(
            common.copy(codec = SmartCodec.AV1),
            device,
            target,
            runtimeSeconds = 120 * 60,
        )

        assertEquals(50.0, av1Score - hevcScore)
    }

    @Test
    fun `H264 4K capability is independent from HEVC and AV1`() {
        val screen = SmartScreenInfo(
            longSidePx = 3840,
            shortSidePx = 2160,
            hdrFormats = emptySet(),
            hevcHardware = false,
            av1Hardware = false,
            decodes4k = true,
            h2644k = true,
            hevc4k = false,
            av1_4k = false,
            externalDisplay = false,
            isTablet = false,
        )

        assertTrue(screen.supports4k(SmartCodec.H264))
        assertFalse(screen.supports4k(SmartCodec.HEVC))
        assertFalse(screen.supports4k(SmartCodec.AV1))
    }

    @Test
    fun `platforms without explicit H264 4K measurement keep legacy fallback`() {
        val screen = SmartScreenInfo(
            longSidePx = 3840,
            shortSidePx = 2160,
            hdrFormats = emptySet(),
            hevcHardware = true,
            av1Hardware = false,
            decodes4k = true,
            h2644k = null,
            externalDisplay = false,
            isTablet = false,
        )

        assertTrue(screen.supports4k(SmartCodec.H264))
    }

    @Test
    fun `known unsupported H264 4K is penalized even if HEVC can decode 4K`() {
        val screen = SmartScreenInfo(
            longSidePx = 3840,
            shortSidePx = 2160,
            hdrFormats = emptySet(),
            hevcHardware = true,
            av1Hardware = true,
            decodes4k = true,
            h2644k = false,
            hevc4k = true,
            av1_4k = true,
            externalDisplay = false,
            isTablet = false,
        )
        val device = SmartDeviceProfile(screen = screen, onWifi = true, memoryMb = 8192)
        val settings = SmartStreamSettings(resolutionLimit = SmartResolutionLimit.P4K)
        val target = SmartStreamRanking.target(device, settings)
        val stream = SmartStreamInfo(
            resolution = SmartResolution.UHD4K,
            hdr = null,
            codec = SmartCodec.H264,
            audio = emptySet(),
            source = null,
            sizeBytes = null,
            instant = SmartInstant.UNKNOWN,
            isLowQuality = false,
        )

        val unsupportedScore = SmartStreamRanking.score(
            stream,
            device,
            target,
            runtimeSeconds = 120 * 60,
        )
        val supportedScore = SmartStreamRanking.score(
            stream,
            device.copy(screen = screen.copy(h2644k = true)),
            target,
            runtimeSeconds = 120 * 60,
        )

        assertEquals(50.0, supportedScore - unsupportedScore)
    }

    @Test
    fun `HLG is not matched by the HDR10 filter`() {
        val hlg = SmartStreamInfo(
            resolution = null,
            hdr = SmartHdr.HLG,
            codec = null,
            audio = emptySet(),
            source = null,
            sizeBytes = null,
            instant = SmartInstant.UNKNOWN,
            isLowQuality = false,
        )

        val hlgPlus = hlg.copy(hdr = SmartHdr.HLG_PLUS)

        assertFalse(SmartStreamRanking.matches(hlg, SmartStreamFilters(hdr = setOf(SmartHdrFilter.HDR10))))
        assertFalse(SmartStreamRanking.matches(hlgPlus, SmartStreamFilters(hdr = setOf(SmartHdrFilter.HDR10))))
        assertTrue(SmartStreamRanking.matches(hlg, SmartStreamFilters(hdr = setOf(SmartHdrFilter.HLG))))
        assertTrue(SmartStreamRanking.matches(hlgPlus, SmartStreamFilters(hdr = setOf(SmartHdrFilter.HLG))))
    }

    @Test
    fun `best recommendation obeys active resolution filter`() {
        val fourK = stream("Torrentio", "4K", "https://example.com/4k.mkv")
        val fullHd = stream("Torrentio", "1080p", "https://example.com/1080p.mkv")

        val result = compute(
            stateOf(fourK, fullHd),
            stateOf(fourK, fullHd),
            SmartStreamFilters(resolutions = setOf(SmartResolution.FHD1080)),
        )

        assertEquals(fullHd, result.best?.stream)
        assertEquals(listOf(fullHd), result.listState.allStreams)
    }

    @Test
    fun `best recommendation is absent when instant-only removes every candidate`() {
        val unresolvedTorrent = stream(
            addonName = "Torrentio",
            name = "1080p",
            url = null,
            infoHash = "0123456789abcdef0123456789abcdef01234567",
            cacheState = StreamDebridCacheState.UNKNOWN,
        )

        val result = compute(
            stateOf(unresolvedTorrent),
            stateOf(unresolvedTorrent),
            SmartStreamFilters(instantOnly = true),
        )

        assertNull(result.best)
    }

    @Test
    fun `best recommendation follows the selected provider filter`() {
        val selectedProvider = stream("Provider A", "1080p", "https://example.com/a.mkv")
        val otherProvider = stream(
            "Provider B",
            "4K",
            "https://example.com/b.mkv",
        )
        val allState = stateOf(selectedProvider, otherProvider).copy(selectedFilter = "addon:Provider A")
        val listState = allState

        val result = compute(listState, allState, SmartStreamFilters())

        assertEquals(selectedProvider, result.best?.stream)
        assertEquals(listOf(selectedProvider), result.listState.allStreams)
    }

    @Test
    fun `best recommendation is not narrowed by the free-text list search`() {
        val searched = stream("Provider A", "1080p", "https://example.com/a.mkv")
        val betterUnsearched = stream("Provider B", "4K", "https://example.com/b.mkv")
        val listState = stateOf(searched)
        val allState = stateOf(searched, betterUnsearched)

        val result = compute(listState, allState, SmartStreamFilters())

        assertEquals(betterUnsearched, result.best?.stream)
        assertEquals(listOf(searched), result.listState.allStreams)
    }

    @Test
    fun unchangedGroupsAreReusedAndTiesKeepProviderOrder() {
        val first = stream("A", "1080p", "https://example.com/1.mkv")
        val second = stream("A", "1080p", "https://example.com/2.mkv")
        val hidden = stream("B", "4K", "https://example.com/3.mkv")
        val state = stateOf(first, second, hidden).copy(selectedFilter = first.addonId)
        val result = compute(state, state, SmartStreamFilters())
        assertSame(state, result.listState)
        assertEquals(2, result.shownCount)
        assertEquals(2, result.totalCount)
        assertEquals(listOf(first, second), result.sortedStreams)
        assertEquals(first, result.best?.stream)
    }

    @Test
    fun filteringRetainsOtherGroupsAndOnlyFallsBackToLowQualityWhenNecessary() {
        val cam = stream("A", "4K cam", "https://example.com/1.mkv")
        val good = stream("B", "720p", "https://example.com/2.mkv")
        val state = stateOf(cam, good)
        val filtered = compute(state, state, SmartStreamFilters())
        assertSame(state.groups.last(), filtered.listState.groups.last())
        assertEquals(1, filtered.shownCount)
        assertEquals(2, filtered.totalCount)
        val permissive = SmartStreamFilters(hideLowQuality = false)
        assertEquals(good, compute(state, state, permissive).best?.stream)
        val onlyCam = state.copy(selectedFilter = cam.addonId)
        assertEquals(cam, compute(onlyCam, onlyCam, permissive).best?.stream)
        assertTrue(compute(onlyCam, onlyCam, SmartStreamFilters()).emptyBecauseOfFilters)
    }

    @Test
    fun autoplayPreservesSelectableIndicesAndFallsBackOnlyWhenAllMatchesAreUncached() {
        val miss = stream("A", "1080p", "https://example.com/1", cacheState = StreamDebridCacheState.NOT_CACHED)
        val hit = stream("A", "1080p", "https://example.com/2", cacheState = StreamDebridCacheState.CACHED)
        val cam = stream("A", "cam", "https://example.com/3")
        val device = SmartDeviceProfile(
            SmartScreenInfo(1920, 1080, emptySet(), true, false, false, externalDisplay = false, isTablet = false),
            onWifi = true,
            memoryMb = 8192,
        )
        fun rank(vararg items: StreamItem) = SmartStreamRanking.rankForAutoPlay(
            items.toList(), SmartStreamSettings(), device, debridEnabled = true, isEpisode = true,
        )
        val mixed = rank(miss, stream("B", "4K", null), cam, hit, miss)
        assertEquals(hit, mixed.ranked.single().stream)
        assertEquals(2, mixed.ranked.single().index)
        assertTrue(mixed.goodEnough)
        assertEquals(miss, rank(miss, cam).ranked.single().stream)
    }

    @Test
    fun languageScoringPreservesFallbacksAndPreferenceOrder() {
        val unknown = SmartStreamLanguages(emptySet(), multiAudio = false)
        val french = SmartStreamLanguages(setOf("fr"), multiAudio = false)
        val preferred = listOf("en", "ja", "fr")
        assertEquals(30.0, SmartStreamRanking.languageScore(unknown, preferred))
        assertEquals(8.0, SmartStreamRanking.languageScore(unknown.copy(multiAudio = true), preferred))
        assertEquals(0.0, SmartStreamRanking.languageScore(unknown, listOf("fr")))
        assertEquals(20.0, SmartStreamRanking.languageScore(french, preferred))
        assertEquals(30.0, SmartStreamRanking.languageScore(french, listOf("fr", "en")))
        assertEquals(-25.0, SmartStreamRanking.languageScore(french, listOf("en")))
    }

    private fun compute(
        listState: StreamsUiState,
        allState: StreamsUiState,
        filters: SmartStreamFilters,
    ): SmartStreamsResult {
        val settings = SmartStreamSettings(
            filters = filters,
            resolutionLimit = SmartResolutionLimit.P4K,
        )
        val device = SmartDeviceProfile(
            screen = SmartScreenInfo(
                longSidePx = 3840,
                shortSidePx = 2160,
                hdrFormats = emptySet(),
                hevcHardware = true,
                av1Hardware = false,
                decodes4k = true,
                externalDisplay = false,
                isTablet = false,
            ),
            onWifi = true,
            memoryMb = 8192,
        )
        return SmartStreamRanking.compute(
            listState = listState,
            allState = allState,
            settings = settings,
            device = device,
            debridEnabled = true,
            isEpisode = false,
        )
    }

    private fun stateOf(vararg streams: StreamItem): StreamsUiState {
        val groups = streams.groupBy { it.addonId }.map { (_, items) ->
            val first = items.first()
            AddonStreamGroup(
                addonName = first.addonName,
                addonId = first.addonId,
                streams = items,
                isLoading = false,
            )
        }
        return StreamsUiState(
            groups = groups,
            activeAddonIds = groups.map { it.addonId }.toSet(),
        )
    }

    private fun stream(
        addonName: String,
        name: String,
        url: String?,
        infoHash: String? = null,
        cacheState: StreamDebridCacheState? = null,
    ): StreamItem = StreamItem(
        name = name,
        url = url,
        infoHash = infoHash,
        addonName = addonName,
        addonId = "addon:$addonName",
        debridCacheStatus = cacheState?.let { state ->
            StreamDebridCacheStatus(
                providerId = "premiumize",
                providerName = "Premiumize",
                state = state,
            )
        },
    )
}
