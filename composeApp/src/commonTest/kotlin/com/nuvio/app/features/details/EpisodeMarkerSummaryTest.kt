package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals

class EpisodeMarkerSummaryTest {
    @Test
    fun countsEveryMatchButRetainsOnlyTheFirstTenDiagnosticKeys() {
        val keys = (1..14).map { "episode-$it" }
        val summary = summarizeEpisodeMarkerState(
            episodes = keys,
            watchedKeys = setOf("episode-2", "episode-10", "episode-14"),
            keyOf = { it },
            isEffectivelyCompleted = { it == "episode-3" || it == "episode-14" },
        )

        assertEquals(3, summary.matchCount)
        assertEquals(2, summary.completedProgressCount)
        assertEquals(keys.take(10), summary.sampleKeys)
    }

    @Test
    fun emptySeriesProducesNoSamplesOrMatches() {
        var keyCalls = 0
        val summary = summarizeEpisodeMarkerState(
            episodes = emptyList<String>(),
            watchedKeys = setOf("episode-1"),
            keyOf = { it.also { keyCalls++ } },
            isEffectivelyCompleted = { false },
        )

        assertEquals(0, summary.matchCount)
        assertEquals(0, summary.completedProgressCount)
        assertEquals(emptyList(), summary.sampleKeys)
        assertEquals(0, keyCalls)
    }
}
