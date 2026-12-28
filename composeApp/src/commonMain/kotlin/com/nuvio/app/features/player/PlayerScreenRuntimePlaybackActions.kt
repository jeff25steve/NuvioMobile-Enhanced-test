package com.nuvio.app.features.player

import com.nuvio.app.features.streams.isClearKeyHlsPlayback

import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import com.nuvio.app.features.addons.AddonEventDispatcher
import com.nuvio.app.features.addons.AddonPlayerAction
import com.nuvio.app.features.addons.AddonPlayerEventTarget
import com.nuvio.app.features.downloads.SmartDownloadsManager
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.servers.ServerItemRef
import com.nuvio.app.features.servers.ServerStreams
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.features.tracking.TrackingMediaReference
import com.nuvio.app.features.tracking.TrackingScrobbleAction
import com.nuvio.app.features.tracking.TrackingScrobbleCoordinator
import com.nuvio.app.features.tracking.TrackingScrobbleEvent
import com.nuvio.app.features.tracking.buildTrackingMediaReference
import com.nuvio.app.features.watchprogress.WatchProgressClock
import com.nuvio.app.features.watchprogress.WatchProgressPlaybackSession
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId
import com.nuvio.app.features.watching.domain.isShortPlaceholderDuration
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import com.nuvio.app.core.logging.InAppLogger
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_engine_switching_automatic_message
import nuvio.composeapp.generated.resources.player_engine_switching_manual_message
import nuvio.composeapp.generated.resources.player_error_stream_ended_early
import kotlin.math.abs
import kotlin.time.TimeSource

internal fun PlayerScreenRuntime.finishTimelineScrub(positionMs: Long) {
    lastManualSkipSeekPositions = playbackSnapshot.positionMs to positionMs
    isScrubbingTimeline = false
    scrubbingPositionMs = positionMs.takeIf { playbackSnapshot.isLoading }
}

internal fun PlayerScreenRuntime.updatePlaybackSnapshot(
    snapshot: PlayerPlaybackSnapshot,
    playbackKey: PlaybackKey = activePlaybackKey,
): Boolean {
    if (playbackKey != activePlaybackKey) return false
    val rated = if (partyRateNudge != null) snapshot.copy(playbackSpeed = partyBaseRate()) else snapshot
    val previous = playbackSnapshot.takeIf { playbackSnapshotKey == playbackKey }
    if (!rated.isEnded) {
        abruptEndPositionMs = null
    } else if (
        abruptEndPositionMs == null &&
        previous != null &&
        !previous.isEnded &&
        (previous.isPlaying || previous.positionMs > 0L || scrubbingPositionMs != null)
    ) {
        val durationMs = rated.durationMs.takeIf { it > 0L } ?: previous.durationMs
        val preservedPosition = preservedPositionAfterAbruptEnd(true, previous.isEnded, previous.positionMs, scrubbingPositionMs, durationMs)
        if (preservedPosition != null) {
            abruptEndPositionMs = preservedPosition
            InAppLogger.warn("Player", "Playback ended early at ${rated.positionMs}ms; preserving ${preservedPosition}ms")
            scope.launch {
                val message = getString(Res.string.player_error_stream_ended_early)
                if (shouldApplyAbruptEndMessage(
                        isSamePlayback = activePlaybackKey == playbackKey,
                        currentPreservedPositionMs = abruptEndPositionMs,
                        messagePositionMs = preservedPosition,
                    )
                ) {
                    errorMessage = message
                }
            }
        }
    }
    val keptPositionMs = abruptEndPositionMs
    val reported = if (keptPositionMs != null) rated.copy(
        isEnded = false, isPlaying = false, isLoading = false, isOpening = false,
        positionMs = keptPositionMs, bufferedPositionMs = keptPositionMs,
    ) else rated
    playbackSnapshot = if (reported.durationMs <= 0L && playbackSnapshotKey == playbackKey) {
        reported.copy(durationMs = playbackSnapshot.durationMs)
    } else {
        reported
    }
    playbackSnapshotKey = playbackKey
    playbackSnapshotMark = TimeSource.Monotonic.markNow()
    val targetPositionMs = scrubbingPositionMs ?: return true
    if (!isScrubbingTimeline && (
            !snapshot.isLoading || snapshot.isEnded ||
                abs(snapshot.positionMs - targetPositionMs) <= 1_000L
            )
    ) {
        scrubbingPositionMs = null
    }
    return true
}

internal fun preservedPositionAfterAbruptEnd(
    ended: Boolean, previousEnded: Boolean, previousPositionMs: Long,
    scrubbingPositionMs: Long?, durationMs: Long, minimumRemainingMs: Long = 60_000L,
): Long? {
    if (!ended || previousEnded || durationMs <= minimumRemainingMs) return null
    if (isShortPlaceholderDuration(durationMs)) return null
    val position = (scrubbingPositionMs ?: previousPositionMs).coerceAtLeast(0L)
    // An end reported before playback has advanced is not evidence of an abrupt mid-stream stop.
    if (position <= 0L) return null
    return position.takeIf { it < durationMs - minimumRemainingMs }
}

internal val PlayerScreenRuntime.activePlaybackIdentity: String
    get() = activeTorrentInfoHash
        ?.let { hash -> "torrent:$hash:${activeTorrentFileIdx ?: -1}" }
        ?: activeSourceUrl

internal val PlayerScreenRuntime.shouldTrackWatchProgress: Boolean
    get() = !isLiveTvPlayback && !parentMetaType.equals("live", ignoreCase = true) &&
        !playerSettingsUiState.privateViewingEnabled

internal val PlayerScreenRuntime.activePlaybackKey: PlaybackKey
    get() = PlaybackKey(
        sourceIdentity = activePlaybackIdentity,
        videoId = activeVideoId,
        seasonNumber = activeSeasonNumber,
        episodeNumber = activeEpisodeNumber,
        playbackEngine = playbackEngineOverride,
    )

internal val PlayerScreenRuntime.sourcePlaybackKey: PlaybackKey
    get() = PlaybackKey(
        sourceIdentity = activePlaybackIdentity,
        videoId = activeVideoId,
        seasonNumber = activeSeasonNumber,
        episodeNumber = activeEpisodeNumber,
    )

internal val PlayerScreenRuntime.playbackSession: WatchProgressPlaybackSession
    get() = WatchProgressPlaybackSession(
        profileId = profileId,
        contentType = contentType ?: parentMetaType,
        parentMetaId = parentMetaId,
        parentMetaType = parentMetaType,
        videoId = activeVideoId?.takeIf { it.isNotBlank() } ?: buildPlaybackVideoId(
            parentMetaId = parentMetaId,
            seasonNumber = activeSeasonNumber,
            episodeNumber = activeEpisodeNumber,
            fallbackVideoId = activeVideoId,
        ),
        title = title,
        logo = logo,
        poster = poster,
        background = background,
        seasonNumber = activeSeasonNumber,
        episodeNumber = activeEpisodeNumber,
        episodeTitle = activeEpisodeTitle,
        episodeThumbnail = activeEpisodeThumbnail,
        providerName = activeProviderName,
        providerAddonId = activeProviderAddonId,
        lastStreamTitle = activeStreamTitle,
        lastStreamSubtitle = activeStreamSubtitle,
        pauseDescription = activePauseDescription,
        lastSourceUrl = activeSourceUrl.takeUnless { ServerStreams.isServerSourceId(activeProviderAddonId) },
    )

internal fun PlayerScreenRuntime.currentLaunch(launch: PlayerLaunch): PlayerLaunch {
    val positionMs = playbackSnapshot.positionMs.takeIf {
        it > 0L && initialSeekApplied && playbackSnapshotKey == activePlaybackKey
    }
    return launch.copy(
        sourceUrl = activeSourceUrl,
        sourceAudioUrl = activeSourceAudioUrl,
        sourceHeaders = activeSourceHeaders,
        sourceResponseHeaders = activeSourceResponseHeaders,
        externalSubtitles = externalSubtitles,
        streamType = activeStreamType,
        seasonNumber = activeSeasonNumber,
        episodeNumber = activeEpisodeNumber,
        episodeTitle = activeEpisodeTitle,
        episodeThumbnail = activeEpisodeThumbnail,
        streamTitle = activeStreamTitle,
        streamSubtitle = activeStreamSubtitle,
        bingeGroup = currentStreamBingeGroup,
        pauseDescription = activePauseDescription,
        providerName = activeProviderName,
        providerAddonId = activeProviderAddonId,
        videoId = activeVideoId,
        torrentInfoHash = activeTorrentInfoHash,
        torrentFileIdx = activeTorrentFileIdx,
        torrentFilename = activeTorrentFilename,
        torrentTrackers = activeTorrentTrackers,
        sourceFilename = activeSourceFilename,
        initialPositionMs = positionMs ?: activeInitialPositionMs,
        initialProgressFraction = activeInitialProgressFraction.takeIf { positionMs == null },
    )
}

internal fun PlayerScreenRuntime.resetIdentityStateIfNeeded() {
    val sourceIdentity = sourcePlaybackKey
    if (lastResetSourcePlaybackIdentity != sourceIdentity) {
        lastResetSourcePlaybackIdentity = sourceIdentity
        engineFailoverTriggered = false
        engineFailoverDisarmed = false
        engineFailoverSourceIdentity = null
        playbackEngineOverride = null
        autoFetchedAddonSubtitlesForKey = null
    }

    val identity = activePlaybackKey
    if (lastResetPlaybackIdentity != identity) {
        lastResetPlaybackIdentity = identity
        abruptEndPositionMs = null
        shouldPlay = true
        initialLoadCompleted = false
        speedBoostRestoreSpeed = null
        isHoldToSpeedGestureActive = false
        initialSeekApplied = activeInitialPositionMs <= 0L &&
            (activeInitialProgressFraction == null || activeInitialProgressFraction!! <= 0f)
        lastProgressPersistEpochMs = 0L
        previousIsPlaying = false
        pendingSeekScrobbleRestart = null
        trackPreferenceRestoreApplied = false
        preferredAudioSelectionApplied = false
        appliedAudioPreferences = null
        preferredSubtitleSelectionApplied = false
        isUserExplicitAudioSelection = false
        isUserExplicitSubtitleSelection = false
        hasScannedTextTracksOnce = false
        clearAutoSubtitleState()
        wasAutoSubtitleVolumeMuted = false
    }

    val videoIdentity = "$identity:$activeVideoId:$activeSeasonNumber:$activeEpisodeNumber"
    if (lastResetVideoIdentity != videoIdentity) {
        lastResetVideoIdentity = videoIdentity
        hasRequestedScrobbleStartForCurrentItem = false
        scrobbleStartRequestGeneration = 0L
        pendingSeekScrobbleRestart = null
        hasSentCompletionScrobbleForCurrentItem = false
        currentTrackingMedia = null
    }
}

internal fun PlayerScreenRuntime.resetAddonSubtitlesIfSourceChanged() {
    val sourceIdentity = sourcePlaybackKey
    if (lastAddonSubtitleSourceIdentity == sourceIdentity) return
    lastAddonSubtitleSourceIdentity = sourceIdentity
    SubtitleRepository.clear()
    autoFetchedAddonSubtitlesForKey = null
}

internal fun PlayerScreenRuntime.currentPlaybackProgressPercent(
    snapshot: PlayerPlaybackSnapshot = playbackSnapshot,
): Float {
    val duration = snapshot.durationMs.takeIf { it > 0L } ?: return 0f
    return ((snapshot.positionMs.toFloat() / duration.toFloat()) * 100f)
        .coerceIn(0f, 100f)
}

internal data class TrackingScrobbleItemInputs(
    val contentType: String,
    val parentMetaId: String,
    val videoId: String?,
    val title: String,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val episodeTitle: String?,
)

internal fun PlayerScreenRuntime.snapshotTrackingScrobbleItemInputs(): TrackingScrobbleItemInputs {
    val inputs = TrackingScrobbleItemInputs(
        contentType = contentType ?: parentMetaType,
        parentMetaId = parentMetaId,
        videoId = activeVideoId,
        title = title,
        seasonNumber = activeSeasonNumber,
        episodeNumber = activeEpisodeNumber,
        episodeTitle = activeEpisodeTitle,
    )
    if (!ServerItemRef.isServerId(parentMetaId)) return inputs
    val imdbId = (metaUiState.meta ?: playerMeta)
        ?.takeIf { it.id == parentMetaId }
        ?.imdbId
        ?.takeIf { it.startsWith("tt") }
    return if (imdbId != null) inputs.copy(parentMetaId = imdbId, videoId = null) else inputs.copy(title = "")
}

private fun TrackingScrobbleItemInputs.buildMedia(): TrackingMediaReference =
    buildTrackingMediaReference(
        contentType = contentType,
        parentMetaId = parentMetaId,
        videoId = videoId,
        title = title,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        episodeTitle = episodeTitle,
    )

internal fun PlayerScreenRuntime.currentTrackingMedia(): TrackingMediaReference =
    snapshotTrackingScrobbleItemInputs().buildMedia()

internal fun PlayerScreenRuntime.emitTrackingScrobbleStart(pendingRestart: PendingSeekScrobbleRestart? = null) {
    if (!shouldTrackWatchProgress || (pendingRestart != null && !isCurrentPendingSeekRestart(pendingRestart))) return
    if (isShortPlaceholderDuration(playbackSnapshot.durationMs)) return
    if (hasRequestedScrobbleStartForCurrentItem) return
    hasRequestedScrobbleStartForCurrentItem = true
    val requestGeneration = scrobbleStartRequestGeneration + 1L
    scrobbleStartRequestGeneration = requestGeneration

    scope.launch {
        if (pendingRestart != null && !isCurrentPendingSeekRestart(pendingRestart)) {
            // Release only this unchanged playback's queued START reservation, never a new item's.
            if (requestGeneration == scrobbleStartRequestGeneration &&
                pendingRestart.matchesPlayback(captureSeekPlaybackOwnership())) {
                hasRequestedScrobbleStartForCurrentItem = false
            }
            return@launch
        }
        if (isShortPlaceholderDuration(playbackSnapshot.durationMs)) return@launch
        val media = pendingRestart?.media ?: currentTrackingMedia()
        if (!media.hasResolvableIdentity) {
            hasRequestedScrobbleStartForCurrentItem = false
            return@launch
        }
        if (requestGeneration != scrobbleStartRequestGeneration || !hasRequestedScrobbleStartForCurrentItem) {
            return@launch
        }
        currentTrackingMedia = media
        TrackingScrobbleCoordinator.scrobble(
            profileId = pendingRestart?.profileId ?: profileId,
            action = TrackingScrobbleAction.START,
            event = TrackingScrobbleEvent(
                media = media,
                progressPercent = currentPlaybackProgressPercent().toDouble(),
            ),
        )
    }
}

internal fun PlayerScreenRuntime.emitTrackingScrobblePause(progressPercent: Float? = null) {
    emitTrackingScrobbleTerminal(
        action = TrackingScrobbleAction.PAUSE,
        progressPercent = progressPercent,
    )
}

internal fun PlayerScreenRuntime.emitTrackingScrobbleStop(progressPercent: Float? = null) {
    emitTrackingScrobbleTerminal(
        action = TrackingScrobbleAction.STOP,
        progressPercent = progressPercent,
    )
}

private fun PlayerScreenRuntime.emitTrackingScrobbleTerminal(
    action: TrackingScrobbleAction,
    progressPercent: Float?,
) {
    if (!shouldTrackWatchProgress) return
    if (isShortPlaceholderDuration(playbackSnapshot.durationMs)) return
    val provided = progressPercent
    if (!hasRequestedScrobbleStartForCurrentItem && (provided ?: 0f) < 80f) return

    val percent = provided ?: currentPlaybackProgressPercent()
    val mediaSnapshot = currentTrackingMedia
    val inputsSnapshot = snapshotTrackingScrobbleItemInputs()
    CoroutineScope(scope.coroutineContext.minusKey(Job) + SupervisorJob()).launch {
        val media = mediaSnapshot ?: inputsSnapshot.buildMedia()
        if (!media.hasResolvableIdentity) return@launch
        TrackingScrobbleCoordinator.scrobble(
            profileId = profileId,
            action = action,
            event = TrackingScrobbleEvent(media = media, progressPercent = percent.toDouble()),
        )
    }
    currentTrackingMedia = null
    hasRequestedScrobbleStartForCurrentItem = false
    pendingSeekScrobbleRestart = null
    scrobbleStartRequestGeneration += 1L
}

internal fun PlayerScreenRuntime.emitStopScrobbleForCurrentProgress(completionPercent: Float? = null) {
    if (isShortPlaceholderDuration(playbackSnapshot.durationMs)) return
    val progressPercent = (completionPercent ?: currentPlaybackProgressPercent()).coerceIn(0f, 100f)
    if (!shouldSendStopScrobble(hasRequestedScrobbleStartForCurrentItem, progressPercent)) {
        return
    }
    if (progressPercent < 80f) {
        emitTrackingScrobbleStop(progressPercent)
        return
    }

    if (progressPercent >= 80f && !hasSentCompletionScrobbleForCurrentItem) {
        hasSentCompletionScrobbleForCurrentItem = true
        emitTrackingScrobbleStop(progressPercent)
    }
}

internal fun shouldSendStopScrobble(
    hasActiveScrobble: Boolean,
    progressPercent: Float,
): Boolean = hasActiveScrobble || progressPercent >= 80f

internal fun shouldUpdateTrackingScrobbleAfterSeek(
    hasActiveScrobble: Boolean,
    progressPercent: Float,
): Boolean = hasActiveScrobble && progressPercent >= 1f && progressPercent < 80f

internal fun PlayerScreenRuntime.emitTrackingSeekScrobbleStart(pendingRestart: PendingSeekScrobbleRestart) {
    if (!isCurrentPendingSeekRestart(pendingRestart) || isShortPlaceholderDuration(playbackSnapshot.durationMs)) return
    scope.launch {
        runSeekScrobbleStartIfCurrent(
            isCurrentPlayback = { isCurrentPendingSeekRestart(pendingRestart) },
            isShortDuration = { isShortPlaceholderDuration(playbackSnapshot.durationMs) },
            start = {
                TrackingScrobbleCoordinator.scrobbleSeek(
                    profileId = pendingRestart.profileId,
                    action = TrackingScrobbleAction.START,
                    event = TrackingScrobbleEvent(
                        media = pendingRestart.media,
                        progressPercent = currentPlaybackProgressPercent().toDouble(),
                    ),
                )
            },
        )
    }
}

internal fun PlayerScreenRuntime.tryShowParentalGuide() {
    if (!playerSettingsUiState.showParentalGuide) return
    if (!parentalGuideHasShown && parentalWarnings.isNotEmpty() && !playbackStartedForParentalGuide) {
        playbackStartedForParentalGuide = true
        showParentalGuide = true
        parentalGuideHasShown = true
    }
}

internal suspend fun PlayerScreenRuntime.resolveParentalGuideImdbId(): String? {
    val candidates = listOf(parentMetaId, activeVideoId)
    candidates.firstNotNullOfOrNull(::extractParentalGuideImdbId)?.let { return it }
    // Fallback: use imdb_id from addon meta response
    val metaImdbId = (metaUiState.meta ?: playerMeta)
        ?.takeIf { it.id == parentMetaId }
        ?.imdbId
        ?.takeIf { it.startsWith("tt") }
    if (metaImdbId != null) return metaImdbId
    val tmdbId = candidates.firstNotNullOfOrNull(::extractParentalGuideTmdbId) ?: return null
    return TmdbService.tmdbToImdb(
        tmdbId = tmdbId,
        mediaType = contentType ?: parentMetaType,
    )
}

internal fun PlayerScreenRuntime.emitAddonPlayerEvent(action: AddonPlayerAction) {
    val durationMs = playbackSnapshot.durationMs
    if (isShortPlaceholderDuration(durationMs)) return
    val positionMs = playbackSnapshot.positionMs
    val active = activeAddonPlayerEventTarget
    if (action == AddonPlayerAction.STOP) {
        if (active == null) return
        activeAddonPlayerEventTarget = null
        lastAddonPlayerAction = null
        AddonEventDispatcher.player(active, AddonPlayerAction.STOP, positionMs, durationMs)
        return
    }
    val session = playbackSession
    val target = AddonPlayerEventTarget(type = session.contentType, videoId = session.videoId)
    if (active != null && active != target) {
        AddonEventDispatcher.player(active, AddonPlayerAction.STOP, positionMs, durationMs)
        activeAddonPlayerEventTarget = null
        lastAddonPlayerAction = null
    }
    if (action == AddonPlayerAction.PAUSE && activeAddonPlayerEventTarget == null) return
    activeAddonPlayerEventTarget = target
    lastAddonPlayerAction = action
    AddonEventDispatcher.player(target, action, positionMs, durationMs)
}

internal fun PlayerScreenRuntime.resendAddonPlayerStateAfterSeek() {
    val action = lastAddonPlayerAction ?: return
    emitAddonPlayerEvent(action)
}

internal fun PlayerScreenRuntime.notifySmartDownloadsProgress() {
    SmartDownloadsManager.onPlaybackProgress(
        sourceUrl = activeSourceUrl,
        videoId = playbackSession.videoId,
        parentMetaId = playbackSession.parentMetaId,
        contentType = playbackSession.contentType,
        season = activeSeasonNumber,
        episode = activeEpisodeNumber,
        positionMs = playbackSnapshot.positionMs,
        durationMs = playbackSnapshot.durationMs,
        isEnded = playbackSnapshot.isEnded,
        fallbackNextEpisode = nextEpisodeInfo,
        title = playbackSession.title,
        poster = playbackSession.poster,
        background = playbackSession.background,
        logo = playbackSession.logo,
        currentBingeGroup = currentStreamBingeGroup,
    )
}

internal fun PlayerScreenRuntime.flushWatchProgress(
    scrobbleAction: TrackingScrobbleAction = TrackingScrobbleAction.STOP,
    completionPercent: Float? = null,
) {
    if (!shouldTrackWatchProgress) return
    notifySmartDownloadsProgress()
    when (scrobbleAction) {
        TrackingScrobbleAction.PAUSE -> emitTrackingScrobblePause()
        TrackingScrobbleAction.STOP -> emitStopScrobbleForCurrentProgress(completionPercent)
        TrackingScrobbleAction.START -> Unit
    }
    when (scrobbleAction) {
        TrackingScrobbleAction.PAUSE -> emitAddonPlayerEvent(AddonPlayerAction.PAUSE)
        TrackingScrobbleAction.STOP -> emitAddonPlayerEvent(AddonPlayerAction.STOP)
        TrackingScrobbleAction.START -> Unit
    }
    WatchProgressRepository.flushPlaybackProgress(
        session = playbackSession,
        snapshot = playbackSnapshot,
    )
}

/** Identity captured before a delayed seek continuation; controller identity also rejects A→B→A. */
internal class SeekPlaybackOwnership(
    private val key: PlaybackKey,
    private val profileId: Int,
    private val parentMetaId: String,
    private val parentMetaType: String,
    private val controller: Any?,
) {
    fun matches(other: SeekPlaybackOwnership): Boolean =
        key == other.key && profileId == other.profileId && parentMetaId == other.parentMetaId &&
            parentMetaType == other.parentMetaType && controller === other.controller
}

private fun PlayerScreenRuntime.captureSeekPlaybackOwnership(): SeekPlaybackOwnership =
    SeekPlaybackOwnership(activePlaybackKey, profileId, parentMetaId, parentMetaType, playerController)

/** Keep the paused restart's original playback, local account and media until consumption. */
internal class PendingSeekScrobbleRestart(
    private val playback: SeekPlaybackOwnership,
    val profileId: Int,
    private val profileRevision: Long,
    private val trackingOwner: MetadataAccessOwner,
    val media: TrackingMediaReference,
) {
    fun matchesPlayback(current: SeekPlaybackOwnership): Boolean = playback.matches(current)

    fun isCurrent(
        current: SeekPlaybackOwnership,
        currentProfileId: Int,
        currentProfileRevision: Long,
    ): Boolean = matchesPlayback(current) && profileId == currentProfileId &&
        profileRevision == currentProfileRevision && trackingOwner.isCurrent()
}

internal fun PlayerScreenRuntime.isCurrentPendingSeekRestart(pending: PendingSeekScrobbleRestart): Boolean =
    shouldTrackWatchProgress && pending.isCurrent(
        captureSeekPlaybackOwnership(),
        ProfileRepository.activeProfileId,
        ProfileRepository.profileSettingsRevocations.value,
    )

/** A STOP may already have reached a tracker. Finish it, but never restart a revoked playback. */
internal suspend fun runSeekScrobbleStopAndRestart(
    isCurrentPlayback: () -> Boolean,
    isShortDuration: () -> Boolean,
    shouldRestart: () -> Boolean,
    isPlaying: () -> Boolean,
    stop: suspend () -> Unit,
    restart: suspend () -> Unit,
    setPendingRestart: (Boolean) -> Unit,
) {
    if (!isCurrentPlayback() || isShortDuration()) return
    stop()
    if (!isCurrentPlayback() || !shouldRestart() || isShortDuration()) return
    if (isPlaying()) {
        setPendingRestart(false)
        restart()
    } else {
        setPendingRestart(true)
    }
}

internal suspend fun runSeekScrobbleStartIfCurrent(
    isCurrentPlayback: () -> Boolean,
    isShortDuration: () -> Boolean,
    start: suspend () -> Unit,
) {
    if (isCurrentPlayback() && !isShortDuration()) start()
}

internal fun PlayerScreenRuntime.scheduleProgressSyncAfterSeek() {
    if (!shouldTrackWatchProgress) return
    val shouldRestartScrobbleAfterSeek = shouldPlay || playbackSnapshot.isPlaying
    val seekPlayback = captureSeekPlaybackOwnership()
    val seekProfileId = profileId
    val seekProfileRevision = ProfileRepository.profileSettingsRevocations.value
    // An auth reset can reserve the old owner before profile settings are revoked.
    // Capture the active scrobble's local lease at seek scheduling, never after delay.
    val trackingOwner = if (hasRequestedScrobbleStartForCurrentItem) captureMetadataAccessOwner() else null
    fun isCurrentSeekPlayback(): Boolean =
        seekPlayback.matches(captureSeekPlaybackOwnership()) &&
            ProfileRepository.profileSettingsRevocations.value == seekProfileRevision &&
            shouldTrackWatchProgress

    seekProgressSyncJob?.cancel()
    seekProgressSyncJob = scope.launch {
        delay(PlayerSeekProgressSyncDebounceMs)
        if (!isCurrentSeekPlayback() || isShortPlaceholderDuration(playbackSnapshot.durationMs)) return@launch
        WatchProgressRepository.upsertPlaybackProgress(
            session = playbackSession,
            snapshot = playbackSnapshot,
        )
        notifySmartDownloadsProgress()
        resendAddonPlayerStateAfterSeek()

        val progressPercent = currentPlaybackProgressPercent()
        if (
            !shouldUpdateTrackingScrobbleAfterSeek(
                hasActiveScrobble = hasRequestedScrobbleStartForCurrentItem,
                progressPercent = progressPercent,
            )
        ) {
            return@launch
        }

        val media = currentTrackingMedia ?: currentTrackingMedia()
        if (!media.hasResolvableIdentity) return@launch
        val stopEvent = TrackingScrobbleEvent(
            media = media,
            progressPercent = progressPercent.toDouble(),
        )
        // A completed STOP belongs to the captured playback and local owner.
        // Do not admit a different account after the debounce.
        if (trackingOwner == null) return@launch
        scope.launch {
            runSeekScrobbleStopAndRestart(
                isCurrentPlayback = {
                    isCurrentSeekPlayback() && ProfileRepository.activeProfileId == seekProfileId &&
                        trackingOwner.isCurrent()
                },
                isShortDuration = { isShortPlaceholderDuration(playbackSnapshot.durationMs) },
                shouldRestart = { shouldRestartScrobbleAfterSeek && shouldPlay && !playbackSnapshot.isEnded },
                isPlaying = { playbackSnapshot.isPlaying },
                stop = {
                    TrackingScrobbleCoordinator.scrobbleSeek(
                        profileId = seekProfileId,
                        action = TrackingScrobbleAction.STOP,
                        event = stopEvent,
                    )
                },
                restart = {
                    TrackingScrobbleCoordinator.scrobbleSeek(
                        profileId = seekProfileId,
                        action = TrackingScrobbleAction.START,
                        event = stopEvent.copy(
                            progressPercent = currentPlaybackProgressPercent().toDouble(),
                        ),
                    )
                },
                setPendingRestart = { restart ->
                    pendingSeekScrobbleRestart = if (restart) PendingSeekScrobbleRestart(
                        seekPlayback, seekProfileId, seekProfileRevision, trackingOwner, media,
                    ) else null
                },
            )
        }
    }
}

internal fun PlayerScreenRuntime.persistPlaybackProgressTick() {
    if (!shouldTrackWatchProgress) return
    notifySmartDownloadsProgress()
    val now = WatchProgressClock.nowEpochMs()
    if (now - lastProgressPersistEpochMs < PlaybackProgressPersistIntervalMs) return
    lastProgressPersistEpochMs = now
    WatchProgressRepository.upsertPlaybackProgress(
        session = playbackSession,
        snapshot = playbackSnapshot,
        syncRemote = false,
    )
}

internal val AndroidPlaybackEngine.switchTarget: AndroidPlaybackEngine
    get() = if (this == AndroidPlaybackEngine.Libmpv) AndroidPlaybackEngine.ExoPlayer else AndroidPlaybackEngine.Libmpv

// ClearKey HLS is unsupported on both Android engines: Media3 documents ClearKey CENC for DASH,
// while the bundled FFmpeg path cannot reliably decrypt the HLS SAMPLE-AES-CTR variant.
internal val PlayerScreenRuntime.clearKeyHlsUnsupported: Boolean
    get() = isClearKeyHlsPlayback(
        clearKeys = activeStream?.behaviorHints?.clearKeys,
        streamType = activeStreamType,
        sourceUrl = activeSourceUrl,
        sourceAudioUrl = activeSourceAudioUrl,
    )

internal fun PlayerScreenRuntime.switchPlaybackEngine() {
    val target = playerController?.playbackEngine?.switchTarget ?: return
    if (clearKeyHlsUnsupported) return
    flushWatchProgress()
    if (initialSeekApplied) {
        activeInitialPositionMs = playbackSnapshot.positionMs.coerceAtLeast(0L)
        activeInitialProgressFraction = null
    }
    // Capture the current track selection so it can be restored on the new engine.
    rememberCurrentTrackPreferenceForEngineSwitch(target)
    playbackEngineOverride = target
    // A manual switch is an explicit user decision: never let the automatic engine
    // failover drag the user back to the engine they just switched away from.
    engineFailoverDisarmed = true
    showGestureFeedback(
        GestureFeedbackState(
            messageRes = Res.string.player_engine_switching_manual_message,
            messageArgs = listOf(target.label),
        ),
    )
}

/**
 * Switches engines only for decoder, renderer or parsing failures when automatic failover is
 * enabled. Network errors and unspecified runtime failures are not evidence that another engine
 * can fix the problem. Applies whichever engine is selected; fires once per source and never
 * after a manual engine switch.
 *
 * @return true when the failover was started and the caller should swallow the error.
 */
internal fun PlayerScreenRuntime.maybeFailoverPlaybackEngine(
    resolvedAutoEngine: AndroidPlaybackEngine?,
    message: String?,
): Boolean {
    if (!shouldFailoverPlaybackEngine(message)) return false
    if (!playerSettingsUiState.autoSwitchPlaybackEngineOnError) return false
    if (engineFailoverDisarmed) return false
    val sourceIdentity = activePlaybackIdentity
    if (engineFailoverSourceIdentity == sourceIdentity) return false

    val current = playerController?.playbackEngine
        ?: playbackEngineOverride
        ?: resolvedAutoEngine
        ?: playerSettingsUiState.androidPlaybackEngine
    val target = if (current == AndroidPlaybackEngine.Libmpv) {
        AndroidPlaybackEngine.ExoPlayer
    } else {
        AndroidPlaybackEngine.Libmpv
    }

    if (clearKeyHlsUnsupported) return false

    engineFailoverTriggered = true
    engineFailoverSourceIdentity = sourceIdentity
    flushWatchProgress()
    if (initialSeekApplied) {
        activeInitialPositionMs = playbackSnapshot.positionMs.coerceAtLeast(0L)
        activeInitialProgressFraction = null
    }
    // Capture the current track selection so it can be restored on the new engine.
    rememberCurrentTrackPreferenceForEngineSwitch(target)
    playbackEngineOverride = target
    showGestureFeedback(
        GestureFeedbackState(
            messageRes = Res.string.player_engine_switching_automatic_message,
            messageArgs = listOf(target.label),
        ),
    )
    return true
}

internal fun PlayerScreenRuntime.openStreamInfo() {
    refreshTracks()
    val controller = playerController
    scope.launch {
        streamMediaInfo = controller?.getMediaInfo() ?: PlayerMediaInfo()
        showStreamInfo = true
    }
}

internal fun shouldApplyAbruptEndMessage(
    isSamePlayback: Boolean,
    currentPreservedPositionMs: Long?,
    messagePositionMs: Long,
): Boolean = isSamePlayback && currentPreservedPositionMs == messagePositionMs
