package com.nuvio.app.features.addons

import com.nuvio.app.core.build.AppVersionConfig

/**
 * Identifies Nuvio to third-party add-ons without overriding a caller's explicit User-Agent.
 * The version is deliberately app-level only; no device identifier or fingerprint is sent.
 */
internal object NuvioClientIdentity {
    val userAgent: String
        get() = "Nuvio/${AppVersionConfig.VERSION_NAME.ifBlank { "dev" }}"

    fun withDefaultUserAgent(headers: Map<String, String>): Map<String, String> =
        if (headers.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
            headers
        } else {
            headers + ("User-Agent" to userAgent)
        }
}
