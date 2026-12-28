package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PlayerTrackSelectionTest {

    @Test
    fun forcedSelectionUsesPrimaryPreferredLanguageInsteadOfTrackOrder() {
        val tracks = listOf(
            subtitleTrack(index = 0, language = "ja", isForced = true),
            subtitleTrack(index = 1, language = "en", isForced = false),
            subtitleTrack(index = 2, language = "en", isForced = true),
        )

        val selectedIndex = findPreferredSubtitleTrackIndex(
            tracks = tracks,
            targets = listOf("en"),
            mode = SubtitleAutoSelectionMode.FORCED_ONLY,
            selectedAudioTrack = audioTrack(language = "en"),
        )

        assertEquals(2, selectedIndex)
    }

    @Test
    fun matchingAudioUsesForcedOnlyPrimarySubtitleTarget() {
        val plan = assertNotNull(
            resolveSubtitleAutoSelectionPlan(
                selectedAudioTrack = audioTrack(language = "en"),
                preferredAudioTargets = listOf("en"),
                preferredSubtitleTargets = listOf("en", "fr"),
                useForcedSubtitles = true,
            ),
        )

        assertEquals(listOf("en"), plan.targets)
        assertEquals(SubtitleAutoSelectionMode.FORCED_ONLY, plan.mode)
    }

    @Test
    fun forcedSelectionRejectsTracksOutsidePreferredLanguages() {
        val tracks = listOf(
            subtitleTrack(index = 0, language = "ja", isForced = true),
            subtitleTrack(index = 1, language = "en", isForced = false),
        )

        val selectedIndex = findPreferredSubtitleTrackIndex(
            tracks = tracks,
            targets = listOf("en"),
            mode = SubtitleAutoSelectionMode.FORCED_ONLY,
            selectedAudioTrack = audioTrack(language = "en"),
        )

        assertEquals(-1, selectedIndex)
    }

    @Test
    fun differentAudioUsesNormalPreferredSubtitles() {
        val tracks = listOf(
            subtitleTrack(index = 0, language = "en", isForced = true),
            subtitleTrack(index = 1, language = "en", isForced = false),
        )
        val plan = assertNotNull(
            resolveSubtitleAutoSelectionPlan(
                selectedAudioTrack = audioTrack(language = "ja"),
                preferredAudioTargets = listOf("ja"),
                preferredSubtitleTargets = listOf("en", "fr"),
                useForcedSubtitles = true,
            ),
        )

        val selectedIndex = findPreferredSubtitleTrackIndex(
            tracks = tracks,
            targets = plan.targets,
            mode = plan.mode,
            selectedAudioTrack = audioTrack(language = "ja"),
        )

        assertEquals(SubtitleAutoSelectionMode.NORMAL_ONLY, plan.mode)
        assertEquals(1, selectedIndex)
    }

    @Test
    fun audioMatchingOnlySecondarySubtitleTargetUsesNormalSubtitles() {
        val plan = assertNotNull(
            resolveSubtitleAutoSelectionPlan(
                selectedAudioTrack = audioTrack(language = "fr"),
                preferredAudioTargets = listOf("fr"),
                preferredSubtitleTargets = listOf("en", "fr"),
                useForcedSubtitles = true,
            ),
        )

        assertEquals(listOf("en", "fr"), plan.targets)
        assertEquals(SubtitleAutoSelectionMode.NORMAL_ONLY, plan.mode)
    }

    @Test
    fun forcedToggleOffExcludesForcedTracks() {
        val tracks = listOf(
            subtitleTrack(index = 0, language = "en", isForced = true),
            subtitleTrack(index = 1, language = "en", isForced = false),
        )
        val plan = assertNotNull(
            resolveSubtitleAutoSelectionPlan(
                selectedAudioTrack = audioTrack(language = "en"),
                preferredAudioTargets = listOf("en"),
                preferredSubtitleTargets = listOf("en"),
                useForcedSubtitles = false,
            ),
        )

        val selectedIndex = findPreferredSubtitleTrackIndex(
            tracks = tracks,
            targets = plan.targets,
            mode = plan.mode,
        )

        assertEquals(SubtitleAutoSelectionMode.NORMAL_ONLY, plan.mode)
        assertEquals(1, selectedIndex)
    }

    @Test
    fun forcedToggleOffRejectsForcedOnlyTrackList() {
        val selectedIndex = findPreferredSubtitleTrackIndex(
            tracks = listOf(subtitleTrack(index = 0, language = "en", isForced = true)),
            targets = listOf("en"),
            mode = SubtitleAutoSelectionMode.NORMAL_ONLY,
        )

        assertEquals(-1, selectedIndex)
    }

    @Test
    fun forcedModeWithoutSubtitleTargetUsesMatchingSelectedAudioLanguage() {
        val plan = assertNotNull(
            resolveSubtitleAutoSelectionPlan(
                selectedAudioTrack = audioTrack(language = "ja"),
                preferredAudioTargets = listOf("ja"),
                preferredSubtitleTargets = emptyList(),
                useForcedSubtitles = true,
            ),
        )

        assertEquals(listOf("ja"), plan.targets)
        assertEquals(SubtitleAutoSelectionMode.FORCED_ONLY, plan.mode)
    }

    @Test
    fun forcedModeWaitsUntilSelectedAudioIsKnown() {
        val plan = resolveSubtitleAutoSelectionPlan(
            selectedAudioTrack = null,
            preferredAudioTargets = listOf("en"),
            preferredSubtitleTargets = listOf("en"),
            useForcedSubtitles = true,
        )

        assertNull(plan)
    }

    @Test
    fun resolvesSelectedAudioLanguageFromTrackLabel() {
        val target = resolveAudioTrackLanguageTarget(
            AudioTrack(
                index = 0,
                id = "audio-0",
                label = "English Original",
                language = null,
                isSelected = true,
            ),
        )

        assertEquals("en", target)
    }

    @Test
    fun forcedSelectionMatchesSubtitleLanguageFromTrackLabel() {
        val selectedIndex = findPreferredSubtitleTrackIndex(
            tracks = listOf(
                subtitleTrack(
                    index = 0,
                    language = null,
                    label = "English Forced",
                    isForced = true,
                ),
            ),
            targets = listOf("en"),
            mode = SubtitleAutoSelectionMode.FORCED_ONLY,
            selectedAudioTrack = audioTrack(language = "en"),
        )

        assertEquals(0, selectedIndex)
    }

    @Test
    fun forcedSelectionRequiresMatchingSelectedAudioLanguage() {
        val tracks = listOf(
            subtitleTrack(index = 0, language = "en", isForced = true),
        )

        assertEquals(
            -1,
            findPreferredSubtitleTrackIndex(
                tracks = tracks,
                targets = listOf("en"),
                mode = SubtitleAutoSelectionMode.FORCED_ONLY,
                selectedAudioTrack = null,
            ),
        )
        assertEquals(
            -1,
            findPreferredSubtitleTrackIndex(
                tracks = tracks,
                targets = listOf("en"),
                mode = SubtitleAutoSelectionMode.FORCED_ONLY,
                selectedAudioTrack = audioTrack(language = "ja"),
            ),
        )
        assertEquals(
            0,
            findPreferredSubtitleTrackIndex(
                tracks = tracks,
                targets = listOf("en"),
                mode = SubtitleAutoSelectionMode.FORCED_ONLY,
                selectedAudioTrack = audioTrack(language = "en"),
            ),
        )
    }

    @Test
    fun genericPortugueseAudioActivatesForcedForBrazilianTarget() {
        val plan = assertNotNull(
            resolveSubtitleAutoSelectionPlan(
                selectedAudioTrack = audioTrack(language = "pt"),
                preferredAudioTargets = listOf("pt"),
                preferredSubtitleTargets = listOf("pt-br"),
                useForcedSubtitles = true,
            ),
        )

        assertEquals(listOf("pt-br"), plan.targets)
        assertEquals(SubtitleAutoSelectionMode.FORCED_ONLY, plan.mode)
    }

    @Test
    fun europeanPortugueseTargetDoesNotSelectBrazilianTrack() {
        val selectedIndex = findPreferredSubtitleTrackIndex(
            tracks = listOf(
                subtitleTrack(
                    index = 0,
                    language = "pt",
                    label = "Portuguese (Brazil)",
                    isForced = false,
                ),
            ),
            targets = listOf("pt"),
            mode = SubtitleAutoSelectionMode.NORMAL_ONLY,
        )

        assertEquals(-1, selectedIndex)
    }

    @Test
    fun forcedRestoreSkipsNonForcedLanguageFallback() {
        val selectedIndex = findPersistedSubtitleTrackIndex(
            tracks = listOf(
                subtitleTrack(index = 0, language = "en", isForced = false),
                subtitleTrack(index = 1, language = "en", isForced = true),
            ),
            preference = PersistedPlayerTrackPreference(
                subtitleType = PersistedSubtitleSelectionType.INTERNAL,
                subtitleLanguage = "en",
                subtitleIsForced = true,
            ),
        )

        assertEquals(1, selectedIndex)
    }

    @Test
    fun persistedSubtitleIdCannotSelectAnotherEpisodeLanguage() {
        val preference = PersistedPlayerTrackPreference(
            subtitleLanguage = "en",
            subtitleName = "English",
            subtitleTrackId = "track-0",
            subtitleIsForced = false,
        )
        val reusedId = subtitleTrack(index = 0, language = "fr", label = "English", isForced = false)
        val matching = subtitleTrack(index = 1, language = "eng", label = "English", isForced = false)
        assertEquals(1, findPersistedSubtitleTrackIndex(listOf(reusedId, matching), preference))
        assertEquals(-1, findPersistedSubtitleTrackIndex(listOf(reusedId), preference))
    }

    @Test
    fun persistedSubtitleIdCannotFlipExplicitForcedSelection() {
        val preference = PersistedPlayerTrackPreference(
            subtitleLanguage = "en",
            subtitleTrackId = "track-0",
            subtitleIsForced = true,
        )
        val regular = subtitleTrack(index = 0, language = "en", isForced = false)
        val forced = subtitleTrack(index = 1, language = "en", isForced = true)
        assertEquals(1, findPersistedSubtitleTrackIndex(listOf(regular, forced), preference))
        assertEquals(-1, findPersistedSubtitleTrackIndex(listOf(regular), preference))
        val explicitRegular = preference.copy(subtitleTrackId = "track-1", subtitleIsForced = false)
        assertEquals(0, findPersistedSubtitleTrackIndex(listOf(regular, forced), explicitRegular))
        assertEquals(-1, findPersistedSubtitleTrackIndex(listOf(forced), explicitRegular))
    }

    @Test
    fun persistedSubtitleRetainsRegionalLanguageInferredFromLabel() {
        val preference = PersistedPlayerTrackPreference(
            subtitleLanguage = "pt-br",
            subtitleTrackId = "track-1",
            subtitleIsForced = false,
        )
        val generic = subtitleTrack(index = 0, language = "pt", label = "Portuguese (Portugal)", isForced = false)
        val brazil = subtitleTrack(index = 1, language = "pt", label = "Portuguese (Brazilian) pt-br", isForced = false)
        assertEquals(1, findPersistedSubtitleTrackIndex(listOf(generic, brazil), preference))
    }

    @Test
    fun persistedSubtitleKeepsCompatibleIdAndLegacySparseMetadata() {
        val preference = PersistedPlayerTrackPreference(
            subtitleLanguage = "en",
            subtitleTrackId = "track-1",
            subtitleIsForced = false,
        )
        val first = subtitleTrack(index = 0, language = "en", isForced = false)
        val sameId = subtitleTrack(index = 1, language = "eng", isForced = false)
        assertEquals(1, findPersistedSubtitleTrackIndex(listOf(first, sameId), preference))
        val inferred = sameId.copy(language = "und", label = "English")
        assertEquals(1, findPersistedSubtitleTrackIndex(listOf(first, inferred), preference))
        val legacy = preference.copy(subtitleLanguage = null, subtitleIsForced = null)
        assertEquals(1, findPersistedSubtitleTrackIndex(listOf(first, sameId.copy(isForced = true)), legacy))
    }

    @Test
    fun persistedSubtitleUsesSparseExactIdOnlyWithoutPositiveLanguageAlternative() {
        val preference = PersistedPlayerTrackPreference(
            subtitleLanguage = " en ",
            subtitleTrackId = "track-0",
            subtitleIsForced = false,
        )
        val sparse = subtitleTrack(index = 0, language = " UND ", isForced = false)
        val missing = sparse.copy(language = null)
        val matching = subtitleTrack(index = 1, language = "en", isForced = false)
        val mismatch = subtitleTrack(index = 2, language = "fr", isForced = false)

        // Preserve the exact ID when the current manifest omits language completely.
        assertEquals(0, findPersistedSubtitleTrackIndex(listOf(sparse, mismatch), preference))
        assertEquals(0, findPersistedSubtitleTrackIndex(listOf(missing), preference))
        // Positive language evidence takes precedence over an unknown container-local ID.
        assertEquals(1, findPersistedSubtitleTrackIndex(listOf(sparse, matching), preference))
        assertEquals(1, findPersistedSubtitleTrackIndex(listOf(missing, matching), preference))
        assertEquals(-1, findPersistedSubtitleTrackIndex(listOf(sparse.copy(isForced = true)), preference))
        assertEquals(-1, findPersistedSubtitleTrackIndex(listOf(sparse.copy(id = "changed")), preference))
        val forced = preference.copy(subtitleIsForced = true)
        assertEquals(0, findPersistedSubtitleTrackIndex(listOf(sparse.copy(isForced = true)), forced))
        assertEquals(-1, findPersistedSubtitleTrackIndex(listOf(sparse), forced))
    }

    @Test
    fun forcedAddonMatchIgnoresRegularTranslationAddons() {
        val regular = addonSubtitle(id = "english", language = "en")
        val forced = addonSubtitle(
            id = "english-forced",
            language = "en",
            url = "https://example.com/en.forced.srt",
        )

        assertEquals(false, addonSubtitleIsForced(regular))
        assertEquals(true, addonSubtitleIsForced(forced))
        assertEquals(true, addonSubtitleMatchesLanguage(forced, "en"))
        assertEquals(true, addonSubtitleMatchesSelectedAudioLanguage(forced, audioTrack(language = "en")))
        assertEquals(false, addonSubtitleMatchesSelectedAudioLanguage(forced, audioTrack(language = "ja")))
    }

    @Test
    fun persistedAddonSubtitleMatchesStableIdWhenEpisodeUrlChanges() {
        val subtitles = listOf(
            AddonSubtitle(
                id = "polish-first",
                url = "https://example.com/episode-2/first.srt",
                language = "pol",
                display = "Polish (Addon)",
                addonName = "Addon",
            ),
            AddonSubtitle(
                id = "polish-second",
                url = "https://example.com/episode-2/second.srt",
                language = "pol",
                display = "Polish (Addon)",
                addonName = "Addon",
            ),
        )
        val preference = PersistedPlayerTrackPreference(
            subtitleType = PersistedSubtitleSelectionType.ADDON,
            subtitleLanguage = "pol",
            subtitleName = "Polish (Addon)",
            addonSubtitleId = "polish-second",
            addonSubtitleUrl = "https://example.com/episode-1/second.srt",
            addonSubtitleAddonName = "Addon",
        )

        assertEquals("polish-second", findPersistedAddonSubtitle(subtitles, preference)?.id)
    }

    @Test
    fun persistedAddonSubtitleIdMustMatchProviderAndLanguage() {
        val subtitles = listOf(
            AddonSubtitle(
                id = "stable-id",
                url = "https://example.com/wrong-provider.srt",
                language = "pol",
                display = "Other provider",
                addonName = "Other Addon",
            ),
            AddonSubtitle(
                id = "stable-id",
                url = "https://example.com/wrong-language.srt",
                language = "en",
                display = "English",
                addonName = "Addon",
            ),
            AddonSubtitle(
                id = "fallback",
                url = "https://example.com/fallback.srt",
                language = "pol",
                display = "Different display",
                addonName = "Addon",
            ),
        )
        val preference = PersistedPlayerTrackPreference(
            subtitleType = PersistedSubtitleSelectionType.ADDON,
            subtitleLanguage = "pol",
            subtitleName = "Missing display",
            addonSubtitleId = "stable-id",
            addonSubtitleAddonName = "Addon",
        )

        assertEquals("fallback", findPersistedAddonSubtitle(subtitles, preference)?.id)
    }

    @Test
    fun preferredOnlyFilteringRemovesNonPreferredAddons() {
        val subtitles = listOf(
            addonSubtitle(id = "english", language = "en"),
            addonSubtitle(id = "japanese", language = "ja"),
        )
        val settings = PlayerSettingsUiState(
            preferredSubtitleLanguage = "en",
            subtitleStyle = SubtitleStyleState.DEFAULT.copy(showOnlyPreferredLanguages = true),
        )

        val visibleSubtitles = filterAddonSubtitlesForSettings(
            subtitles = subtitles,
            settings = settings,
        )

        assertEquals(listOf("english"), visibleSubtitles.map { it.id })
    }


    @Test
    fun preferredOnlyFilteringKeepsSubtitlesWithoutLanguageAndShowsAllWithoutTargets() {
        val subtitles = listOf(
            addonSubtitle(id = "english", language = "en"),
            addonSubtitle(id = "japanese", language = "ja"),
            addonSubtitle(id = "untagged", language = ""),
            addonSubtitle(id = "undetermined", language = "und"),
        )
        val settings = PlayerSettingsUiState(
            preferredSubtitleLanguage = SubtitleLanguageOption.NONE,
            secondaryPreferredSubtitleLanguage = null,
            subtitleStyle = SubtitleStyleState.DEFAULT.copy(showOnlyPreferredLanguages = true),
        )

        val visibleSubtitles = filterAddonSubtitlesForSettings(
            subtitles = subtitles,
            settings = settings,
            deviceLanguages = emptyList(),
        )

        assertEquals(listOf("english", "japanese", "untagged", "undetermined"), visibleSubtitles.map { it.id })
        assertEquals(false, hasPreferredSubtitleLanguage(SubtitleLanguageOption.NONE, null, emptyList()))
    }

    @Test
    fun forcedToggleKeepsPreferredLanguagesForAddonFiltering() {
        val subtitles = listOf(
            addonSubtitle(id = "japanese", language = "ja"),
            addonSubtitle(id = "french", language = "fr"),
            addonSubtitle(id = "english", language = "en"),
        )
        val settings = PlayerSettingsUiState(
            preferredSubtitleLanguage = "en",
            secondaryPreferredSubtitleLanguage = "fr",
            subtitleStyle = SubtitleStyleState.DEFAULT.copy(
                useForcedSubtitles = true,
                showOnlyPreferredLanguages = true,
            ),
        )

        val visibleSubtitles = filterAddonSubtitlesForSettings(
            subtitles = subtitles,
            settings = settings,
        )

        assertEquals(listOf("french", "english"), visibleSubtitles.map { it.id })
    }

    private fun audioTrack(language: String?) = AudioTrack(
        index = 0,
        id = "audio-0",
        label = language ?: "Audio",
        language = language,
        isSelected = true,
    )

    private fun subtitleTrack(
        index: Int,
        language: String?,
        label: String = "Track $index",
        isForced: Boolean,
    ) = SubtitleTrack(
        index = index,
        id = "track-$index",
        label = label,
        language = language,
        isForced = isForced,
    )

    private fun addonSubtitle(
        id: String,
        language: String,
        url: String = "https://example.com/$id.srt",
    ) = AddonSubtitle(
        id = id,
        url = url,
        language = language,
        display = id,
        addonName = "Addon",
    )
}
