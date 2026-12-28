package com.nuvio.app.features.player

import com.nuvio.app.features.streams.SmartStreamRanking
import com.nuvio.app.features.streams.SmartStreamSettingsRepository
import com.nuvio.app.features.streams.currentSmartDeviceProfile
import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.streams.StreamAutoPlaySelector
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.usenet.UsenetFallbackSession
import com.nuvio.app.features.usenet.UsenetPlayback
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.isIos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlin.time.TimeSource

private const val SOURCE_FALLBACK_WAIT_TIMEOUT_MS = 15_000L

private val log = Logger.withTag("PlayerSourceFallback")

/**
 * Waits for a meaningful source-state update instead of waking the player every 500 ms
 * to repeat stream flattening and auto-play ranking while addon searches are idle.
 */
internal data class SourceFallbackWaitResult(
    val candidate: StreamItem?,
    val waitedMs: Long,
)

/**
 * Waits for a playable fallback candidate or a terminal source-search state.
 * The selected candidate is retained from the StateFlow predicate so ranking/flattening
 * is not repeated for the same emission.
 */
internal suspend fun awaitSourceFallbackCandidate(
    sourceState: StateFlow<com.nuvio.app.features.streams.StreamsUiState>,
    timeoutMs: Long,
    candidateFor: (com.nuvio.app.features.streams.StreamsUiState) -> StreamItem?,
): SourceFallbackWaitResult? = withTimeoutOrNull(timeoutMs) {
    val startedAt = TimeSource.Monotonic.markNow()
    var candidate: StreamItem? = null
    sourceState.first { current ->
        candidate = candidateFor(current)
        candidate != null || current.emptyStateReason != null ||
            (!current.isAnyLoading && current.groups.isNotEmpty())
    }
    SourceFallbackWaitResult(
        candidate = candidate,
        waitedMs = startedAt.elapsedNow().inWholeMilliseconds,
    )
}

/**
 * A Usenet replacement is allowed only after the engine has rejected the exact session URL
 * that the fallback session opened. This prevents a stale failure from advancing another source.
 */
internal fun shouldStartUsenetReleaseFallback(
    failedUrl: String?,
    session: UsenetFallbackSession?,
    playbackFailedForGood: Boolean,
): Boolean = playbackFailedForGood && session?.canFallbackFrom(failedUrl) == true

/**
 * Plays [stream] at [url] in place of the current source. Before playback has started the
 * pending resume position is kept, otherwise playback continues from the current position.
 */
internal fun PlayerScreenRuntime.playReplacementSource(stream: StreamItem, url: String, videoId: String) {
    if (playerSettingsUiState.streamReuseLastLinkEnabled) {
        saveDirectStreamForReuse(stream, url, videoId, activeSeasonNumber, activeEpisodeNumber)
    }
    if (activeSourceUrl == autoSelectedSourceUrl) autoSelectedSourceUrl = url
    if (initialLoadCompleted) {
        activeInitialPositionMs = playbackSnapshot.positionMs.coerceAtLeast(0L)
        activeInitialProgressFraction = null
    }
    flushWatchProgress()
    stopActiveP2pStream()
    externalSubtitles = stream.externalSubtitles
    activeSourceUrl = url
    activeSourceAudioUrl = null
    activeSourceHeaders = sanitizePlaybackHeaders(stream.behaviorHints.proxyHeaders?.request)
    activeSourceResponseHeaders = sanitizePlaybackResponseHeaders(stream.behaviorHints.proxyHeaders?.response)
    activeStreamType = stream.streamType
    activeSourceIdentityKey = stream.playerSourceIdentityKey() ?: activeSourceIdentityKey
    activeSourceFilename = stream.behaviorHints.filename
    activeStreamTitle = stream.streamLabel
    activeStreamSubtitle = stream.streamSubtitle
    activeStreamFilename = streamPlaybackFilename(stream, url)
    activeProviderName = stream.addonName
    activeProviderAddonId = stream.addonId
    activeStream = stream
    currentStreamBingeGroup = stream.behaviorHints.bingeGroup
    activeSubtitleExtras = SubtitleRequestExtras.from(stream.behaviorHints, url)
    currentStreamFilename = stream.behaviorHints.filename
    currentStreamInfoHash = stream.infoHash
    showSourcesPanel = false
    controlsVisible = true
}

/** Shows [message] as the playback error unless the next matching source is tried instead. */
internal fun PlayerScreenRuntime.showErrorUnlessSourceFallback(message: String?) {
    if (message != null) {
        recordUsenetPlaybackFailure(message)
        if (tryNextUsenetReleaseAfterError(message)) return
    }
    if (tryFallbackToNextSourceAfterError(message)) return
    errorMessage = message
    controlsVisible = !playerControlsLocked
}

/** Records only local Usenet engine failures; ordinary URLs cannot poison the release state. */
internal fun PlayerScreenRuntime.recordUsenetPlaybackFailure(message: String?) {
    if (message == null || !UsenetPlayback.isEngineUrl(activeSourceUrl)) return
    val failureKind = UsenetPlayback.failureKind(activeSourceResponseHeaders)
    if (failureKind != null) {
        UsenetPlayback.onPlaybackFailure(activeSourceUrl, failureKind)
    } else {
        // Player errors are free-form text, not engine failure kinds. Mark the current URL for
        // this player session without misclassifying it as a damaged/unavailable release.
        UsenetPlayback.markPlaybackFailed(activeSourceUrl)
    }
}

/**
 * Advances the active Usenet session after its exact local engine URL has failed.
 * The selected session owns its ordered release list, preparation budget and attempt limit.
 */
internal fun PlayerScreenRuntime.tryNextUsenetReleaseAfterError(message: String?): Boolean {
    if (usenetFallbackJob?.isActive == true) return true
    val failedUrl = activeSourceUrl
    val session = usenetFallbackSession?.takeIf { it.ownsPlayback(failedUrl) }
        ?: UsenetPlayback.takeFallback(failedUrl)?.also { usenetFallbackSession = it }
        ?: return false
    if (!shouldStartUsenetReleaseFallback(
            failedUrl = failedUrl,
            session = session,
            playbackFailedForGood = UsenetPlayback.failedForGood(failedUrl),
        )
    ) return false

    val videoId = activeVideoId ?: return false
    val season = activeSeasonNumber
    val episode = activeEpisodeNumber
    session.playbackFailed()
    errorMessage = null

    usenetFallbackJob = scope.launch {
        val next = session.resolveNext { candidate, attempt ->
            NuvioToastController.show(
                UsenetPlayback.nextReleaseMessage(attempt, session.lastFailureReason),
            )
            UsenetPlayback.prepare(candidate, season, episode)
        }

        // A manual source switch wins. Release any local engine session prepared after that switch.
        if (activeSourceUrl != failedUrl || usenetFallbackSession !== session) {
            next?.playableDirectUrl?.let { UsenetPlayback.release(it) }
            return@launch
        }

        val url = next?.playableDirectUrl
        if (next == null || url.isNullOrBlank()) {
            usenetFallbackSession = null
            errorMessage = UsenetPlayback.exhaustedMessage(session, otherwise = message)
            controlsVisible = !playerControlsLocked
            return@launch
        }

        log.i { "Usenet release failed, falling back to the next release from ${next.addonName}" }
        playReplacementSource(next, url, videoId)
    }
    return true
}

/**
 * When an auto-selected source fails before playback starts, quietly plays the next source
 * that auto source selection would pick, up to the configured limit. It never applies to a source
 * the user picked, and yields to engine failover only when the error is decoder/renderer/parser
 * related; transport failures continue through source fallback.
 *
 * Returns `true` when a fallback was started and the error must not be shown yet.
 */
internal fun PlayerScreenRuntime.tryFallbackToNextSourceAfterError(message: String?): Boolean {
    if (!shouldTryNextSourceAfterPlaybackError(message)) return false
    if (sourceFallbackJob?.isActive == true) return true
    val settings = playerSettingsUiState
    if (!settings.streamAutoPlayFallbackActive) return false
    if (shouldDeferSourceFallbackToEngineFailover(settings.autoSwitchPlaybackEngineOnError, isIos, message)) return false
    if (initialLoadCompleted) return false
    val failedUrl = activeSourceUrl
    if (failedUrl.isBlank() || failedUrl != autoSelectedSourceUrl) return false
    if (sourceFallbackAttempts >= settings.streamAutoPlayFallbackMaxSources) return false
    val videoId = activeVideoId ?: return false

    activeStream?.playerSourceIdentityKey()?.let(sourceFallbackTriedKeys::add)
    val failedInfoHash = activeStream?.p2pInfoHash ?: currentStreamInfoHash
    val failedAddonId = activeProviderAddonId
    val season = activeSeasonNumber
    val episode = activeEpisodeNumber
    errorMessage = null

    sourceFallbackJob = scope.launch {
        var ownedSourceSearchGeneration: Long? = null
        try {
            // Joins the shared source search, so results the stream screen already found are reused.
            ownedSourceSearchGeneration = PlayerStreamsRepository.loadSources(
                type = contentType ?: parentMetaType,
                videoId = videoId,
                season = season,
                episode = episode,
                parentMetaId = parentMetaId,
            )
            var remainingSearchWaitMs = SOURCE_FALLBACK_WAIT_TIMEOUT_MS
            while (sourceFallbackAttempts < playerSettingsUiState.streamAutoPlayFallbackMaxSources) {
                val waitResult = awaitSourceFallbackCandidate(
                    sourceState = PlayerStreamsRepository.sourceState,
                    timeoutMs = remainingSearchWaitMs,
                ) { current ->
                    nextSourceFallbackCandidate(
                        streams = current.groups.flatMap { it.streams },
                        settings = playerSettingsUiState,
                        triedKeys = sourceFallbackTriedKeys,
                        failedAddonId = failedAddonId,
                        failedInfoHash = failedInfoHash,
                        isEpisode = season != null,
                        canSelect = { it.canProduceRuntimeReplacement(failedUrl) },
                    )
                } ?: break
                remainingSearchWaitMs = (remainingSearchWaitMs - waitResult.waitedMs).coerceAtLeast(0L)
                val next = waitResult.candidate ?: break
                next.playerSourceIdentityKey()?.let(sourceFallbackTriedKeys::add)
                sourceFallbackAttempts++

                val playable = when (
                    val resolved = DirectDebridPlaybackResolver.resolveToPlayableStream(next, season, episode)
                ) {
                    is DirectDebridPlayableResult.Success -> resolved.stream
                    else -> null
                }
                val url = playable?.playableDirectUrl
                if (playable == null || url.isNullOrBlank() || url == failedUrl) {
                    log.d { "Fallback source from ${next.addonName} has no playable link, trying the next one" }
                    continue
                }
                log.i { "Source failed to start, falling back to ${playable.streamLabel} from ${playable.addonName}" }
                playReplacementSource(playable, url, videoId)
                return@launch
            }
        } finally {
            ownedSourceSearchGeneration?.let(PlayerStreamsRepository::stopSourcesLoading)
        }
        // The last source that failed may have been saved for reuse.
        removeFailedStreamFromCache()
        errorMessage = message
        controlsVisible = !playerControlsLocked
    }
    return true
}

/**
 * The best stream auto source selection would pick from [streams], leaving out the sources
 * already tried and other copies of the torrent that failed.
 */
internal fun nextSourceFallbackCandidate(
    streams: List<StreamItem>,
    settings: PlayerSettingsUiState,
    triedKeys: Set<String>,
    failedAddonId: String?,
    failedInfoHash: String?,
    installedAddonNames: Set<String> = AddonRepository.uiState.value.addons.enabledAddons().map { it.displayTitle }.toSet(),
    debridEnabled: Boolean = DebridSettingsRepository.snapshot().canResolvePlayableLinks,
    activeResolverProviderId: String? = DebridSettingsRepository.snapshot().activeResolverProviderId,
    isEpisode: Boolean = false,
    canSelect: (StreamItem) -> Boolean = { true },
): StreamItem? {
    val untried = streams.filterNot { stream ->
        val key = stream.playerSourceIdentityKey()
        (key != null && key in triedKeys) ||
            (failedInfoHash != null && stream.addonId == failedAddonId &&
                stream.p2pInfoHash.equals(failedInfoHash, ignoreCase = true)) ||
            !canSelect(stream)
    }
    val smartSettings = SmartStreamSettingsRepository.state.value
    if (smartSettings.autoPlay) {
        return SmartStreamRanking.rankForAutoPlay(
            streams = untried,
            settings = smartSettings,
            device = currentSmartDeviceProfile(),
            debridEnabled = debridEnabled,
            isEpisode = isEpisode,
            bestOnly = true,
        ).ranked.firstOrNull()?.stream
    }
    return StreamAutoPlaySelector.evaluateAutoPlayStream(
        streams = untried,
        mode = settings.streamAutoPlayMode,
        regexPattern = settings.streamAutoPlayRegex,
        source = settings.streamAutoPlaySource,
        installedAddonNames = installedAddonNames,
        selectedAddons = settings.streamAutoPlaySelectedAddons,
        selectedPlugins = settings.streamAutoPlaySelectedPlugins,
        debridEnabled = debridEnabled,
        activeResolverProviderId = activeResolverProviderId,
    ).readyStreams.firstOrNull()
}

/**
 * Playback-error recovery only runs the direct/debrid resolver. Do not spend one
 * of its limited attempts on a source requiring another preparation path, or
 * an already-direct URL that we know the player has just rejected. Next-episode
 * selection has a broader preparation path and deliberately does not use this.
 */
internal fun StreamItem.canProduceRuntimeReplacement(
    failedUrl: String,
    canResolve: (StreamItem) -> Boolean = DirectDebridPlaybackResolver::shouldResolveToPlayableStream,
): Boolean {
    val directUrl = playableDirectUrl
    return if (directUrl != null) directUrl != failedUrl else isAddonDebridCandidate && canResolve(this)
}
