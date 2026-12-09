package com.nuvio.app.features.details

internal fun normalizeHttpUrl(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value.any { it.isWhitespace() }) return null
    val schemeSeparator = value.indexOf("://")
    if (schemeSeparator <= 0) return null
    val scheme = value.substring(0, schemeSeparator)
    if (!scheme.equals("http", true) && !scheme.equals("https", true)) return null
    val authority = value.substring(schemeSeparator + 3).substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isBlank()) return null
    return value
}

internal fun normalizeDirectTrailerUrl(raw: String?): String? {
    val value = normalizeHttpUrl(raw) ?: return null
    val authority = value.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    val host = authority.substringAfterLast('@').substringBefore(':').removePrefix("www.").lowercase()
    if (
        host == "youtube.com" || host.endsWith(".youtube.com") ||
        host == "youtu.be" || host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com")
    ) return null
    return value
}

internal fun MetaTrailer.directUrlOrNull(): String? = normalizeDirectTrailerUrl(url)
internal fun MetaTrailer.thumbnailUrlOrNull(): String? = normalizeHttpUrl(thumbnail)
