package com.nuvio.app.features.search

/** Correlate one request with its existing process-local ownership generation. */
internal fun discoverRequestDiagnostic(
    generation: Int,
    server: Boolean,
    mediaType: String?,
    reset: Boolean,
    genreSelected: Boolean,
    skip: Int,
): String =
    "source=${discoverDiagnosticSource(server)} category=${discoverDiagnosticCategory(mediaType)} " +
        "generation=$generation reset=$reset genreSelected=$genreSelected skip=$skip"

/** Refresh decisions have no newly admitted generation, so describe only safe fields. */
internal fun discoverRefreshDiagnostic(
    server: Boolean?,
    mediaType: String?,
    genreSelected: Boolean,
    sourceCount: Int,
    itemCount: Int,
    nextSkip: Int?,
): String =
    "source=${discoverDiagnosticSource(server)} category=${discoverDiagnosticCategory(mediaType)} " +
        "genreSelected=$genreSelected sources=$sourceCount items=$itemCount nextSkip=$nextSkip"

private fun discoverDiagnosticSource(server: Boolean?): String = when (server) {
    true -> "server"
    false -> "addon"
    null -> "none"
}

// Add-on media types are provider-defined text, not necessarily public enum values.
private fun discoverDiagnosticCategory(type: String?): String = when (type?.trim()?.lowercase()) {
    null, "" -> "none"
    "movie", "film" -> "movie"
    "series", "tv", "show", "tvshow", "tv show" -> "series"
    "anime" -> "anime"
    else -> "other"
}

/** Transport exceptions may include the complete request URL, including its secret path/query. */
internal fun discoverFailureKind(error: Throwable): String =
    error::class.simpleName ?: "Throwable"
