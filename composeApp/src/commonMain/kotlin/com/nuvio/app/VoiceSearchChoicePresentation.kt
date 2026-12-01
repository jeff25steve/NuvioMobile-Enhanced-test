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
