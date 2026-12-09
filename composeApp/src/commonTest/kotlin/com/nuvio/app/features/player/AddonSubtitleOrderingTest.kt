package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class AddonSubtitleOrderingTest {
    private fun subtitle(id: String, addonName: String?) = AddonSubtitle(
        id = id,
        url = "https://subtitles.example/$id.srt",
        language = "en",
        display = id,
        addonName = addonName,
    )

    @Test
    fun concurrentResponsesAreRestoredToAddonRequestPriority() {
        val responsesInCompletionOrder = listOf(
            subtitle("secondary-first", "Secondary"),
            subtitle("primary-first", "Primary"),
            subtitle("primary-second", "Primary"),
            subtitle("unknown", "Unlisted"),
            subtitle("no-addon", null),
        )

        val ordered = orderAddonSubtitlesByPriority(
            addonNamesInPriorityOrder = listOf("Primary", "Secondary"),
            subtitles = responsesInCompletionOrder,
        )

        assertEquals(
            listOf("primary-first", "primary-second", "secondary-first", "unknown", "no-addon"),
            ordered.map { it.id },
        )
    }

    @Test
    fun stableOrderingPreservesSubtitleOrderWithinEachAddon() {
        val first = subtitle("first", "Primary")
        val second = subtitle("second", "Primary")
        val third = subtitle("third", "Primary")

        assertEquals(
            listOf(first, second, third),
            orderAddonSubtitlesByPriority(listOf("Primary"), listOf(first, second, third)),
        )
    }
}
