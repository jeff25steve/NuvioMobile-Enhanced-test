package com.nuvio.app.features.trailer

internal object FlavorTrailerPlaybackBackend : TrailerPlaybackBackend {
    override suspend fun resolveFromYouTubeUrl(youtubeUrl: String): TrailerPlaybackSource? = null

    override suspend fun resolveSingleUrlFromYouTubeUrl(youtubeUrl: String): String? = null
}
