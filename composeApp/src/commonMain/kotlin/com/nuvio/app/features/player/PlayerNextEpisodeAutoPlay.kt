package com.nuvio.app.features.player

import com.nuvio.app.features.streams.SmartStreamRanking
import com.nuvio.app.features.streams.SmartStreamSettingsRepository
import com.nuvio.app.features.streams.currentSmartDeviceProfile
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.debrid.toastMessage
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.player.skip.PlayerNextEpisodeRules
import com.nuvio.app.features.streams.StreamAutoPlayMode
import com.nuvio.app.features.streams.StreamAutoPlaySelector
import com.nuvio.app.features.streams.StreamAutoPlaySource
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.watching.domain.isShortPlaceholderDuration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private fun PlayerScreenRuntime.nextEpisodeTimingPlan() = nextEpisodeTimingCache.plan(
    durationMs = playbackSnapshot.durationMs,
    intervals = skipIntervals,
    mode = playerSettingsUiState.nextEpisodeThresholdMode,
    percent = playerSettingsUiState.nextEpisodeThresholdPercent,
    minutes = playerSettingsUiState.nextEpisodeThresholdMinutesBeforeEnd,
)

internal fun PlayerScreenRuntime.isAtNextEpisodeThreshold(allowPreload: Boolean = true): Boolean {
    // The episode picker owns the interactive stream search while it is open.
    // Do not let a threshold-triggered preload or auto-advance replace its selection.
    if (showEpisodesPanel) return false
    if (playbackSnapshotKey != activePlaybackKey || playbackSnapshot.isLoading ||
        !initialSeekApplied || isScrubbingTimeline || errorMessage != null ||
        isShortPlaceholderDuration(playbackSnapshot.durationMs)
    ) return false
    // Preload: trigger source fetch before the button appears
    if (allowPreload && playerSettingsUiState.preloadNextEpisodeSources && !nextEpisodePreloadTriggered && nextEpisodeInfo != null && !isNetworkOffline()) {
        val preloadLeadMs = maxOf(playerSettingsUiState.streamAutoPlayTimeoutSeconds.toLong() * 1_000L, 10_000L)
            .coerceAtMost(30_000L)
        val timing = nextEpisodeTimingPlan()
        val shouldPreloadByCard = timing.shouldShowCard(
            PlayerNextEpisodeRules.preloadPositionMs(playbackSnapshot.positionMs, preloadLeadMs),
        )
        val shouldPreloadByEnd = playbackSnapshot.durationMs > 0L &&
            (playbackSnapshot.durationMs - playbackSnapshot.positionMs) <= preloadLeadMs
        val postCreditsSkipStartMs = timing.postCreditsStartMs
        val shouldPreloadByPostCreditsSkip = postCreditsSkipStartMs != null &&
            PlayerNextEpisodeRules.preloadPositionMs(playbackSnapshot.positionMs, preloadLeadMs) >= postCreditsSkipStartMs
        if (shouldPreloadByCard || shouldPreloadByEnd || shouldPreloadByPostCreditsSkip) {
            preloadNextEpisodeSources()
        }
    }
    return playbackSnapshot.isEnded ||
        nextEpisodeTimingPlan().shouldShowCard(playbackSnapshot.positionMs)
}

internal fun PlayerScreenRuntime.cancelNextEpisodeAutoPlay() {
    nextEpisodeAutoPlayGeneration = null
    nextEpisodeAutoPlayPreparing = false
    nextEpisodeAutoPlayJob?.cancel()
    nextEpisodeAutoPlayJob = null
    nextEpisodeAutoPlayAutomatic = false
    nextEpisodeAutoPlaySearching = false
    nextEpisodeAutoPlaySourceName = null
    nextEpisodeAutoPlayCountdown = null
}

internal fun CoroutineScope.launchPlayerNextEpisodeAutoPlay(
    previousJob: Job?,
    nextEpisodeInfo: NextEpisodeInfo?,
    allEpisodes: List<MetaVideo>,
    parentMetaId: String,
    parentMetaType: String,
    contentType: String?,
    settings: PlayerSettingsUiState,
    currentStreamBingeGroup: String?,
    onDownloadedEpisodeSelected: (DownloadItem, MetaVideo) -> Unit,
    /** The source auto-play picked, the episode, and the sources tried before the source. */
    onEpisodeStreamSelected: (StreamItem, MetaVideo, PlayerSourceFallbackTried) -> Unit,
    onManualSelectionRequired: (MetaVideo) -> Unit,
    onSearchingChanged: (Boolean) -> Unit,
    onSourceNameChanged: (String?) -> Unit,
    onCountdownChanged: (Int?) -> Unit,
    onNextEpisodeCardVisibleChanged: (Boolean) -> Unit,
    isAutomaticRequestCurrent: (() -> Boolean)? = null,
    onAutomaticEpisodeStreamSelected: (CoroutineScope.(StreamItem, MetaVideo, PlayerSourceFallbackTried) -> Unit)? = null,
    onAutomaticPreparationChanged: (Boolean) -> Unit = {},
): Job? {
    val nextVideoId = nextEpisodeInfo?.videoId ?: return null
    val nextVideo = allEpisodes.firstOrNull { video ->
        video.id == nextVideoId && (isAutomaticRequestCurrent == null ||
            (video.season == nextEpisodeInfo.season && video.episode == nextEpisodeInfo.episode))
    } ?: return null
    if (nextEpisodeInfo.hasAired != true) return null

    val downloadedNextEpisode = if (isAutomaticRequestCurrent != null) {
        DownloadsRepository.findPlayableDownloadForExactEpisode(
            parentMetaId = parentMetaId,
            parentMetaType = parentMetaType,
            seasonNumber = nextVideo.season,
            episodeNumber = nextVideo.episode,
            videoId = nextVideo.id,
        )
    } else DownloadsRepository.findPlayableDownload(
        parentMetaId = parentMetaId,
        seasonNumber = nextVideo.season,
        episodeNumber = nextVideo.episode,
        videoId = nextVideo.id,
    )
    if (downloadedNextEpisode != null) {
        onDownloadedEpisodeSelected(downloadedNextEpisode, nextVideo)
        return null
    }

    // Offline: the auto-play fan-out is a network search, so skip it entirely.
    if (isNetworkOffline() || isAutomaticRequestCurrent?.invoke() == false) return null

    previousJob?.cancel()
    onSearchingChanged(true)
    onSourceNameChanged(null)
    onCountdownChanged(null)

    val type = contentType ?: parentMetaType
    // Mirrors StreamAutoPlayPolicy.isEffectivelyEnabled: a user whose initial-playback source
    // gets auto-picked via "reuse last link" (or a reused binge group) shouldn't be prompted to
    // choose a source again just because they hit Next Episode instead of starting fresh.
    val shouldAutoSelectInManualMode =
        settings.streamAutoPlayMode == StreamAutoPlayMode.MANUAL &&
            (
                settings.streamAutoPlayNextEpisodeEnabled ||
                    settings.streamAutoPlayPreferBingeGroup ||
                    settings.streamReuseLastLinkEnabled
                )

    val bingeGroupOnlyManualMode =
        shouldAutoSelectInManualMode &&
            (!settings.streamAutoPlayNextEpisodeEnabled ||
                !settings.streamAutoPlayNextEpisodeFallbackEnabled) &&
            settings.streamAutoPlayPreferBingeGroup

    val effectiveMode = if (shouldAutoSelectInManualMode) {
        StreamAutoPlayMode.FIRST_STREAM
    } else {
        settings.streamAutoPlayMode
    }
    val effectiveSource = if (shouldAutoSelectInManualMode) {
        StreamAutoPlaySource.ALL_SOURCES
    } else {
        settings.streamAutoPlaySource
    }
    val effectiveSelectedAddons = if (shouldAutoSelectInManualMode) {
        emptySet()
    } else {
        settings.streamAutoPlaySelectedAddons
    }
    val effectiveSelectedPlugins = if (shouldAutoSelectInManualMode) {
        emptySet()
    } else {
        settings.streamAutoPlaySelectedPlugins
    }
    val effectiveRegex = if (shouldAutoSelectInManualMode) {
        ""
    } else {
        settings.streamAutoPlayRegex
    }
    val preferredBingeGroup = if (settings.streamAutoPlayPreferBingeGroup) {
        currentStreamBingeGroup
    } else {
        null
    }

    return launch {
        fun automaticRequestRetired(): Boolean {
            if (isAutomaticRequestCurrent?.invoke() != false) return false
            onSearchingChanged(false)
            onCountdownChanged(null)
            onSourceNameChanged(null)
            return true
        }
        if (automaticRequestRetired()) return@launch
        // Connectivity may have dropped between the request and the actual search.
        if (isNetworkOffline()) {
            onSearchingChanged(false)
            return@launch
        }

        PlayerStreamsRepository.loadEpisodeStreams(
            type = type,
            videoId = nextVideo.id,
            season = nextVideo.season,
            episode = nextVideo.episode,
            parentMetaId = parentMetaId,
        )

        val smartSettings = SmartStreamSettingsRepository.state.value
        if (effectiveMode == StreamAutoPlayMode.MANUAL && !smartSettings.autoPlay) {
            onSearchingChanged(false)
            onNextEpisodeCardVisibleChanged(false)
            onManualSelectionRequired(nextVideo)
            return@launch
        }

        val installedAddonNames = AddonRepository.uiState.value.addons
            .enabledAddons()
            .map { it.displayTitle }
            .toSet()
        val debridSettings = DebridSettingsRepository.snapshot()

        val timeoutSeconds = settings.streamAutoPlayTimeoutSeconds
        var autoSelectTriggered = false
        var timeoutElapsed = false
        var selectedStream: StreamItem? = null
        val autoSelectSettled = CompletableDeferred<Unit>()

        fun settleAutoSelect() {
            if (!autoSelectSettled.isCompleted) {
                autoSelectSettled.complete(Unit)
            }
        }

        fun selectStream(stream: StreamItem) {
            autoSelectTriggered = true
            selectedStream = stream
            settleAutoSelect()
        }

        fun finishWithoutSelection() {
            autoSelectTriggered = true
            settleAutoSelect()
        }

        fun trySelectStream(streams: List<StreamItem>): StreamItem? =
            if (smartSettings.autoPlay) {
                SmartStreamRanking.rankForAutoPlay(
                    streams = streams,
                    settings = smartSettings,
                    device = currentSmartDeviceProfile(),
                    debridEnabled = debridSettings.canResolvePlayableLinks,
                    isEpisode = true,
                    preferredBingeGroup = currentStreamBingeGroup,
                    runtimeMinutes = nextVideo.runtime,
                    bestOnly = true,
                ).ranked.firstOrNull()?.stream
            } else StreamAutoPlaySelector.selectAutoPlayStream(
                streams = streams,
                mode = effectiveMode,
                regexPattern = effectiveRegex,
                source = effectiveSource,
                installedAddonNames = installedAddonNames,
                selectedAddons = effectiveSelectedAddons,
                selectedPlugins = effectiveSelectedPlugins,
                preferredBingeGroup = preferredBingeGroup,
                preferBingeGroupInSelection = settings.streamAutoPlayPreferBingeGroup,
                bingeGroupOnly = bingeGroupOnlyManualMode,
                debridEnabled = debridSettings.canResolvePlayableLinks,
                activeResolverProviderId = debridSettings.activeResolverProviderId,
            )

        fun tryBingeGroupOnly(streams: List<StreamItem>): StreamItem? {
            if (preferredBingeGroup == null || !settings.streamAutoPlayPreferBingeGroup) return null
            return StreamAutoPlaySelector.selectAutoPlayStream(
                streams = streams,
                mode = effectiveMode,
                regexPattern = effectiveRegex,
                source = effectiveSource,
                installedAddonNames = installedAddonNames,
                selectedAddons = effectiveSelectedAddons,
                selectedPlugins = effectiveSelectedPlugins,
                preferredBingeGroup = preferredBingeGroup,
                preferBingeGroupInSelection = true,
                bingeGroupOnly = true,
                debridEnabled = debridSettings.canResolvePlayableLinks,
                activeResolverProviderId = debridSettings.activeResolverProviderId,
            )
        }

        val innerJob = launch {
            PlayerStreamsRepository.episodeStreamsState.collectLatest { state ->
                if (autoSelectTriggered) return@collectLatest
                val canMatchEarly = preferredBingeGroup != null && settings.streamAutoPlayPreferBingeGroup
                if (state.isAnyLoading && !timeoutElapsed && !canMatchEarly) return@collectLatest

                val allStreams = state.groups.flatMap { it.streams }

                if (allStreams.isNotEmpty()) {
                    val early = if (!timeoutElapsed) tryBingeGroupOnly(allStreams) else null
                    val candidate = early ?: if (timeoutElapsed || !state.isAnyLoading) {
                        trySelectStream(allStreams)
                    } else null
                    if (candidate != null) selectStream(candidate)
                }
                if (!autoSelectTriggered && !state.isAnyLoading) finishWithoutSelection()
            }
        }

        val timeoutMs = timeoutSeconds * 1_000L
        val isBoundedTimeout = timeoutSeconds in 1..30

        if (isBoundedTimeout) {
            // If streams are already cached (preload), autoSelectSettled
            // completes immediately. Don't wait the full timeout in that case.
            val settled = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { autoSelectSettled.await() }
            if (settled == null) {
                timeoutElapsed = true
                if (!autoSelectTriggered) {
                    val allStreams = PlayerStreamsRepository.episodeStreamsState.value.groups.flatMap { it.streams }
                    if (allStreams.isNotEmpty()) {
                        val candidate = trySelectStream(allStreams)
                        if (candidate != null) {
                            selectStream(candidate)
                        }
                    }
                }
            }
            innerJob.cancel()
            if (selectedStream == null && !autoSelectTriggered) {
                finishWithoutSelection()
            }
        } else {
            timeoutElapsed = true
            if (!autoSelectTriggered) {
                val allStreams = PlayerStreamsRepository.episodeStreamsState.value.groups.flatMap { it.streams }
                if (allStreams.isNotEmpty()) {
                    trySelectStream(allStreams)?.let(::selectStream)
                }
            }
            val completed = withTimeoutOrNull(NEXT_EPISODE_HARD_TIMEOUT_MS) { autoSelectSettled.await() }
            innerJob.cancel()
            if (completed == null && !autoSelectTriggered) {
                val allStreams = PlayerStreamsRepository.episodeStreamsState.value.groups.flatMap { it.streams }
                if (allStreams.isNotEmpty()) {
                    selectedStream = trySelectStream(allStreams)
                }
                finishWithoutSelection()
            }
        }

        // A debrid result that cannot be played (expired, no longer cached, a failed resolve) moves
        // on to the next source auto selection would pick when falling back is on, the way the
        // stream screen does. Only the last failure is shown.
        if (automaticRequestRetired()) return@launch
        val resolveRun = selectedStream?.let { stream ->
            resolveWithSourceFallback<StreamItem, DirectDebridPlayableResult>(
                first = stream,
                maxSources = if (settings.streamAutoPlayFallbackActive) settings.streamAutoPlayFallbackMaxSources else 0,
                resolve = { candidate ->
                    when (
                        val result = DirectDebridPlaybackResolver.resolveToPlayableStream(
                            candidate,
                            nextVideo.season,
                            nextVideo.episode,
                        )
                    ) {
                        is DirectDebridPlayableResult.Success -> PlayerSourceResolveAttempt.Resolved(result.stream)
                        else -> PlayerSourceResolveAttempt.Failed(result)
                    }
                },
                nextCandidate = { failed, triedKeys ->
                    nextSourceFallbackCandidate(
                        streams = PlayerStreamsRepository.episodeStreamsState.value.groups.flatMap { it.streams },
                        settings = settings,
                        triedKeys = triedKeys,
                        failedAddonId = failed.addonId,
                        failedInfoHash = failed.p2pInfoHash,
                        isEpisode = true,
                    )
                },
            )
        }
        if (automaticRequestRetired()) return@launch
        resolveRun?.failure?.let { result ->
            result.toastMessage()?.let { NuvioToastController.show(it) }
            PlayerStreamsRepository.loadEpisodeStreams(
                type = type,
                videoId = nextVideo.id,
                season = nextVideo.season,
                episode = nextVideo.episode,
                forceRefresh = true,
                parentMetaId = parentMetaId,
            )
        }
        val selected = resolveRun?.resolved
        onSearchingChanged(false)
        if (selected != null) {
            onSourceNameChanged((selected.name?.takeIf { it.isNotBlank() } ?: selected.addonName).trim())
            for (i in 3 downTo 1) {
                if (automaticRequestRetired()) return@launch
                onCountdownChanged(i)
                delay(1000)
            }
            if (automaticRequestRetired()) return@launch
            if (onAutomaticEpisodeStreamSelected != null) {
                // Async automatic preparation is a child of this job, not of the
                // entire player session. Show the existing searching state while it
                // completes and keep the countdown from starting another request.
                onCountdownChanged(null)
                onSearchingChanged(true)
                onAutomaticPreparationChanged(true)
                try {
                    coroutineScope { onAutomaticEpisodeStreamSelected.invoke(this, selected, nextVideo, resolveRun.tried) }
                } finally {
                    onAutomaticPreparationChanged(false)
                    onSearchingChanged(false)
                }
            } else {
                onEpisodeStreamSelected(selected, nextVideo, resolveRun.tried)
            }
            onNextEpisodeCardVisibleChanged(false)
            onCountdownChanged(null)
            onSourceNameChanged(null)
        } else {
            onManualSelectionRequired(nextVideo)
            onNextEpisodeCardVisibleChanged(false)
        }
    }
}

internal fun PlayerScreenRuntime.preloadNextEpisodeSources() {
    if (nextEpisodePreloadTriggered) return
    val nextEp = nextEpisodeInfo ?: return
    if (nextEp.hasAired != true) return
    val type = contentType ?: return
    val preloadParentMetaId = parentMetaId
    // Offline: preloading streams is a network search; retry once connectivity returns.
    if (isNetworkOffline()) return

    nextEpisodePreloadTriggered = true
    nextEpisodePreloadJob?.cancel()
    nextEpisodePreloadJob = scope.launch {
        PlayerStreamsRepository.loadEpisodeStreams(
            type = type,
            videoId = nextEp.videoId,
            season = nextEp.season,
            episode = nextEp.episode,
            parentMetaId = preloadParentMetaId,
        )
    }
}

internal fun PlayerScreenRuntime.cancelNextEpisodePreload() {
    nextEpisodePreloadJob?.cancel()
    nextEpisodePreloadJob = null
    nextEpisodePreloadTriggered = false
}
