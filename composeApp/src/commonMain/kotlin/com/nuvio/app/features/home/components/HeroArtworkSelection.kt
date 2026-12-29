package com.nuvio.app.features.home.components

import com.nuvio.app.features.home.HomeHeroArtworkSource

/**
 * Select one existing provider artwork URL in the established precedence.
 * Empty/whitespace metadata is absence, but never trim or rewrite a
 * nonblank provider URL (including signed query strings). The rendering,
 * active-artwork and adjacent-prefetch paths use the same selection.
 */
internal fun selectHomeHeroArtworkUrl(
    posterUrl: String?,
    backdropUrl: String?,
    source: HomeHeroArtworkSource,
): String? {
    val poster = posterUrl?.takeIf { it.isNotBlank() }
    val backdrop = backdropUrl?.takeIf { it.isNotBlank() }
    return when (source) {
        HomeHeroArtworkSource.POSTER -> poster ?: backdrop
        HomeHeroArtworkSource.BACKDROP -> backdrop ?: poster
    }
}
