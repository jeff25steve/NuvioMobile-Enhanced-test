package com.nuvio.app.features.details

import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.parseUrl

/**
 * Parses untrusted addon URLs using Ktor's multiplatform URL parser.
 * Only explicit HTTP(S) URLs with a real host and no embedded credentials
 * are accepted for trailer media and thumbnails.
 */
private fun parseHttpUrl(raw: String?): Pair<String, Url>? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value.any { it.isWhitespace() }) return null

    // Ktor may recover a host from a triple-slash URL (https:///path); require an explicit,
    // non-empty authority before accepting the parsed URL.
    val authorityStart = value.indexOf("://") + 3
    if (authorityStart < 3) return null
    val authorityEnd = value.indexOfAny(charArrayOf('/', '?', '#'), startIndex = authorityStart)
        .let { if (it < 0) value.length else it }
    if (authorityStart >= authorityEnd) return null

    val parsed = parseUrl(value) ?: return null
    val protocol = parsed.protocolOrNull ?: return null
    if (protocol != URLProtocol.HTTP && protocol != URLProtocol.HTTPS) return null
    if (parsed.host.isBlank() || parsed.user != null || parsed.password != null) return null
    if (parsed.port !in 1..65_535) return null

    return value to parsed
}

internal fun normalizeHttpUrl(raw: String?): String? =
    parseHttpUrl(raw)?.first

internal fun normalizeDirectTrailerUrl(raw: String?): String? {
    val (value, parsed) = parseHttpUrl(raw) ?: return null
    val host = parsed.host
        .trimEnd('.')
        .lowercase()
        .removePrefix("www.")

    if (
        host == "youtube.com" || host.endsWith(".youtube.com") ||
        host == "youtu.be" || host == "youtube-nocookie.com" ||
        host.endsWith(".youtube-nocookie.com")
    ) return null

    return value
}

internal fun MetaTrailer.directUrlOrNull(): String? = normalizeDirectTrailerUrl(url)
internal fun MetaTrailer.thumbnailUrlOrNull(): String? = normalizeHttpUrl(thumbnail)
