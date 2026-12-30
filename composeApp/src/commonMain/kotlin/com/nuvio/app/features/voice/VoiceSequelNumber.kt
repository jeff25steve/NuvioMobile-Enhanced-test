package com.nuvio.app.features.voice

/** Exact orthographic number equivalence, not a generated title or guessed pronunciation. */
internal data class ExplicitVoiceSequelKey(val normalizedBase: String, val number: Int)
internal data class ExplicitVoiceSequelVariant(val normalizedTitle: String, val key: ExplicitVoiceSequelKey)

private val exactRomanSequelNumbers = mapOf(
    "II" to 2, "III" to 3, "IV" to 4, "V" to 5, "VI" to 6, "VII" to 7, "VIII" to 8, "IX" to 9,
)
private val exactSpokenSequelNumbers = mapOf(
    "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
    "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
)
private val genericSequelBases = setOf(
    "part", "chapter", "episode", "season", "movie", "film", "series", "volume", "vol",
    "number", "edition", "book", "the", "and", "for", "with", "from",
)

private fun rawSuffix(title: String): String? {
    if (title.length !in 3..160) return null
    val trimmed = title.trim()
    val boundary = trimmed.indexOfLast { it.isWhitespace() || it == ':' || it == '-' }
    if (boundary < 1 || boundary == trimmed.lastIndex) return null
    return trimmed.substring(boundary + 1)
}

private fun explicitNumber(token: String): Int? =
    token.singleOrNull()?.takeIf { it in '1'..'9' }?.digitToInt() ?: exactRomanSequelNumbers[token]

private fun sequelKey(normalized: String, number: Int): ExplicitVoiceSequelKey? {
    val boundary = normalized.lastIndexOf(' ')
    if (boundary < 1) return null
    val base = normalized.substring(0, boundary)
    // Require a genuine title base, not an isolated number or generic
    // "episode four". Never strip a release year or multi-digit title token.
    if (LocalTitleMatcher.orderedWords(base).none {
            it.length >= 3 && it.any(Char::isLetter) && it !in genericSequelBases
        }
    ) return null
    return ExplicitVoiceSequelKey(base, number)
}

/** The catalogue must contain an explicit digit or uppercase Roman suffix. */
internal fun explicitCatalogueSequelVariant(title: String): ExplicitVoiceSequelVariant? {
    // The usual title has no possible numeral suffix: reject it before any
    // normalization or allocation of a variant key.
    val tail = title.lastOrNull { !it.isWhitespace() } ?: return null
    if (tail !in '1'..'9' && tail !in "IVX") return null
    val raw = rawSuffix(title) ?: return null
    val number = explicitNumber(raw) ?: return null
    val normalized = LocalTitleMatcher.normalizeForSearch(title)
    val key = sequelKey(normalized, number) ?: return null
    return ExplicitVoiceSequelVariant(normalized, key)
}

/** Spoken English number words only; a Roman form requires explicit uppercase source text. */
internal fun explicitSpokenSequelKey(spoken: String, normalized: String): ExplicitVoiceSequelKey? {
    val raw = rawSuffix(spoken) ?: return null
    val number = explicitNumber(raw) ?: exactSpokenSequelNumbers[normalized.substringAfterLast(' ')]
        ?: return null
    return sequelKey(normalized, number)
}
