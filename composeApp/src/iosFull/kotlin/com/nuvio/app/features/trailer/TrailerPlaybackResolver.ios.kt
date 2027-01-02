package com.nuvio.app.features.trailer

actual object TrailerPlaybackResolver {
    actual suspend fun resolveFromYouTubeUrl(youtubeUrl: String): TrailerPlaybackSource? =
        FullTrailerPlaybackBackend.resolveFromYouTubeUrl(youtubeUrl)

    actual suspend fun resolveSingleUrlFromYouTubeUrl(youtubeUrl: String): String? =
        FullTrailerPlaybackBackend.resolveSingleUrlFromYouTubeUrl(youtubeUrl)
}
