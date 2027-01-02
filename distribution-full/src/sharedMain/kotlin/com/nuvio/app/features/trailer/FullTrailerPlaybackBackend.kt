package com.nuvio.app.features.trailer

internal object FullTrailerPlaybackBackend : TrailerPlaybackBackend {
    private val extractor by lazy { InAppYouTubeExtractor() }

    override suspend fun resolveFromYouTubeUrl(youtubeUrl: String): TrailerPlaybackSource? {
        if (youtubeUrl.isBlank()) return null
        return extractor.extractPlaybackSource(youtubeUrl)
    }

    override suspend fun resolveSingleUrlFromYouTubeUrl(youtubeUrl: String): String? {
        if (youtubeUrl.isBlank()) return null
        return extractor.extractSingleUrl(youtubeUrl)
    }
}
