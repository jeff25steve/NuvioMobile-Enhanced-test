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
