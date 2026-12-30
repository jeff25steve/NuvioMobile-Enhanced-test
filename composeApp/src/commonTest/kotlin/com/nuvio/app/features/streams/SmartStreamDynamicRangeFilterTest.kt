package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmartStreamDynamicRangeFilterTest {
    @Test
    fun declaredSdrRequiresAnExplicitStructuredLabelAndNoHdrEvidence() {
        val filter = settings("DECLARED_SDR").filters
        assertTrue(matches(stream(parsed = listOf(" sDr ")), filter))
        assertFalse(matches(stream(), filter))
        assertFalse(matches(stream(title = "SDR"), filter))
        assertFalse(matches(stream(parsed = listOf("not SDR")), filter))
        assertFalse(matches(stream(parsed = listOf("SDR", "HDR10")), filter))
        assertFalse(matches(stream(parsed = listOf("SDR"), title = "Movie HDR10"), filter))
        assertFalse(matches(stream(parsed = listOf("SDR" + " ".repeat(512))), filter))
    }

    @Test
    fun unlabelledMeansNeitherKnownHdrNorExplicitSdr() {
        val filter = settings("UNLABELLED").filters
        assertTrue(matches(stream(), filter))
        assertTrue(matches(stream(parsed = listOf("unknown")), filter))
        assertFalse(matches(stream(parsed = listOf("SDR")), filter))
        assertFalse(matches(stream(parsed = listOf("HDR10+")), filter))
        assertFalse(matches(stream(parsed = listOf("HLG")), filter))
        assertFalse(matches(stream(parsed = listOf("Dolby Vision")), filter))
    }

    @Test
    fun legacySdrRestoresBothBucketsWithoutLosingPreviouslyIncludedRows() {
        val restored = settings("SDR,HDR10")
        val expected = setOf("DECLARED_SDR", "UNLABELLED", "HDR10")
        assertEquals(expected, restored.filters.hdr.map { it.name }.toSet())
        assertEquals(3, restored.filters.activeCount)
        assertTrue(matches(stream(), restored.filters))
        assertTrue(matches(stream(parsed = listOf("SDR")), restored.filters))
        assertTrue(matches(stream(parsed = listOf("HDR10+")), restored.filters))
        assertFalse(matches(stream(parsed = listOf("HLG")), restored.filters))
        val encoded = SmartStreamSettingsRepository.encode(restored)
        assertEquals(restored, SmartStreamSettingsRepository.decode(encoded))
        assertFalse(encoded.split(';').first { it.startsWith("hdr=") }.substringAfter('=').split(',').contains("SDR"))
    }

    @Test
    fun eachNewSelectionRoundTripsIndependentlyAndRememberOffDoesNotPersistIt() {
        for (name in listOf("DECLARED_SDR", "UNLABELLED")) {
            val current = settings(name)
            assertEquals(1, current.filters.activeCount)
            assertEquals(setOf(name), current.filters.hdr.map { it.name }.toSet())
            assertEquals(current, SmartStreamSettingsRepository.decode(SmartStreamSettingsRepository.encode(current)))
            val temporary = current.copy(rememberChoices = false)
            assertEquals(emptySet(), SmartStreamSettingsRepository.decode(
                SmartStreamSettingsRepository.encode(temporary),
            ).filters.hdr)
        }
        assertEquals(0, SmartStreamSettingsRepository.decode(null).filters.activeCount)
        assertEquals(0, settings("FUTURE_UNKNOWN").filters.activeCount)
    }

    @Test
    fun cacheDistinguishesStructuredTokensEvenWhenTheirJoinedTextIsIdentical() {
        val filter = settings("DECLARED_SDR").filters
        val declared = stream(parsed = listOf("SDR", "unknown"))
        val unlabelled = stream(parsed = listOf("SDR unknown"))
        assertTrue(SmartStreamRanking.matches(SmartStreamQuality.cached(declared), filter))
        assertFalse(SmartStreamRanking.matches(SmartStreamQuality.cached(unlabelled), filter))
        assertTrue(SmartStreamRanking.matches(SmartStreamQuality.cached(declared), filter))
    }

    @Test
    fun filteredListAndAutoplayUseIdenticalBucketsWithoutChangingDefaultAdmission() {
        val declared = stream(parsed = listOf("SDR"))
        val unlabelled = stream()
        val hdr = stream(parsed = listOf("HDR10"))
        val candidates = listOf(declared, unlabelled, hdr)
        val state = StreamsUiState(
            groups = listOf(AddonStreamGroup(
                addonId = "addon:provider", addonName = "Provider",
                streams = candidates, isLoading = false,
            )),
            activeAddonIds = setOf("addon:provider"),
        )
        val device = SmartDeviceProfile(
            screen = SmartScreenInfo(
                longSidePx = 3840, shortSidePx = 2160, hdrFormats = emptySet(),
                hevcHardware = true, av1Hardware = false, decodes4k = true,
                externalDisplay = false, isTablet = false,
            ),
            onWifi = true,
            memoryMb = 8192,
        )
        for ((selected, expected) in listOf(
            "" to candidates,
            "DECLARED_SDR" to listOf(declared),
            "UNLABELLED" to listOf(unlabelled),
            "SDR" to listOf(declared, unlabelled),
            "HDR10" to listOf(hdr),
        )) {
            val current = settings(selected)
            val actual = SmartStreamRanking.compute(state, state, current, device, true, false)
            assertEquals(expected, actual.listState.allStreams)
            assertTrue(actual.best?.stream in expected)
            val auto = SmartStreamRanking.rankForAutoPlay(candidates, current, device, true, false)
            assertEquals(expected.toSet(), auto.ranked.map { it.stream }.toSet())
        }
        assertEquals("Declared SDR", SmartHdrFilter.valueOf("DECLARED_SDR").label)
        assertEquals("Unlabelled", SmartHdrFilter.valueOf("UNLABELLED").label)
    }

    private fun settings(hdr: String) = SmartStreamSettingsRepository.decode("hdr=$hdr")

    private fun matches(stream: StreamItem, filters: SmartStreamFilters) =
        SmartStreamRanking.matches(SmartStreamQuality.read(stream), filters)

    private fun stream(parsed: List<String> = emptyList(), title: String = "Movie") = StreamItem(
        name = "Movie",
        title = title,
        url = "https://example.com/synthetic",
        addonName = "Provider",
        addonId = "addon:provider",
        clientResolve = StreamClientResolve(
            stream = StreamClientResolveStream(raw = StreamClientResolveRaw(parsed = StreamClientResolveParsed(hdr = parsed))),
        ),
    )
}
