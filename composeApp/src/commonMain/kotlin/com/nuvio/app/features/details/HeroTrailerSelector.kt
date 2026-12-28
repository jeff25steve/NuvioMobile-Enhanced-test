package com.nuvio.app.features.details

import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import kotlinx.coroutines.CancellationException

internal fun selectHeroTrailer(
    trailers: List<MetaTrailer>,
    youTubePlaybackEnabled: Boolean = true,
): MetaTrailer? =
    trailers.asSequence()
        .filter { it.directUrlOrNull() != null || (youTubePlaybackEnabled && it.isPlayableYouTubeTrailerCandidate()) }
        // Rank every playable row: duplicates may contain better provider metadata.
        .maxWithOrNull(
            compareBy<MetaTrailer>(
                { it.fromTmdb },
                { it.directUrlOrNull() != null },
                { it.heroTrailerPriority() },
                { it.publishedAt.orEmpty() },
                { it.size ?: 0 },
                { it.name },
            ),
        )

/** Autoplay uses the same direct-media validation and build policy on Home and Details. */
internal suspend fun resolveHeroTrailerPlayback(
    trailer: MetaTrailer,
    youTubePlaybackEnabled: Boolean,
    resolveYouTube: suspend (String) -> TrailerPlaybackSource? = TrailerPlaybackResolver::resolveFromYouTubeUrl,
): TrailerPlaybackSource? {
    trailer.directUrlOrNull()?.let { return TrailerPlaybackSource(videoUrl = it) }
    if (!youTubePlaybackEnabled || !trailer.isPlayableYouTubeTrailerCandidate()) return null
    return try {
        resolveYouTube(trailer.youtubePlaybackUrl())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        null
    }
}

/** Home can use an already-listed direct trailer when its preferred YouTube source is unavailable. */
internal suspend fun resolveHomeHeroTrailerPlayback(
    trailers: List<MetaTrailer>,
    youTubePlaybackEnabled: Boolean,
    resolveYouTube: suspend (String) -> TrailerPlaybackSource? = TrailerPlaybackResolver::resolveFromYouTubeUrl,
): TrailerPlaybackSource? {
    val preferred = selectHeroTrailer(trailers, youTubePlaybackEnabled) ?: return null
    resolveHeroTrailerPlayback(preferred, youTubePlaybackEnabled, resolveYouTube)?.let { return it }

    // Do not retry YouTube or fetch more metadata. The existing direct-only selector
    // enforces the same URL validation and ranking, regardless of build policy.
    val direct = selectHeroTrailer(trailers, youTubePlaybackEnabled = false) ?: return null
    return resolveHeroTrailerPlayback(direct, youTubePlaybackEnabled = false, resolveYouTube = resolveYouTube)
}

internal fun MetaTrailer.youtubePlaybackUrl(): String =
    key.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        ?: "https://www.youtube.com/watch?v=$key"

private fun MetaTrailer.isPlayableYouTubeTrailerCandidate(): Boolean =
    url == null && key.isNotBlank() && site.equals("YouTube", ignoreCase = true)

private fun MetaTrailer.heroTrailerPriority(): Int {
    val isSeriesTrailer = seasonNumber != null
    val isTrailerType = type.equals("Trailer", ignoreCase = true)
    return when {
        !isSeriesTrailer && isTrailerType && official -> 70
        !isSeriesTrailer && isTrailerType -> 60
        !isSeriesTrailer && official -> 50
        !isSeriesTrailer -> 40
        isTrailerType && official -> 30
        isTrailerType -> 20
        official -> 10
        else -> 0
    }
}
