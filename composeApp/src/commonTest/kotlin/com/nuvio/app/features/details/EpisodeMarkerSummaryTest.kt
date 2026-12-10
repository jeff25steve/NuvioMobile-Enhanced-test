package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals

class EpisodeMarkerSummaryTest {
    @Test
    fun countsEveryMatchButRetainsOnlyTheFirstTenDiagnosticKeys() {
        val keys = (1..14).map { "episode-$it" }
        val summary = summarizeEpisodeMarkerKeys(
            episodeCount = keys.size,
            watchedKeys = setOf("episode-2", "episode-10", "episode-14"),
            keyAt = keys::get,
        )

        assertEquals(3, summary.matchCount)
        assertEquals(keys.take(10), summary.sampleKeys)
    }

    @Test
    fun emptySeriesProducesNoSamplesOrMatches() {
        var keyCalls = 0
        val summary = summarizeEpisodeMarkerKeys(
            episodeCount = 0,
            watchedKeys = setOf("episode-1"),
        ) {
            keyCalls++
            "episode-$keyCalls"
        }

        assertEquals(0, summary.matchCount)
        assertEquals(emptyList(), summary.sampleKeys)
        assertEquals(0, keyCalls)
    }
}
