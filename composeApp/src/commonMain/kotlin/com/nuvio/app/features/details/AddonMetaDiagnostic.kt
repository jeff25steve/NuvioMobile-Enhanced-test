package com.nuvio.app.features.details

/** Add-on URL paths, IDs, manifest names, payloads and throwable messages can contain
 * credentials or viewing data. Diagnostics receive only bounded categories.
 */
internal fun addonMetaDiagnosticType(type: String): String = when (type.trim().lowercase()) {
    "movie" -> "movie"
    "series", "tv", "show", "tvshow" -> "series"
    "anime" -> "anime"
    else -> "other"
}

internal fun addonMetaDiagnosticError(error: Throwable): String =
    error::class.simpleName ?: "Unknown"
