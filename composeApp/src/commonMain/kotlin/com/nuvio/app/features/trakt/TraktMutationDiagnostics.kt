package com.nuvio.app.features.trakt

/** These values are safe diagnostic labels, never request/response data. */
internal fun traktDiagnosticAction(action: String): String = when (action) {
    "start", "pause", "stop" -> action
    else -> "unknown"
}

internal fun traktDiagnosticStatus(status: Int): String =
    status.takeIf { it in 100..599 }?.toString() ?: "unknown"

internal fun traktDiagnosticFailureType(error: Throwable): String =
    error::class.simpleName?.takeIf { name ->
        name.length in 1..80 && name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' }
    } ?: "Throwable"
