package com.nuvio.app.features.search

import com.nuvio.app.features.profiles.ProfilePinCrypto

/** Correlate requests without recording provider-defined text, URLs, or credential-bearing paths. */
internal fun discoverRequestDiagnostic(
    catalogKey: String,
    server: Boolean,
    reset: Boolean,
    genreSelected: Boolean,
    skip: Int,
): String =
    "source=${if (server) "server" else "addon"} catalog=${ProfilePinCrypto.sha256Hex(catalogKey)} " +
        "reset=$reset genreSelected=$genreSelected skip=$skip"

/** Transport exceptions may include the complete request URL, including its secret path/query. */
internal fun discoverFailureKind(error: Throwable): String =
    error::class.simpleName ?: "Throwable"
