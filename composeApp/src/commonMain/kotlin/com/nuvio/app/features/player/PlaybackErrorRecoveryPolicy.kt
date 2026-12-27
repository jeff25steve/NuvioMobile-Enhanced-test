package com.nuvio.app.features.player

private val playbackErrorCodePattern = Regex("""\[(ERROR_CODE_[A-Z0-9_]+)]\s*$""")
private val playbackHttpStatusPattern = Regex("""\bHTTP\s+(\d{3})\b""", RegexOption.IGNORE_CASE)

private fun playbackErrorCode(message: String?): String? =
    message?.let { playbackErrorCodePattern.find(it.trim())?.groupValues?.get(1) }

private fun playbackHttpStatus(message: String?): Int? =
    message?.let { playbackHttpStatusPattern.find(it)?.groupValues?.get(1)?.toIntOrNull() }

/** Refresh a signed URL only when the server actually rejected or expired it. */
internal fun shouldRefreshCredentialedPlaybackSource(message: String?): Boolean {
    val status = playbackHttpStatus(message)
    if (status != null) return status == 401 || status == 403 || status == 410
    // Libmpv does not expose Media3 error codes or a status for many transport failures.
    return playbackErrorCode(message) == null
}

/** Local server URLs can be retried for source/transport errors, but not player runtime crashes. */
internal fun shouldRetryServerSourceAfterPlaybackError(message: String?): Boolean {
    val code = playbackErrorCode(message) ?: return true
    return code.startsWith("ERROR_CODE_IO_") || code.startsWith("ERROR_CODE_PARSING_")
}

/** Only source/decoder failures justify quietly moving to another automatically selected stream. */
internal fun shouldTryNextSourceAfterPlaybackError(message: String?): Boolean {
    val code = playbackErrorCode(message) ?: return true
    return code.startsWith("ERROR_CODE_IO_") ||
        code.startsWith("ERROR_CODE_PARSING_") ||
        code.startsWith("ERROR_CODE_DECODER_") ||
        code.startsWith("ERROR_CODE_DECODING_") ||
        code.startsWith("ERROR_CODE_AUDIO_TRACK_") ||
        code == "ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED"
}

/** Do not hide unknown runtime failures by changing playback engines. */
internal fun shouldFailoverPlaybackEngine(message: String?): Boolean {
    // libmpv reports a normalized HTTP failure without a Media3 error-code suffix.
    // Switching decoders cannot repair an explicitly rejected HTTP request.
    val code = playbackErrorCode(message) ?: return playbackHttpStatus(message) !in 400..599
    return code.startsWith("ERROR_CODE_DECODER_") ||
        code.startsWith("ERROR_CODE_DECODING_") ||
        code.startsWith("ERROR_CODE_AUDIO_TRACK_") ||
        code == "ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED" ||
        code.startsWith("ERROR_CODE_PARSING_")
}

internal fun shouldDeferSourceFallbackToEngineFailover(
    autoSwitchEnabled: Boolean,
    isIos: Boolean,
    message: String?,
): Boolean =
    !isIos && autoSwitchEnabled && shouldFailoverPlaybackEngine(message)

/** Keep valid URLs in the reuse cache when the player itself fails. */
internal fun shouldRemoveFailedPlaybackSourceFromCache(message: String?): Boolean {
    // Treat a reported status identically for Media3 and libmpv. A rate limit
    // or server failure does not establish that the saved link is stale.
    return when (playbackHttpStatus(message)) {
        401, 403, 404, 410 -> true
        in 400..599 -> false
        else -> {
            val code = playbackErrorCode(message)
            code == null || code == "ERROR_CODE_IO_FILE_NOT_FOUND"
        }
    }
}
