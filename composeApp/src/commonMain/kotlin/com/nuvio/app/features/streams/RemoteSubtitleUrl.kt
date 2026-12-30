package com.nuvio.app.features.streams

import com.nuvio.app.features.details.normalizeHttpUrl

private const val MAX_REMOTE_SUBTITLE_URL_BYTES = 16_384

/**
 * Remote stream, add-on, plug-in and server subtitle rows are not authority to
 * open local files or content providers. Keep this at their ingress boundaries,
 * not on StreamSubtitle itself: downloaded and user-selected local files are
 * created by a separate trusted application path.
 *
 * Validate without reconstructing the address: signed query spelling, order,
 * duplicate parameters and fragments must survive unchanged.
 */
internal fun remoteSubtitleUrl(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.length in 1..MAX_REMOTE_SUBTITLE_URL_BYTES } ?: return null
    if (value.any { it.isWhitespace() || it.code < 0x20 || it.code in 0x7f..0x9f || it == '\\' }) return null
    if (!value.startsWith("http://", ignoreCase = true) && !value.startsWith("https://", ignoreCase = true)) return null
    val authorityStart = value.indexOf("://") + 3
    val authorityEnd = value.indexOfAny(charArrayOf('/', '?', '#'), startIndex = authorityStart)
        .let { if (it < 0) value.length else it }
    if (authorityStart >= authorityEnd) return null
    // Ambiguous escaped authorities and userinfo are not part of this remote
    // transport contract, matching the existing untrusted HTTP URL policy.
    if (value.substring(authorityStart, authorityEnd).any { it == '%' || it == '@' }) return null
    fun Char.isHexDigit() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
    for (index in value.indices) {
        if (value[index] == '%' &&
            (index + 2 >= value.length || !value[index + 1].isHexDigit() || !value[index + 2].isHexDigit())
        ) return null
    }
    if (value.encodeToByteArray().size > MAX_REMOTE_SUBTITLE_URL_BYTES) return null
    return normalizeHttpUrl(value)
}

/** The receiver is an already-classified remote provider result, never local storage. */
internal fun List<StreamSubtitle>.remoteSubtitleRows(): List<StreamSubtitle> = mapNotNull { row ->
    val url = remoteSubtitleUrl(row.url) ?: return@mapNotNull null
    if (url == row.url) row else row.copy(url = url)
}
