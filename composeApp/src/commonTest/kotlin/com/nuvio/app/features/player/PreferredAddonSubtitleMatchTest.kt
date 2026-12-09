package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PreferredAddonSubtitleMatchTest {
    private fun subtitle(id: String, addonName: String, language: String) = AddonSubtitle(
        id = id,
        url = "https://subtitles.example/$id.srt",
        language = language,
        display = id,
        addonName = addonName,
    )

    @Test
    fun waitsForAllProvidersBeforeSelectingAnAddonSubtitle() {
        val secondary = subtitle("secondary", "Secondary", "en")
        val primary = subtitle("primary", "Primary", "en")
        val partialResults = listOf(secondary)

        assertNull(
            preferredAddonSubtitleMatch(
                addonSubtitles = partialResults,
                preferredTargets = listOf("en"),
                isLoading = true,
                isAllowed = { true },
            ),
        )

        val completedResults = orderAddonSubtitlesByPriority(
            addonNamesInPriorityOrder = listOf("Primary", "Secondary"),
            subtitles = listOf(secondary, primary),
        )
        assertEquals(
            primary,
            preferredAddonSubtitleMatch(
                addonSubtitles = completedResults,
                preferredTargets = listOf("en"),
                isLoading = false,
                isAllowed = { true },
            ),
        )
    }

    @Test
    fun preferredLanguageOrderWinsOverSubtitleListOrder() {
        val french = subtitle("fr", "Primary", "fr")
        val english = subtitle("en", "Secondary", "en")

        assertEquals(
            english,
            preferredAddonSubtitleMatch(
                addonSubtitles = listOf(french, english),
                preferredTargets = listOf("en", "fr"),
                isLoading = false,
                isAllowed = { true },
            ),
        )
    }

    @Test
    fun disallowedForcedCandidatesAreSkipped() {
        val forced = subtitle("forced", "Primary", "en").copy(display = "English Forced")
        val regular = subtitle("regular", "Secondary", "en")

        assertEquals(
            regular,
            preferredAddonSubtitleMatch(
                addonSubtitles = listOf(forced, regular),
                preferredTargets = listOf("en"),
                isLoading = false,
                isAllowed = { it.display != "English Forced" },
            ),
        )
    }
}
