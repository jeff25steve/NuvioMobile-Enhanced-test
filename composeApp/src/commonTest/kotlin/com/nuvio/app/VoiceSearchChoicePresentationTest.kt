package com.nuvio.app

import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceSearchChoicePresentationTest {
    @Test
    fun visibleResultsRemainVisibleWhileConnectedSourcesContinueSearching() {
        assertEquals(
            VoiceSearchChoiceContentState.Results,
            voiceSearchChoiceContentState(
                visibleChoiceCount = 3,
                isSearchingLocalCatalogue = false,
                isSearchingConnectedSources = true,
            ),
        )
    }

    @Test
    fun singleConfirmationSuggestionIsRenderedAsAResult() {
        assertEquals(
            VoiceSearchChoiceContentState.Results,
            voiceSearchChoiceContentState(
                visibleChoiceCount = 1,
                isSearchingLocalCatalogue = false,
                isSearchingConnectedSources = false,
            ),
        )
    }

    @Test
    fun localSearchWithoutResultsShowsInitialLoading() {
        assertEquals(
            VoiceSearchChoiceContentState.InitialLoading,
            voiceSearchChoiceContentState(
                visibleChoiceCount = 0,
                isSearchingLocalCatalogue = true,
                isSearchingConnectedSources = false,
            ),
        )
    }

    @Test
    fun connectedSearchWithoutResultsShowsInitialLoading() {
        assertEquals(
            VoiceSearchChoiceContentState.InitialLoading,
            voiceSearchChoiceContentState(
                visibleChoiceCount = 0,
                isSearchingLocalCatalogue = false,
                isSearchingConnectedSources = true,
            ),
        )
    }

    @Test
    fun firstRankedResultReceivesClosestMatchEmphasis() {
        assertEquals(
            VoiceSearchChoiceResultEmphasis.ClosestMatch,
            voiceSearchChoiceResultEmphasis(0),
        )
    }

    @Test
    fun allFollowingResultsRemainAlternatives() {
        assertEquals(
            VoiceSearchChoiceResultEmphasis.Alternative,
            voiceSearchChoiceResultEmphasis(1),
        )
        assertEquals(
            VoiceSearchChoiceResultEmphasis.Alternative,
            voiceSearchChoiceResultEmphasis(4),
        )
        assertEquals(
            VoiceSearchChoiceResultEmphasis.Alternative,
            voiceSearchChoiceResultEmphasis(-1),
        )
    }

    @Test
    fun completedSearchWithoutResultsShowsTheEmptyState() {
        assertEquals(
            VoiceSearchChoiceContentState.Empty,
            voiceSearchChoiceContentState(
                visibleChoiceCount = 0,
                isSearchingLocalCatalogue = false,
                isSearchingConnectedSources = false,
            ),
        )
    }
}
