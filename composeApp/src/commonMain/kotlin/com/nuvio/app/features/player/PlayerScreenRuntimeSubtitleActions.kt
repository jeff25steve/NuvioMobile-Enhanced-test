package com.nuvio.app.features.player

import com.nuvio.app.core.i18n.localizedNoSubtitleLinesFound
import com.nuvio.app.core.i18n.localizedSubtitleLinesLoadError
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.autosync.AutoSyncPlayerController
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.streams.StreamHashSource
import com.nuvio.app.features.streams.StreamLinkCacheRepository
import com.nuvio.app.features.usenet.BUILT_IN_USENET_GROUP_ID
import com.nuvio.app.features.usenet.UsenetKeptLinks
import com.nuvio.app.features.usenet.UsenetRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

internal data class SubtitleHashPlaybackIdentity(
    val profileId: Int,
    val videoId: String?,
    val parentMetaId: String,
    val contentType: String,
    val season: Int?,
    val episode: Int?,
    val sourceUrl: String,
    val hashUrl: String,
    val requestHeaders: Map<String, String>,
    val responseHeaders: Map<String, String>,
    val sourceIdentity: String?,
    val torrentFilename: String?,
) {
    override fun toString(): String = "SubtitleHashPlaybackIdentity"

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

/** Admit a hash result only inside its original owner and exact current source. */
internal fun publishSubtitleHashIfCurrent(
    owner: MetadataAccessOwner?,
    request: SubtitleHashPlaybackIdentity,
    currentProfileId: Int,
    isCurrentRequest: () -> Boolean,
    currentPlayback: () -> SubtitleHashPlaybackIdentity,
    publish: () -> Boolean,
): Boolean {
    if (!isCurrentRequest()) return false
    return owner?.readIfCurrent {
        if (currentProfileId != request.profileId ||
            !isSameSubtitleHashPlayback(request, currentPlayback())) false
        else publish()
    } == true
}

private fun PlayerScreenRuntime.captureSubtitleHashPlaybackIdentity(): SubtitleHashPlaybackIdentity =
    SubtitleHashPlaybackIdentity(
        profileId = profileId,
        videoId = activeVideoId,
        parentMetaId = parentMetaId,
        contentType = contentType ?: parentMetaType,
        season = activeSeasonNumber,
        episode = activeEpisodeNumber,
        sourceUrl = activeSourceUrl,
        hashUrl = p2pResolvedSourceUrl ?: activeSourceUrl,
        requestHeaders = if (p2pResolvedSourceUrl != null) emptyMap() else activeSourceHeaders.toMap(),
        responseHeaders = activeSourceResponseHeaders.toMap(),
        sourceIdentity = activeSourceIdentityKey,
        torrentFilename = activeTorrentFilename,
    )

private fun PlayerScreenRuntime.captureStreamHashSource(request: SubtitleHashPlaybackIdentity): StreamHashSource? {
    val torrent = activeTorrentInfoHash
    if (torrent != null && p2pResolvedSourceUrl != null) {
        return StreamHashSource.Torrent(torrent, activeTorrentFileIdx, request.torrentFilename)
    }
    val stream = activeStream
    val nzbUrl = stream?.nzbUrl
    if (stream != null && !nzbUrl.isNullOrBlank()) {
        // Built-in reuse stores the sanitized NZB and selected pack coordinates, not its engine URL.
        if (stream.addonId != BUILT_IN_USENET_GROUP_ID) return null
        return StreamHashSource.Usenet(
            UsenetKeptLinks.withoutApiKeys(nzbUrl, UsenetRepository.sources()),
            stream.addonId, stream.usenetSeason, stream.usenetEpisode,
        )
    }
    return StreamHashSource.Direct(request.sourceUrl, request.requestHeaders, request.responseHeaders)
}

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
    val hashUrl = p2pResolvedSourceUrl ?: activeSourceUrl
    if (extras?.videoHash == null && hashUrl.isNotBlank() &&
        (hashUrl.startsWith("http://", true) || hashUrl.startsWith("https://", true))
    ) {
        val request = captureSubtitleHashPlaybackIdentity()
        // Preserve the original local owner and exact cache entry before asynchronous hashing.
        // An unavailable owner does not prevent fetching subtitles with the computed hash.
        val owner = if (ProfileRepository.activeProfileId == request.profileId) captureMetadataAccessOwner() else null
        val cacheSource = if (owner != null && playerSettingsUiState.streamReuseLastLinkEnabled) {
            // Cache identity is optional. A local configuration failure cannot block subtitle discovery.
            try {
                captureStreamHashSource(request)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        } else null
        val cacheKey = cacheSource?.let { request.cacheKey() }
        SubtitleRepository.fetchAddonSubtitlesWithHashComputation(
            type = type,
            videoId = videoId,
            extras = extras,
            sourceUrl = request.hashUrl,
            sourceHeaders = request.requestHeaders,
            // Capture the exact payload on the existing background hash worker before any network read.
            prepareExtrasUpdate = {
                val cacheTarget = if (cacheKey != null && cacheSource != null) owner?.readIfCurrent {
                    if (ProfileRepository.activeProfileId == request.profileId) {
                        StreamLinkCacheRepository.captureVideoHashTarget(cacheKey, request.profileId, cacheSource)
                    } else null
                } else null
                val onUpdated: suspend (SubtitleRequestExtras, () -> Boolean) -> Unit = { enriched, isCurrentRequest ->
                    // Playback mutations and source switching are serialized on Main.
                    val canPersist = withContext(Dispatchers.Main.immediate) {
                        publishSubtitleHashIfCurrent(
                            owner = owner,
                            request = request,
                            currentProfileId = ProfileRepository.activeProfileId,
                            isCurrentRequest = isCurrentRequest,
                            currentPlayback = { captureSubtitleHashPlaybackIdentity() },
                            publish = {
                                activeSubtitleExtras = enriched
                                playerSettingsUiState.streamReuseLastLinkEnabled
                            },
                        )
                    }
                    // A differing replacement payload (even with the same URL) is not this hash's target.
                    // Keep the storage transaction off Main and under the original local-owner fence.
                    if (canPersist && cacheTarget != null && isCurrentRequest()) owner?.readIfCurrent {
                        if (ProfileRepository.activeProfileId == request.profileId) {
                            StreamLinkCacheRepository.updateVideoHash(cacheTarget, enriched.videoHash, enriched.videoSize)
                        }
                    }
                }
                onUpdated
            },
        )
    } else {
        SubtitleRepository.fetchAddonSubtitles(type, videoId, extras)
    }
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
