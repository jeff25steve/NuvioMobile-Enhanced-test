package com.nuvio.app.features.debrid

/**
 * Opaque in-process identity of the effective enabled resolver credential.
 * Keys are compared exactly under the existing settings lock, never retained
 * in this token, fingerprinted into a cache key, serialized or logged.
 */
internal fun nextResolverCredentialToken(
    previous: Any?,
    previousProviderId: String?,
    previousApiKey: String?,
    providerId: String?,
    apiKey: String?,
): Any? {
    if (providerId == null || apiKey.isNullOrBlank()) return null
    if (previous != null && previousProviderId == providerId && previousApiKey == apiKey) {
        return previous
    }
    return Any()
}
