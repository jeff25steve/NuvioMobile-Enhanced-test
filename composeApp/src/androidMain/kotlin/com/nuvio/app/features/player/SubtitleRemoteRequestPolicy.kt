package com.nuvio.app.features.player

import com.nuvio.app.features.streams.remoteSubtitleUrl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

/** Exact validated spelling plus the parser used for the real HTTP request; never log either. */
internal class RemoteSubtitleHttpAddress(
    val exactUrl: String,
    val parsedUrl: HttpUrl,
) {
    override fun toString(): String = "RemoteSubtitleHttpAddress"
}

/**
 * Use the shared remote-provider ingress contract first, then validate with the
 * actual transport parser. Keep the accepted original spelling for signed URLs.
 */
internal fun validatedRemoteSubtitleHttpAddress(raw: String): RemoteSubtitleHttpAddress? {
    val exact = remoteSubtitleUrl(raw) ?: return null
    val parsed = exact.toHttpUrlOrNull() ?: return null
    return RemoteSubtitleHttpAddress(exact, parsed)
}

// These fields belong to the transport, not remote subtitle metadata. Both the
// direct Media3 and whole-body text/file consumers share this exact policy.
private val RESERVED_SUBTITLE_PROVIDER_HEADERS = setOf(
    "range", "if-range", "icy-metadata", "host", "connection", "accept-encoding",
    "content-length", "transfer-encoding", "proxy-authorization", "proxy-connection",
    "te", "trailer", "upgrade",
)

private fun validSubtitleProviderHeaderName(name: String): Boolean =
    name.isNotEmpty() && name.all {
        it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '$' || it in "!#%&'*+-.^`_|~"
    }

internal fun validSubtitleTransportHeaderValue(value: String): Boolean =
    value.isNotEmpty() && value.all { it == '\t' || it in ' '..'~' }

/** No inherited stream defaults; invalid or reserved metadata headers never reach transport. */
internal fun sanitizeSubtitleProviderHeaders(headers: Map<String, String>): Map<String, String> =
    headers.filter { (name, value) ->
        validSubtitleProviderHeaderName(name) && validSubtitleTransportHeaderValue(value) &&
            name.lowercase(Locale.ROOT) !in RESERVED_SUBTITLE_PROVIDER_HEADERS
    }
