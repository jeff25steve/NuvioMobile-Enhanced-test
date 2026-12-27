package com.nuvio.app.features.player

import com.nuvio.app.core.i18n.localizedNoSubtitleLinesFound
import com.nuvio.app.core.i18n.localizedSubtitleLinesLoadError
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.autosync.AutoSyncPlayerController
import com.nuvio.app.features.streams.StreamLinkCacheRepository
import kotlinx.coroutines.CancellationException

internal data class SubtitleHashPlaybackIdentity(
    val profileId: Int,
    val videoId: String?,
    val parentMetaId: String,
    val contentType: String,
    val season: Int?,
    val episode: Int?,
) {
    fun cacheKey(): String? {
        val id = videoId?.takeIf { it.isNotBlank() } ?: return null
        return StreamLinkCacheRepository.contentKey(
            type = contentType,
            videoId = id,
            parentMetaId = parentMetaId,
            season = season,
            episode = episode,
        )
    }
}

internal fun isSameSubtitleHashPlayback(
    requested: SubtitleHashPlaybackIdentity,
    current: SubtitleHashPlaybackIdentity,
): Boolean = requested == current

internal fun PlayerScreenRuntime.fetchAddonSubtitlesForActiveItem() {
    if (activeSourceUrl.startsWith("file:") && externalSubtitles.isNotEmpty()) {
        SubtitleRepository.clear()
        return
    }
    // Without a network the addon lookup can only hang; keep the local state untouched.
    if (isNetworkOffline()) return
    val type = activeAddonSubtitleType.takeIf { it.isNotBlank() } ?: return
    val videoId = activeVideoId?.takeIf { it.isNotBlank() } ?: return
    val extras = activeSubtitleExtras
    // Hash computation may finish after the user changes episode or profile.
    // Keep its cache write bound to the playback identity that started the request.
    val requestedIdentity = SubtitleHashPlaybackIdentity(
        profileId = profileId,
        videoId = videoId,
        parentMetaId = parentMetaId,
        contentType = contentType ?: parentMetaType,
        season = activeSeasonNumber,
        episode = activeEpisodeNumber,
    )
    // For P2P streams activeSourceUrl is a torrent:// sentinel — the real HTTP URL
    // comes from the local engine once the stream is resolved, mirroring NuvioTV where
    // currentStreamUrl is set to the local engine URL for torrents.
    val hashableUrl = p2pResolvedSourceUrl ?: activeSourceUrl
    if (extras?.videoHash == null && hashableUrl.isNotBlank() &&
        (hashableUrl.startsWith("http://", true) || hashableUrl.startsWith("https://", true))
    ) {
        // Compute hash lazily — same pattern as NuvioTV.
        SubtitleRepository.fetchAddonSubtitlesWithHashComputation(
            type = type,
            videoId = videoId,
            extras = extras,
            sourceUrl = hashableUrl,
            sourceHeaders = if (p2pResolvedSourceUrl != null) emptyMap() else activeSourceHeaders,
            onExtrasUpdated = { enriched ->
                val currentIdentity = SubtitleHashPlaybackIdentity(
                    profileId = profileId,
                    videoId = activeVideoId,
                    parentMetaId = parentMetaId,
                    contentType = contentType ?: parentMetaType,
                    season = activeSeasonNumber,
                    episode = activeEpisodeNumber,
                )
                if (isSameSubtitleHashPlayback(requestedIdentity, currentIdentity)) {
                    activeSubtitleExtras = enriched
                }
                persistComputedVideoHash(requestedIdentity, enriched)
            },
        )
    } else {
        SubtitleRepository.fetchAddonSubtitles(type, videoId, extras)
    }
}

/**
 * After lazy hash computation succeeds, patch the *existing* cached stream link
 * entry with the newly computed hash. Uses a read-modify-write so that we never
 * create a new entry (respecting server-stream exclusions and saveForReuse=false)
 * and never reset cachedAtMs.
 */
private fun PlayerScreenRuntime.persistComputedVideoHash(
    identity: SubtitleHashPlaybackIdentity,
    enriched: SubtitleRequestExtras,
) {
    if (!playerSettingsUiState.streamReuseLastLinkEnabled) return
    val cacheKey = identity.cacheKey() ?: return
    StreamLinkCacheRepository.updateVideoHash(
        contentKey = cacheKey,
        videoHash = enriched.videoHash,
        videoSize = enriched.videoSize,
        profileId = identity.profileId,
    )
}

internal fun PlayerScreenRuntime.setSubtitleDelay(delayMs: Int) {
    (playerController as? AutoSyncPlayerController)?.cancelForManualSubtitleDelay() // AutoSync hook
    val clamped = delayMs.coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS)
    subtitleDelayMs = clamped
    PlayerTrackPreferenceStorage.saveSubtitleDelayMs(playbackSession.videoId, clamped)
    playerController?.setSubtitleDelayMs(clamped)
}

/** In-memory identity only: URLs and headers may contain playback credentials. */
private data class SubtitleCueLoadIdentity(
    val profileId: Int,
    val videoId: String?,
    val parentId: String,
    val season: Int?,
    val episode: Int?,
    val sourceUrl: String,
    val sourceHeaders: Map<String, String>,
    val subtitleId: String,
    val subtitleUrl: String,
    val useCustomSubtitles: Boolean,
) {
    override fun toString(): String = "SubtitleCueLoadIdentity"
}

private fun PlayerScreenRuntime.subtitleCueLoadIdentity(): SubtitleCueLoadIdentity? {
    val subtitle = selectedAddonSubtitle ?: return null
    return SubtitleCueLoadIdentity(
        profileId = profileId,
        videoId = playbackSession.videoId,
        parentId = parentMetaId,
        season = activeSeasonNumber,
        episode = activeEpisodeNumber,
        sourceUrl = activeSourceUrl,
        sourceHeaders = sanitizePlaybackHeaders(activeSourceHeaders).toMap(),
        subtitleId = subtitle.selectionKey,
        subtitleUrl = subtitle.url,
        useCustomSubtitles = useCustomSubtitles,
    )
}

private data class SubtitleCueLoadResult(val cues: List<SubtitleSyncCue>?, val errorMessage: String?)

internal fun PlayerScreenRuntime.resetSubtitleAutoSyncCues() {
    subtitleCueLoadCoordinator.invalidate()
    subtitleAutoSyncState = SubtitleAutoSyncUiState()
}

/** Existing effect keys remain a fallback without cancelling a new matching load. */
internal fun PlayerScreenRuntime.synchronizeSubtitleAutoSyncCues() {
    val request = subtitleCueLoadIdentity()
    if (request == null || (!subtitleCueLoadCoordinator.hasActive(request) &&
            !subtitleCueLoadCoordinator.hasResult(request))) {
        resetSubtitleAutoSyncCues()
    }
}

internal fun PlayerScreenRuntime.loadSubtitleAutoSyncCues(force: Boolean = false) {
    val request = subtitleCueLoadIdentity() ?: return
    val hasCurrentCues = subtitleCueLoadCoordinator.hasResult(request)
    if (!force && ((hasCurrentCues && subtitleAutoSyncState.cues.isNotEmpty()) ||
            subtitleCueLoadCoordinator.hasActive(request))) return
    // Offline: the cue download would only hang, so skip it and leave the state as is.
    if (isNetworkOffline()) return
    subtitleCueLoadCoordinator.start(
        scope = scope,
        identity = request,
        isCurrent = { subtitleCueLoadIdentity() == request },
        onLoading = {
            subtitleAutoSyncState = subtitleAutoSyncState.copy(
                cues = if (hasCurrentCues) subtitleAutoSyncState.cues else emptyList(),
                isLoading = true,
                errorMessage = null,
            )
        },
        load = {
            try {
                val body = httpGetTextWithHeaders(
                    url = request.subtitleUrl,
                    headers = request.sourceHeaders,
                )
                val cues = fixSubtitleSyncCuesForDisplay(PlayerSubtitleCueParser.parse(body, request.subtitleUrl))
                SubtitleCueLoadResult(cues, if (cues.isEmpty()) localizedNoSubtitleLinesFound() else null)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                SubtitleCueLoadResult(null, error.message ?: localizedSubtitleLinesLoadError())
            }
        },
        onResult = { result ->
            subtitleAutoSyncState = subtitleAutoSyncState.copy(
                cues = result.cues ?: subtitleAutoSyncState.cues,
                isLoading = false,
                errorMessage = result.errorMessage,
            )
        },
        onCancelled = {
            subtitleAutoSyncState = subtitleAutoSyncState.copy(isLoading = false)
        },
    )
}

internal fun PlayerScreenRuntime.captureSubtitleAutoSyncTime() {
    subtitleAutoSyncState = subtitleAutoSyncState.copy(
        capturedPositionMs = playbackSnapshot.positionMs.coerceAtLeast(0L),
        errorMessage = null,
    )
    loadSubtitleAutoSyncCues()
}

internal fun PlayerScreenRuntime.applySubtitleAutoSyncCue(cue: SubtitleSyncCue) {
    val request = subtitleCueLoadIdentity() ?: return
    if (!subtitleCueLoadCoordinator.hasResult(request) || cue !in subtitleAutoSyncState.cues) return
    val capturedPositionMs = subtitleAutoSyncState.capturedPositionMs ?: return
    val newDelayMs = (capturedPositionMs - cue.startTimeMs - SUBTITLE_AUTO_SYNC_REACTION_COMPENSATION_MS)
        .toInt()
        .coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS)
    setSubtitleDelay(newDelayMs)
}

internal fun PlayerScreenRuntime.openSubtitleSyncByEar() {
    subtitleSyncHeardPositionMs = null
    subtitleSyncSawPositionMs = null
    showSubtitleModal = false
    showSubtitleSyncByEar = true
}

internal fun PlayerScreenRuntime.closeSubtitleSyncByEar() {
    showSubtitleSyncByEar = false
    subtitleSyncHeardPositionMs = null
    subtitleSyncSawPositionMs = null
}

internal fun PlayerScreenRuntime.captureSubtitleSyncHeard() {
    subtitleSyncHeardPositionMs = playbackSnapshot.positionMs.coerceAtLeast(0L)
    applySubtitleSyncByEarIfReady()
}

internal fun PlayerScreenRuntime.captureSubtitleSyncSaw() {
    subtitleSyncSawPositionMs = playbackSnapshot.positionMs.coerceAtLeast(0L)
    applySubtitleSyncByEarIfReady()
}

private fun PlayerScreenRuntime.applySubtitleSyncByEarIfReady() {
    val heardMs = subtitleSyncHeardPositionMs ?: return
    val sawMs = subtitleSyncSawPositionMs ?: return
    val newDelayMs = (subtitleDelayMs.toLong() + heardMs - sawMs)
        .coerceIn(SUBTITLE_DELAY_MIN_MS.toLong(), SUBTITLE_DELAY_MAX_MS.toLong())
        .toInt()
    setSubtitleDelay(newDelayMs)
    subtitleSyncHeardPositionMs = null
    subtitleSyncSawPositionMs = null
}
