package com.nuvio.app.features.player

/** Current playback facts available without another engine query, timer or raw source identifier. */
internal enum class PlaybackDiagnosticState { Unavailable, Opening, Buffering, Playing, Paused, Ended }
internal enum class PlaybackDiagnosticEngine { Unknown, ExoPlayer, Libmpv, Remote }
internal enum class PlaybackDiagnosticQuality { Source, Adaptive, Selected }

internal data class PlaybackDiagnosticFacts(
    val state: PlaybackDiagnosticState,
    val engine: PlaybackDiagnosticEngine,
    val quality: PlaybackDiagnosticQuality,
    val bufferedAheadSeconds: Int? = null,
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    val speed: Float? = null,
) {
    /** Contains fixed categories and bounded numeric observations only. Never a URL, title or device name. */
    fun logMessage(): String = buildString {
        append("open playback info state=")
        append(state.name.lowercase())
        append(" engine=")
        append(engine.name.lowercase())
        append(" quality=")
        append(quality.name.lowercase())
        bufferedAheadSeconds?.let { append(" bufferedAheadSeconds="); append(it) }
        if (videoWidth != null && videoHeight != null) {
            append(" actual=")
            append(videoWidth)
            append('x')
            append(videoHeight)
        }
        speed?.let { append(" speed="); append(it) }
    }
}

/** Only an explicitly opened info/debug view should request this local projection. */
internal fun playbackDiagnosticFacts(
    activeKey: PlaybackKey,
    snapshotKey: PlaybackKey?,
    snapshot: PlayerPlaybackSnapshot,
    engine: AndroidPlaybackEngine?,
    remote: Boolean,
    quality: PlaybackDiagnosticQuality,
): PlaybackDiagnosticFacts {
    if (snapshotKey != activeKey) {
        return PlaybackDiagnosticFacts(PlaybackDiagnosticState.Unavailable, PlaybackDiagnosticEngine.Unknown, quality)
    }
    val state = when {
        snapshot.isEnded -> PlaybackDiagnosticState.Ended
        snapshot.isOpening -> PlaybackDiagnosticState.Opening
        snapshot.isLoading -> PlaybackDiagnosticState.Buffering
        snapshot.isPlaying -> PlaybackDiagnosticState.Playing
        else -> PlaybackDiagnosticState.Paused
    }
    val resolvedEngine = when {
        remote -> PlaybackDiagnosticEngine.Remote
        engine == AndroidPlaybackEngine.ExoPlayer -> PlaybackDiagnosticEngine.ExoPlayer
        engine == AndroidPlaybackEngine.Libmpv -> PlaybackDiagnosticEngine.Libmpv
        else -> PlaybackDiagnosticEngine.Unknown
    }
    val hasResolution = snapshot.videoWidth in 1..32_768 && snapshot.videoHeight in 1..32_768
    val bufferedAheadSeconds = if (!remote && !snapshot.isOpening &&
        snapshot.positionMs >= 0L && snapshot.bufferedPositionMs >= snapshot.positionMs &&
        (snapshot.durationMs > 0L || snapshot.bufferedPositionMs > 0L)
    ) {
        ((snapshot.bufferedPositionMs - snapshot.positionMs) / 1_000L)
            .takeIf { it <= 86_400L }?.toInt()
    } else null
    return PlaybackDiagnosticFacts(
        state = state,
        engine = resolvedEngine,
        quality = quality,
        bufferedAheadSeconds = bufferedAheadSeconds,
        videoWidth = snapshot.videoWidth.takeIf { hasResolution },
        videoHeight = snapshot.videoHeight.takeIf { hasResolution },
        speed = snapshot.playbackSpeed.takeIf { it.isFinite() && it in 0.1f..16f },
    )
}
