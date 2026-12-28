package com.nuvio.app.features.details

private val unsafeWebsiteEscape = Regex("%(?:0[0-9a-f]|1[0-9a-f]|7f|5c)", RegexOption.IGNORE_CASE)

/**
 * Explicit user action only. Keep an untrusted provider URL within the same
 * unambiguous HTTPS authority in Ktor and an external browser. Never rewrite HTTP.
 */
internal fun detailOfficialWebsiteUrl(raw: String?): String? {
    val input = raw?.takeIf { value ->
        value.none { char ->
            char == '\\' || char.code in 0..31 || char.code in 127..159 ||
                char.code in 0x202a..0x202e || char.code in 0x2066..0x2069 ||
                char.code in 0x200e..0x200f || char.code == 0x061c
        }
    }?.trim()?.takeIf { it.length in 1..512 } ?: return null
    val url = normalizeHttpUrl(input) ?: return null
    if (!url.startsWith("https://", ignoreCase = true) || '?' in url || '#' in url ||
        unsafeWebsiteEscape.containsMatchIn(url)
    ) return null
    val authority = url.substring(8).substringBefore('/')
    if (authority.isEmpty() || authority.any { char ->
            char !in 'a'..'z' && char !in 'A'..'Z' && char !in '0'..'9' && char !in ".-:[]"
        }
    ) return null
    return url
}

