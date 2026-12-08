package com.nuvio.app.features.plugins

/**
 * Preserve the media type a scraper explicitly declares when the TMDB bridge normalizes
 * episodic aliases (series/show/other) to tv for lookup and scraper selection.
 */
internal fun jsPluginMediaType(
    mediaType: String,
    supportedTypes: List<String>,
    season: Int?,
    episode: Int?,
): String {
    val normalized = normalizePluginType(mediaType)
    if (season == null || episode == null) return normalized

    val declared = supportedTypes.mapTo(HashSet()) { it.lowercase() }
    val requested = mediaType.lowercase()
    return when {
        requested in declared -> requested
        normalized in declared -> normalized
        normalized == "tv" && "series" in declared -> "series"
        normalized == "tv" && "show" in declared -> "show"
        normalized == "tv" && "other" in declared -> "other"
        else -> normalized
    }
}
