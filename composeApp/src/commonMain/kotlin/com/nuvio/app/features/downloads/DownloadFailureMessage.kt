package com.nuvio.app.features.downloads

/** Closed, non-sensitive vocabulary. Never persist or display arbitrary exception text. */
internal enum class DownloadFailureKind(val message: String) {
    Generic("Download failed"),
    InvalidRequest("Invalid download request"),
    Connection("Download connection failed"),
    Timeout("Download timed out"),
    SecureConnection("Secure download connection failed"),
    Storage("Download storage unavailable"),
    InvalidRange("Server returned an invalid download range"),
    UnsupportedFormat("Unsupported stream format for downloads"),
    Interrupted("Download interrupted"),
    Incomplete("Download ended before all bytes were received"),
    EmptyResponse("Download response is empty"),
    Finalize("Could not finalize the downloaded file"),
    MissingSource("Download source unavailable. Resume to retry."),
}

private const val DOWNLOAD_HTTP_FAILURE_PREFIX = "Download failed: HTTP "

internal fun safeDownloadHttpFailure(statusCode: Int): String? =
    statusCode.takeIf { it in 100..599 }?.let { "$DOWNLOAD_HTTP_FAILURE_PREFIX$it" }

/**
 * Accept only exact locally defined reasons or a canonical bounded numeric HTTP
 * status. Unknown/legacy raw transport text falls back to the existing localized
 * generic UI label. No substring matching or partial redaction.
 */
internal fun safeDownloadFailureMessage(message: String?): String? {
    if (message == null || message.length > 128) return null
    DownloadFailureKind.entries.firstOrNull { it.message == message }?.let { return it.message }
    if (message.startsWith(DOWNLOAD_HTTP_FAILURE_PREFIX)) {
        val suffix = message.substring(DOWNLOAD_HTTP_FAILURE_PREFIX.length)
        if (suffix.length == 3 && suffix.all { it in '0'..'9' }) {
            return safeDownloadHttpFailure(suffix.toInt())
        }
        return null
    }
    // Existing local fixed range errors are safe to recognize, never their causes.
    return when (message) {
        "Server returned partial content without a requested byte range",
        "Server response length does not match Content-Range",
        "A resumed download has no strong saved ETag",
        "The server returned a different representation after a download restart",
        "Could not discard the old partial download after its representation changed",
        "Could not discard the old partial before replacing the download",
        "Invalid partial response and its downloaded bytes could not be rolled back" ->
            DownloadFailureKind.InvalidRange.message
        else -> null
    }
}

/** The platform callback contract is non-null; unknown text becomes a fixed generic reason. */
internal fun downloadFailureForCallback(message: String?): String =
    safeDownloadFailureMessage(message) ?: DownloadFailureKind.Generic.message
