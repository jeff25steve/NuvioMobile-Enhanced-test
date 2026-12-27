package com.nuvio.app.features.details

/**
 * Keeps voice-search artwork visible until the detail page's own artwork has been revealed.
 * The caller animates this inverse alpha so the placeholder and destination artwork crossfade.
 */
internal fun detailInitialArtworkAlpha(
    initialArtworkUrl: String?,
    primaryArtworkReveal: Float,
    primaryArtworkLoaded: Boolean = true,
): Float = when {
    initialArtworkUrl.isNullOrBlank() -> 0f
    !primaryArtworkLoaded -> 1f
    else -> 1f - primaryArtworkReveal.coerceIn(0f, 1f)
}

/**
 * Prevents an image request from an old detail route (or an already replaced URL) from
 * advancing the current route's fallback chain.
 */
internal fun shouldAdvanceDetailArtworkFallback(
    isCurrentRequest: Boolean,
    activeArtworkUrl: String?,
    failedArtworkUrl: String?,
): Boolean {
    if (!isCurrentRequest) return false
    val active = activeArtworkUrl?.trim()?.takeIf(String::isNotEmpty) ?: return false
    val failed = failedArtworkUrl?.trim()?.takeIf(String::isNotEmpty) ?: return false
    return active == failed
}

/**
 * Returns the next distinct, non-blank artwork URL after a failed image request.
 * Candidates retain source order so the selected poster remains preferred over alternates.
 */
internal fun nextDetailArtworkFallback(
    artworkUrls: List<String>,
    failedArtworkUrl: String?,
): String? {
    val candidates = artworkUrls
        .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
        .distinct()
    val failed = failedArtworkUrl?.trim()?.takeIf(String::isNotEmpty)
    val nextIndex = if (failed == null) 0 else candidates.indexOf(failed) + 1
    return candidates.getOrNull(nextIndex)
}

/** Only request a second destination when there is no handoff layer left to show. */
internal fun detailHeroSource(
    background: String?,
    poster: String?,
    initialArtwork: String?,
    backdropFailed: Boolean,
): String? {
    val wide = background?.trim()?.takeIf(String::isNotEmpty)
    if (wide != null && !backdropFailed) return wide
    if (backdropFailed && !initialArtwork.isNullOrBlank()) return null
    return poster?.trim()?.takeIf { it.isNotEmpty() && it != wide }
}
