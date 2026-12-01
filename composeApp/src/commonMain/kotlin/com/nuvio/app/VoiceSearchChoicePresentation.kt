package com.nuvio.app

/** The chooser's primary content state; results remain visible while additional sources load. */
internal enum class VoiceSearchChoiceContentState {
    Results,
    InitialLoading,
    Empty,
}

internal fun voiceSearchChoiceContentState(
    visibleChoiceCount: Int,
    isSearchingLocalCatalogue: Boolean,
    isSearchingConnectedSources: Boolean,
): VoiceSearchChoiceContentState = when {
    visibleChoiceCount > 0 -> VoiceSearchChoiceContentState.Results
    isSearchingLocalCatalogue || isSearchingConnectedSources ->
        VoiceSearchChoiceContentState.InitialLoading
    else -> VoiceSearchChoiceContentState.Empty
}

internal enum class VoiceSearchChoiceResultEmphasis {
    ClosestMatch,
    Alternative,
}

internal fun voiceSearchChoiceResultEmphasis(index: Int): VoiceSearchChoiceResultEmphasis =
    if (index == 0) {
        VoiceSearchChoiceResultEmphasis.ClosestMatch
    } else {
        VoiceSearchChoiceResultEmphasis.Alternative
    }
