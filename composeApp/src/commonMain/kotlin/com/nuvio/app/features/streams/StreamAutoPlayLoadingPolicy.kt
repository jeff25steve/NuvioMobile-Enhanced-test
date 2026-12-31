package com.nuvio.app.features.streams

import com.nuvio.app.features.player.PlayerSettingsUiState

internal fun StreamsUiState.shouldShowAutoPlayLoading(
    expectedRequestToken: String,
    settings: PlayerSettingsUiState,
    manualSelection: Boolean,
): Boolean =
    if (requestToken == expectedRequestToken && autoPlayDecided) {
        showDirectAutoPlayOverlay
    } else {
        !manualSelection && StreamAutoPlayPolicy.isEffectivelyEnabled(settings)
    }

internal fun StreamsUiState.shouldUseLandscapeAutoPlayLoading(
    expectedRequestToken: String,
    settings: PlayerSettingsUiState,
    manualSelection: Boolean,
): Boolean =
    !manualSelection &&
        (settings.streamAutoPlayMode != StreamAutoPlayMode.MANUAL || SmartStreamSettingsRepository.state.value.autoPlay) &&
        requestToken == expectedRequestToken &&
        autoPlayDecided &&
        isDirectAutoPlayFlow &&
        showDirectAutoPlayOverlay

internal fun List<AddonStreamGroup>.areAutoPlaySourcesLoaded(
    source: StreamAutoPlaySource,
    installedAddonIds: Set<String>,
): Boolean = none { group ->
    group.isLoading && when (source) {
        StreamAutoPlaySource.ALL_SOURCES -> true
        StreamAutoPlaySource.INSTALLED_ADDONS_ONLY -> group.addonId in installedAddonIds
        StreamAutoPlaySource.ENABLED_PLUGINS_ONLY -> group.addonId !in installedAddonIds
    }
}

/** A matching direct row may win at timeout; hidden pending rows must not become a false no-match. */
internal fun shouldSettleTimedOutAutoPlay(
    evaluation: StreamAutoPlayEvaluation,
    groups: List<AddonStreamGroup>,
    source: StreamAutoPlaySource = StreamAutoPlaySource.ALL_SOURCES,
    selectedAddons: Set<String> = emptySet(),
): Boolean = evaluation.stream != null || (
    !evaluation.hasPendingDebridCandidate &&
        groups.none { group ->
            group.isLoading && group.availabilityPreview &&
                source != StreamAutoPlaySource.ENABLED_PLUGINS_ONLY &&
                (selectedAddons.isEmpty() || group.addonName in selectedAddons)
        }
    )
