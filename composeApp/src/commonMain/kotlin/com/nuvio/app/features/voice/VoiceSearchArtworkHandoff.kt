package com.nuvio.app.features.voice

/**
 * Prefer the exact poster currently displayed in the chooser, but only when it belongs to
 * the candidate's declared artwork set. This lets a successfully loaded fallback poster
 * continue into the detail loading surface without trusting an arbitrary URL.
 */
internal fun voiceSearchHandoffArtworkUrl(
    primaryArtworkUrl: String?,
    fallbackArtworkUrls: List<String>,
    displayedArtworkUrl: String?,
): String? {
    val availableUrls = (listOfNotNull(primaryArtworkUrl) + fallbackArtworkUrls)
        .map(String::trim)
        .filter(String::isNotBlank)
        .distinct()
    return displayedArtworkUrl?.trim()?.takeIf { it in availableUrls }
        ?: availableUrls.firstOrNull()
}
