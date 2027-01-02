package com.nuvio.app.features.trailer

/** The distribution-specific resolver only; caller eligibility and playback remain unchanged. */
interface TrailerPlaybackBackend {
    suspend fun resolveFromYouTubeUrl(youtubeUrl: String): TrailerPlaybackSource?
    suspend fun resolveSingleUrlFromYouTubeUrl(youtubeUrl: String): String?
}
