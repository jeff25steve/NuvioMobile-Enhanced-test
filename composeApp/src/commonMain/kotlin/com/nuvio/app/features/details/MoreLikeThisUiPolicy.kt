package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview

internal fun shouldShowRelatedRail(
    source: MoreLikeThisSource?,
    hasItems: Boolean,
    addonAllowedAndCurrent: Boolean,
): Boolean = hasItems && (source != MoreLikeThisSource.ADDON || addonAllowedAndCurrent)

internal fun shouldOfferRelatedViewAll(source: MoreLikeThisSource?, hasMore: Boolean): Boolean =
    hasMore && source != null && source != MoreLikeThisSource.ADDON

/** The actual displayed card, not a same-ID copy from a stale rail, may open its exact pinned route. */
internal fun canOpenExactAddonRelatedCard(
    items: List<MetaPreview>,
    clicked: MetaPreview,
    stillCurrent: () -> Boolean,
): Boolean = items.any { it === clicked } && stillCurrent()
