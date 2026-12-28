package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TMDB_RECOMMENDATIONS_PAGE_SIZE

/** Preserve the provenance of the existing recommendation list, never infer it from its size. */
internal fun MetaDetails.withFallbackRelatedSource(
    enabled: Boolean,
    tmdbPagingAvailable: Boolean,
    traktPagingAvailable: Boolean,
): MetaDetails {
    if (!enabled) {
        if (moreLikeThis.isEmpty() && moreLikeThisSource == null && !moreLikeThisHasMore) return this
        return copy(moreLikeThis = emptyList(), moreLikeThisSource = null, moreLikeThisHasMore = false)
    }
    val source = moreLikeThisSource.takeIf { moreLikeThis.isNotEmpty() }
    val hasMore = when (source) {
        MoreLikeThisSource.TMDB -> tmdbPagingAvailable && moreLikeThis.size >= TMDB_RECOMMENDATIONS_PAGE_SIZE
        MoreLikeThisSource.TRAKT -> traktPagingAvailable && moreLikeThisHasMore
        MoreLikeThisSource.SIMKL, null -> false
    }
    if (source == moreLikeThisSource && hasMore == moreLikeThisHasMore) return this
    return copy(moreLikeThisSource = source, moreLikeThisHasMore = hasMore)
}
