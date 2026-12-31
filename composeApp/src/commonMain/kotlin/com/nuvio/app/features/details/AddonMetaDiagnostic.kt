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

internal enum class LightweightMetaFailure(val label: String) {
    Request("request"),
    Parse("parse"),
}

internal fun lightweightMetaFailureDiagnostic(stage: LightweightMetaFailure, type: String, error: Throwable): String =
    "Lightweight meta ${stage.label} failed type=${addonMetaDiagnosticType(type)} category=${addonMetaDiagnosticError(error)}"

internal fun lightweightMetaMismatchDiagnostic(requestedType: String, receivedType: String): String =
    "Rejected mismatched lightweight meta requested=${addonMetaDiagnosticType(requestedType)} received=${addonMetaDiagnosticType(receivedType)}"

internal fun lightweightMetaThrottleDiagnostic(status: Int, delayMs: Long): String =
    "Background lookups paused status=$status for ${delayMs / 1000}s"

internal enum class ProfileMetadataHydrationFailure(val label: String) {
    Poster("profile metadata"),
    TitleFacts("profile title facts"),
}

internal fun profileMetadataHydrationDiagnostic(stage: ProfileMetadataHydrationFailure, error: Throwable): String =
    "Failed to hydrate ${stage.label} category=${addonMetaDiagnosticError(error)}"
