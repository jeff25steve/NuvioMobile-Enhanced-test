package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TMDB_RECOMMENDATIONS_PAGE_SIZE

/** Preserve the provenance of the existing recommendation list, never infer it from its size. */
internal fun MetaDetails.withFallbackRelatedSource(
    enabled: Boolean,
    tmdbPagingAvailable: Boolean,
    traktPagingAvailable: Boolean,
): MetaDetails {
    if (!enabled) {
        if (moreLikeThis.isEmpty() && moreLikeThisSource == null && !moreLikeThisHasMore && addonRelatedSeed == null) return this
        return copy(moreLikeThis = emptyList(), moreLikeThisSource = null, moreLikeThisHasMore = false, addonRelatedSeed = null)
    }
    val source = moreLikeThisSource.takeIf { moreLikeThis.isNotEmpty() }
    val hasMore = when (source) {
        MoreLikeThisSource.TMDB -> tmdbPagingAvailable && moreLikeThis.size >= TMDB_RECOMMENDATIONS_PAGE_SIZE
        MoreLikeThisSource.TRAKT -> traktPagingAvailable && moreLikeThisHasMore
        MoreLikeThisSource.SIMKL, MoreLikeThisSource.ADDON, null -> false
    }
    val seed = addonRelatedSeed.takeIf { source == MoreLikeThisSource.ADDON }
    if (source == moreLikeThisSource && hasMore == moreLikeThisHasMore && seed == addonRelatedSeed) return this
    return copy(moreLikeThisSource = source, moreLikeThisHasMore = hasMore, addonRelatedSeed = seed)
}

/** A retired installed-provider result must not be relabeled as local or preferred metadata. */
internal fun MetaDetails.withAddonRelatedPermission(allowed: Boolean): MetaDetails =
    if (moreLikeThisSource != MoreLikeThisSource.ADDON || allowed) this else copy(
        moreLikeThis = emptyList(), moreLikeThisSource = null, moreLikeThisHasMore = false, addonRelatedSeed = null,
    )

