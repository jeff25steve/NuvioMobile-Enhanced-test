package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

interface PlayerEngineController {
    val playbackEngine: AndroidPlaybackEngine? get() = null
    /** Remote casting does not authorize an automatic return to a lost local audio output. */
    val isRemotePlayback: Boolean get() = false
    val supportsInteractiveScrubbing: Boolean get() = playbackEngine == AndroidPlaybackEngine.ExoPlayer
    val supportsNightMode: Boolean get() = true
    fun play()
    /** An explicit local play action, unlike remote synchronization or automatic recovery. */
    fun playFromUser() = play()
    fun pause()
    fun seekTo(positionMs: Long)
    /** Enables decoder optimizations only while the user actively drags the timeline. */
    fun setScrubbingMode(enabled: Boolean, fractionalSeekTolerance: Double? = null) {}
    fun seekBy(offsetMs: Long)
    fun retry()
    fun isPictureInPictureSupported(): Boolean = false
    fun startPictureInPicture() {}
    fun setVideoZoom(scale: Float) {}
    fun showCastDialog() {}
    fun setPlaybackSpeed(speed: Float)
    fun networkSpeedBytesPerSecond(): Long? = null
    fun currentPlayerVolume(): PlayerAudioLevel = PlayerAudioLevel(
        fraction = 1f,
        isMuted = false,
    )
    fun setPlayerVolume(level: Float): PlayerAudioLevel = PlayerAudioLevel(
        fraction = 1f,
        isMuted = false,
    )
    fun setMuted(muted: Boolean) {}
    fun getAudioTracks(): List<AudioTrack>
    fun getSubtitleTracks(): List<SubtitleTrack>
    fun applyAudioLanguagePreferences(languages: List<String>)
    fun selectAudioTrack(index: Int)
    fun selectSubtitleTrack(index: Int)
    fun setSubtitleUri(url: String)
    fun clearExternalSubtitle()
    fun clearExternalSubtitleAndSelect(trackIndex: Int)
    fun applySubtitleStyle(style: SubtitleStyleState) {}
    fun applySubtitlePreferences(
        preferredLanguage: String,
        secondaryPreferredLanguage: String? = null,
        useForcedSubtitles: Boolean,
        autoSelectionApplied: Boolean,
        hasActiveSubtitle: Boolean,
        useCustomSubtitles: Boolean = false,
    ) {}
    /**
     * Enables or disables hardware-keyboard shortcuts that a platform handles outside Compose
     * (currently only iOS/mpv). Disabled while an overlay owns the keyboard or the controls
     * are locked.
     */
    fun setKeyboardShortcutsEnabled(enabled: Boolean) {}

    /**
     * Routes a shortcut the platform recognised back into the player runtime, so a key press
     * takes exactly the same path as the equivalent tap or gesture.
     */
    fun setKeyboardShortcutHandler(handler: ((PlayerKeyboardShortcut) -> Unit)?) {}
    fun setSubtitleDelayMs(delayMs: Int) {}
    /** True only for mpv engines that support full user overrides of ASS/SSA tracks. */
    val supportsAssStyleCustomization: Boolean get() = false
    /** True when this engine can render unpositioned SRT/WebVTT text in available letterbox space. */
    val supportsLetterboxTextSubtitles: Boolean get() = false
    /** Whether [setAudioDelayMs] has an effect; the player hides the audio delay control otherwise. */
    val supportsAudioDelay: Boolean get() = false
    /** Plays the audio [delayMs] later than the video; negative values play it earlier. */
    fun setAudioDelayMs(delayMs: Int) {}
    /** Whether [setAudioAmplificationDb] has an effect; the player hides the amplification control otherwise. */
    val supportsAudioAmplification: Boolean get() = false
    /** Boosts the audio by [db] decibels, from 0 (off) to [AUDIO_AMPLIFICATION_MAX_DB]. */
    fun setAudioAmplificationDb(db: Int) {}
    /** Whether the audio playing now goes through a downmix whose center level [setCenterMixLevelDb] changes. */
    fun isCenterMixActive(): Boolean = false
    /** Center channel level in the downmix, from [CENTER_MIX_LEVEL_MIN_DB] to [CENTER_MIX_LEVEL_MAX_DB]. */
    fun setCenterMixLevelDb(db: Int) {}
    fun configureIosVideoOutput(settings: PlayerSettingsUiState) {}
    fun updateNowPlayingMetadata(info: PlayerNowPlayingInfo) {}
    fun clearNowPlayingInfo() {}
    suspend fun getMediaInfo(): PlayerMediaInfo = PlayerMediaInfo()
    /** The loaded file's chapters, unsorted; empty when the engine cannot read them. */
    suspend fun getChapters(): List<PlayerChapter> = emptyList()
    fun selectDiscTitle(index: Int) {}
    fun loadDiscTitleDetails() {}
}

internal fun sanitizePlaybackHeaders(headers: Map<String, String>?): Map<String, String> {
    val rawHeaders = headers ?: return emptyMap()
    if (rawHeaders.isEmpty()) return emptyMap()

    val sanitized = LinkedHashMap<String, String>(rawHeaders.size)
    rawHeaders.forEach { (rawKey, rawValue) ->
        val key = rawKey.trim()
        val value = rawValue.trim()
        if (key.isEmpty() || value.isEmpty()) return@forEach
        if (key.equals("Range", ignoreCase = true)) return@forEach
        sanitized[key] = value
    }
    return sanitized
}

internal fun sanitizePlaybackResponseHeaders(headers: Map<String, String>?): Map<String, String> {
    val rawHeaders = headers ?: return emptyMap()
    if (rawHeaders.isEmpty()) return emptyMap()

    val sanitized = LinkedHashMap<String, String>(rawHeaders.size)
    rawHeaders.forEach { (rawKey, rawValue) ->
        val key = rawKey.trim()
        val value = rawValue.trim()
        if (key.isEmpty() || value.isEmpty()) return@forEach
        sanitized[key] = value
    }
    return sanitized
}

@Composable
expect fun PlatformPlayerSurface(
    sourceUrl: String,
    sourceAudioUrl: String? = null,
    sourceHeaders: Map<String, String> = emptyMap(),
    sourceResponseHeaders: Map<String, String> = emptyMap(),
    // ClearKey DRM pairs (kid:key,kid:key in normalized hex), or null.
    clearKeys: String? = null,
    playbackDrm: PlaybackDrm? = null,
    externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle> = emptyList(),
    streamType: String? = null,
    useYoutubeChunkedPlayback: Boolean = false,
    modifier: Modifier = Modifier,
    playWhenReady: Boolean = true,
    audioRoutePaused: Boolean,
    initialPositionMs: Long? = null,
    initialPositionRequestKey: String? = null,
    resizeMode: PlayerResizeMode = PlayerResizeMode.Fit,
    playbackEngine: AndroidPlaybackEngine? = null,
    animeContent: Boolean = false,
    useNativeController: Boolean = false,
    discPlaybackEnabled: Boolean = false,
    /** A Live TV channel: an endless stream that gets live-specific buffering and recovery. */
    liveStream: Boolean = false,
    onInitialPositionHandled: (key: String, handled: Boolean) -> Unit = { _, _ -> },
    /** Terminal output-route pause or subsequent explicit play; not an ordinary buffering/focus event. */
    onAudioRoutePlaybackIntentChanged: (Boolean) -> Unit,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
    onError: (String?) -> Unit,
)

/** A route pause follows the same launch across automatic engine/source replacement. */
internal data class AudioRoutePlaybackOwner(
    val profileId: Int,
    val launchId: Long?,
    val parentMetaId: String,
    val parentMetaType: String,
    val videoId: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
)

/** Only a genuine new launch restores the default play intent after retiring a route pause. */
internal fun isNewAudioRoutePlaybackLaunch(
    retired: AudioRoutePlaybackOwner,
    current: AudioRoutePlaybackOwner,
): Boolean = retired.launchId != null && current.launchId != null && current.launchId != retired.launchId

/** Only the currently mounted playback may report a terminal output-route intent. */
internal fun audioRouteIntentForCurrentPlayback(
    active: Boolean,
    callbackKey: PlaybackKey,
    currentKey: PlaybackKey,
    callbackOwner: AudioRoutePlaybackOwner,
    currentOwner: AudioRoutePlaybackOwner,
    requestedPlayback: Boolean,
): Boolean? = requestedPlayback.takeIf {
    active && callbackKey == currentKey && callbackOwner == currentOwner
}

/** Automatic recovery, source replacement and remote playback cannot reopen a lost route. */
internal fun routePlaybackRequest(requested: Boolean, routePaused: Boolean): Boolean =
    requested && !routePaused

/** A remote Party resume is not a local user's permission to reopen an audio output. */
internal fun partyPlaybackIntent(
    paused: Boolean,
    force: Boolean,
    currentShouldPlay: Boolean,
    routePaused: Boolean,
): Boolean? = when {
    !paused && routePaused -> null
    !force && currentShouldPlay == !paused -> null
    else -> !paused
}
