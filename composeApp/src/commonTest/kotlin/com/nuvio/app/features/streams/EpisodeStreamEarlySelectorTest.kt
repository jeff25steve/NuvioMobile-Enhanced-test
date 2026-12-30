package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class EpisodeStreamEarlySelectorTest {
    @Test
    fun existingBingeOnlySelectorCanWaitForNonConflictingLabelWithoutChangingOrdinarySelection() {
        val wrong = stream("Show.S01E02.mkv", "wrong")
        val correct = stream("Show.S01E03.mkv", "correct")
        val unknown = stream(null, "unknown")

        fun evaluate(streams: List<StreamItem>, early: Boolean): StreamAutoPlayEvaluation =
            StreamAutoPlaySelector.evaluateAutoPlayStream(
                streams = if (early) streams.asSequence()
                    .forEarlyBingeGroupEpisodePreference("group", 1, 3).toList() else streams,
                mode = if (early) StreamAutoPlayMode.MANUAL else StreamAutoPlayMode.FIRST_STREAM,
                regexPattern = "",
                source = StreamAutoPlaySource.ALL_SOURCES,
                installedAddonNames = emptySet(),
                selectedAddons = emptySet(),
                selectedPlugins = emptySet(),
                preferredBingeGroup = "group",
                preferBingeGroupInSelection = true,
                bingeGroupOnly = early,
            )

        assertNull(evaluate(listOf(wrong), early = true).stream)
        val ready = evaluate(listOf(wrong, correct), early = true)
        assertSame(correct, ready.stream)
        assertEquals(listOf(correct), ready.readyStreams)
        assertSame(unknown, evaluate(listOf(wrong, unknown), early = true).stream)
        assertSame(wrong, evaluate(listOf(wrong, correct), early = false).stream)
    }

    private fun stream(filename: String?, id: String) = StreamItem(
        addonId = "addon:test",
        addonName = "Test",
        url = "https://example.com/$id",
        behaviorHints = StreamBehaviorHints(bingeGroup = "group", filename = filename),
    )
}
