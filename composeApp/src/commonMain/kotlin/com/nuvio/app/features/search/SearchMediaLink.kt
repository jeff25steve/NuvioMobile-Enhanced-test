package com.nuvio.app.features.search

import com.nuvio.app.features.home.MetaPreview

private const val MAX_MEDIA_LINK_LENGTH = 512
private val typedTmdbTitleLink = Regex(
    """(?i:https://(?:www\.)?themoviedb\.org)/(movie|tv)/([1-9][0-9]{0,9})(?:-([^/?#]{1,200}))?/?(?:\?language=[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8}){0,2})?""",
)
private val nuvioTypedMetaShare = Regex(
    """(?i:nuvio://meta)\?type=(movie|series)&id=((?:imdb(?::|%3[aA]))?tt[0-9]{7,12}|tmdb(?::|%3[aA])[1-9][0-9]{0,9})""",
)
private val canonicalImdbTitleId = Regex("""tt[0-9]{7,12}""")

// A URL-like paste is not a title query. Do not send rejected transport URLs,
// credentials or app/auth/install links to third-party catalogue searches.
private val explicitUriLookingInput = Regex(
    """(?:^|[^A-Za-z0-9+.-])(?:[A-Za-z][A-Za-z0-9+.-]{0,63}(?::|%3[aA])(?:/|%2[fF])(?:/|%2[fF])|(?i:https?|ftp|file|content|nuvio|stremio)(?::|%3[aA])(?:[^\s]|\s*/)|(?i:https?|ftp|file|content|nuvio|stremio)\s+:\s*/|//(?=[A-Za-z0-9\[])|(?i:www\.)[A-Za-z0-9]|(?i:mailto)(?::|%3[aA])[^\s]|(?i:magnet)(?::|%3[aA])(?:\?|%3[fF])|(?i:data)(?::|%3[aA])(?=[^\s,]{0,128}(?:,|%2[cC]))|(?i:tel)(?::|%3[aA])(?:[+0-9]|%2[bB])|(?i:intent|javascript)(?::|%3[aA])[^\s])""",
)

/** Only canonical public typed identity survives parsing, never the pasted URL. */
internal data class SearchMediaLink(val type: String, val id: String) {
    /** Another input or a retired action cannot open this old link. */
    fun openPreviewIfCurrent(query: String, title: String, isCurrent: () -> Boolean = { true }): MetaPreview? =
        if (parseSearchMediaLink(query) == this && isCurrent()) MetaPreview(id = id, type = type, name = title)
        else null
}

/**
 * Exact conservative recognition, not a general deep-link/URL dispatcher.
 * No arbitrary hosts, authorities, path prefixes, credentials, install/auth/
 * party actions, external navigation, network calls or inference of media type.
 */
internal fun parseSearchMediaLink(query: String): SearchMediaLink? {
    val input = query.trim()
    if (input.isEmpty() || input.length > MAX_MEDIA_LINK_LENGTH ||
        input.any { it.code < 0x20 || it.code in 0x7f..0x9f }
    ) return null
    val schemeEnd = input.indexOf("://")
    if (schemeEnd < 0) return null
    val authorityEnd = input.indexOfAny(charArrayOf('/', '?', '#'), startIndex = schemeEnd + 3)
        .let { if (it < 0) input.length else it }
    // Keep case-insensitive matching strictly ASCII in the scheme/authority,
    // even on platforms whose regex engine folds Unicode lookalikes.
    if ((0 until authorityEnd).any { input[it].code !in 0x21..0x7e }) return null

    typedTmdbTitleLink.matchEntire(input)?.let { match ->
        val slug = match.groupValues[3]
        if (slug.isNotEmpty() && !validPublicTitleSlug(slug)) return null
        val id = match.groupValues[2].toIntOrNull()?.takeIf { it > 0 } ?: return null
        return SearchMediaLink(if (match.groupValues[1] == "movie") "movie" else "series", "tmdb:$id")
    }

    val share = nuvioTypedMetaShare.matchEntire(input) ?: return null
    val type = share.groupValues[1]
    val rawId = share.groupValues[2].replace("%3A", ":", ignoreCase = true)
    val id = if (rawId.startsWith("tmdb:")) {
        val number = rawId.substringAfter(':').toIntOrNull()?.takeIf { it > 0 } ?: return null
        "tmdb:$number"
    } else {
        val imdb = rawId.removePrefix("imdb:")
        imdb.takeIf { canonicalImdbTitleId.matches(it) && it.drop(2).any { digit -> digit != '0' } }
            ?: return null
    }
    return SearchMediaLink(type, id)
}

/** An action target exists only when the caller can explicitly open it. */
internal fun searchMediaLinkForInput(query: String, canOpen: Boolean): SearchMediaLink? =
    if (canOpen) parseSearchMediaLink(query) else null

internal enum class SearchMediaLinkBlock { Unsupported, OpenUnavailable }

/** A single plan drives rendering, ordinary debounce, reconnect and history admission. */
internal class SearchInputPlan(
    val providerQuery: String?,
    val mediaLink: SearchMediaLink?,
    val linkBlock: SearchMediaLinkBlock?,
    val isBlank: Boolean,
) {
    override fun toString(): String = "SearchInputPlan"
}

internal fun planSearchInput(query: String, canOpen: Boolean): SearchInputPlan {
    val normalized = query.trim()
    val link = parseSearchMediaLink(normalized)
    val unsupported = link == null && looksLikeExplicitUri(normalized)
    val block = when {
        unsupported -> SearchMediaLinkBlock.Unsupported
        link != null && !canOpen -> SearchMediaLinkBlock.OpenUnavailable
        else -> null
    }
    return SearchInputPlan(
        providerQuery = normalized.takeIf { it.isNotBlank() && link == null && !unsupported },
        mediaLink = link?.takeIf { canOpen },
        linkBlock = block,
        isBlank = normalized.isBlank(),
    )
}

// Scheme-less copied provider URLs are recognizable only with a host-like
// authority and an explicit path/query/fragment, not a dot or question alone.
private const val HOST_URI_SUFFIX = """(?:(?:/|%2[fF])(?=\S)|(?:\?|%3[fF])(?=[^\s#]{1,128}(?:=|%3[dD]|&))|(?:#|%23)(?=\S))"""
private val explicitHostPath = Regex(
    """(?:^|[^A-Za-z0-9._-])(?:(?:[A-Za-z0-9-]{1,63}\.){1,8}[A-Za-z][A-Za-z0-9-]{1,62}|(?:[0-9]{1,3}\.){3}[0-9]{1,3}|\[[0-9A-Fa-f:]{2,45}\]|(?i:localhost))(?::[0-9]{1,5})?""" + HOST_URI_SUFFIX,
)
private val explicitSchemeLessCredential = Regex(
    """(?:^|[^A-Za-z0-9._-])[^\s:@/]{1,128}:[^\s@/]{1,128}@[A-Za-z0-9-]{1,63}(?::[0-9]{1,5})?""" + HOST_URI_SUFFIX,
)
private val explicitEncodedUriSeparator = Regex("""(?:%3[aA]|:)(?:%2[fF]|/)(?:%2[fF]|/)""")

private fun looksLikeExplicitUri(input: String): Boolean {
    fun matchesUriSyntax(value: String): Boolean = value.contains("://") ||
        explicitEncodedUriSeparator.containsMatchIn(value) || explicitUriLookingInput.containsMatchIn(value) ||
        explicitHostPath.containsMatchIn(value) || explicitSchemeLessCredential.containsMatchIn(value)
    if (matchesUriSyntax(input)) return true
    // A malformed explicit link can contain invisible controls around its
    // scheme or authority. Classify that paste locally instead of leaking it.
    fun Char.masksUri(): Boolean =
        code < 0x20 || code in 0x7f..0x9f || code == 0x061c ||
            code in 0x200b..0x200f || code in 0x202a..0x202e ||
            code in 0x2060..0x2069 || code == 0xfeff
    return input.any { it.masksUri() } &&
        matchesUriSyntax(input.filterNot { it.masksUri() })
}

/** Saved-state may retain ordinary title input, never a pasted transport or auth URL. */
internal fun saveableSearchText(query: String): String =
    if (query.isBlank() || planSearchInput(query, canOpen = true).providerQuery != null) query else ""

private fun validPublicTitleSlug(slug: String): Boolean {
    val decoded = buildString(slug.length) {
        var index = 0
        while (index < slug.length) {
            if (slug[index] != '%') {
                append(slug[index++])
                continue
            }
            // Strict UTF-8 percent runs permit translated title slugs, but no
            // malformed escapes, encoded path/query separators or credentials.
            val bytes = ByteArray((slug.length - index) / 3)
            var count = 0
            while (index < slug.length && slug[index] == '%') {
                if (index + 2 >= slug.length) return false
                val high = slug[index + 1].asciiHexValue() ?: return false
                val low = slug[index + 2].asciiHexValue() ?: return false
                bytes[count++] = (high * 16 + low).toByte()
                index += 3
            }
            val decodedRun = runCatching {
                bytes.decodeToString(endIndex = count, throwOnInvalidSequence = true)
            }.getOrNull() ?: return false
            append(decodedRun)
        }
    }
    return decoded.isNotBlank() && decoded.all { it.isLetterOrDigit() || it in "-._~" }
}

private fun Char.asciiHexValue(): Int? = when (this) {
    in '0'..'9' -> this - '0'
    in 'a'..'f' -> this - 'a' + 10
    in 'A'..'F' -> this - 'A' + 10
    else -> null
}
