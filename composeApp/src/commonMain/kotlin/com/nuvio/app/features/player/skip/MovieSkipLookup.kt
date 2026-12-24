package com.nuvio.app.features.player.skip

import kotlinx.coroutines.withTimeoutOrNull

internal suspend fun SkipLookupCache<SkipInterval>.loadMovieSkipIntervals(
    imdbId: String,
    timeoutMs: Long,
    fetch: suspend (String) -> IntroDbSegmentsResponse?,
): List<SkipInterval> {
    val cacheKey = "movie:$imdbId"
    this[cacheKey]?.let { return it }
    // A provider miss or local timeout is transient. Reuse the cache's short negative TTL;
    // cancellation from the playback caller still propagates without caching a result.
    val data = withTimeoutOrNull(timeoutMs) { fetch(imdbId) }
    return data?.movieSkipIntervals().orEmpty().also { this[cacheKey] = it }
}
