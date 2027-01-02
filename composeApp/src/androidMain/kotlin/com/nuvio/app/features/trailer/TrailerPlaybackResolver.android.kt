package com.nuvio.app.features.trailer

actual object TrailerPlaybackResolver {
    private val backend: TrailerPlaybackBackend = requireNotNull(DistributionTrailerSelector.backend())

    actual suspend fun resolveFromYouTubeUrl(youtubeUrl: String): TrailerPlaybackSource? =
        backend.resolveFromYouTubeUrl(youtubeUrl)

    actual suspend fun resolveSingleUrlFromYouTubeUrl(youtubeUrl: String): String? =
        backend.resolveSingleUrlFromYouTubeUrl(youtubeUrl)
}
