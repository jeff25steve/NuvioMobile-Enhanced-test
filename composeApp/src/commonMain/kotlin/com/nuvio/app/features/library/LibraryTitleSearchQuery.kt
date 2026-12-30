package com.nuvio.app.features.library

import com.nuvio.app.features.voice.LocalTitleMatcher

private const val MAX_FOLDED_LIBRARY_QUERY = 256
private const val MAX_FOLDED_LIBRARY_TITLE = 512
private val trailingLibraryYear = Regex("""(?:\s*\(\s*(\d{4})\s*\)|\s+(\d{4}))$""")

/**
 * Literal matching is always authoritative and never bounded away. The optional
 * folded fallback uses the same conservative local title normalization as voice
 * search; it does not guess aliases, perform network I/O or change title order.
 */
private class LibraryTitleNeedle(val literal: String) {
    private val folded = literal.takeIf { it.isNotBlank() && it.length <= MAX_FOLDED_LIBRARY_QUERY }
        ?.let(LocalTitleMatcher::normalize)?.takeIf(String::isNotEmpty)
    private val foldedDiffers = folded != null && !folded.equals(literal, ignoreCase = true)
    private val foldedHasSpaces = folded?.contains(' ') == true

    fun matches(title: String): Boolean {
        if (literal.isEmpty() || title.contains(literal, ignoreCase = true)) return true
        val normalized = folded ?: return false
        if (foldedDiffers && title.contains(normalized, ignoreCase = true)) return true
        // Ordinary ASCII titles with single spaces cannot change except case,
        // which the literal path already handled. Avoid allocating normalized
        // copies of every unrelated title on each keystroke.
        if (title.length > MAX_FOLDED_LIBRARY_TITLE || !title.mayNeedSearchFolding(foldedHasSpaces)) return false
        return LocalTitleMatcher.normalize(title).contains(normalized)
    }
}

private fun String.mayNeedSearchFolding(queryHasSpaces: Boolean): Boolean {
    var previousSpace = false
    for (character in this) {
        if (character.code > 0x7f) return true
        // For one ASCII token, replacing ASCII punctuation with spaces can
        // never create a new contiguous match. The literal path suffices.
        if (!queryHasSpaces) continue
        if (character == ' ') {
            if (previousSpace) return true
            previousSpace = true
        } else {
            if (character !in 'a'..'z' && character !in 'A'..'Z' && character !in '0'..'9') return true
            previousSpace = false
        }
    }
    return false
}

internal class LibraryTitleSearchQuery(query: String) {
    private val literal = query.trim()
    private val full = LibraryTitleNeedle(literal)
    private val yearQualifier: Pair<LibraryTitleNeedle, Int>? =
        if (literal.length > MAX_FOLDED_LIBRARY_QUERY) null else trailingLibraryYear.find(literal)?.let { match ->
            val year = (match.groupValues[1].ifBlank { match.groupValues[2] }).toIntOrNull()
                ?.takeIf { it in 1888..2199 } ?: return@let null
            val title = literal.substring(0, match.range.first).trim()
                .takeIf { it.isNotBlank() && LocalTitleMatcher.normalize(it).isNotBlank() } ?: return@let null
            LibraryTitleNeedle(title) to year
        }

    val isEmpty: Boolean get() = literal.isEmpty()
    val hasYearQualifier: Boolean get() = yearQualifier != null

    fun titleMatches(name: String): Boolean = full.matches(name)

    fun qualifiedYearMatches(name: String, releaseYear: () -> Int?): Boolean {
        val (title, year) = yearQualifier ?: return false
        return title.matches(name) && releaseYear() == year
    }

    /**
     * Prefer all literal/folded title-text matches. Interpret a trailing year
     * only if the eligible projection contains no title-text match. Keep the
     * original item/entry instances and source order in either result.
     */
    fun <T> filter(
        entries: Iterable<T>,
        item: (T) -> LibraryItem,
        releaseYear: (LibraryItem) -> Int?,
        eligible: (T) -> Boolean = { true },
    ): List<T> {
        val primary = mutableListOf<T>()
        var fallback = if (hasYearQualifier) mutableListOf<T>() else null
        for (entry in entries) {
            val value = item(entry)
            if (titleMatches(value.name)) {
                if (!eligible(entry)) continue
                primary.add(entry)
                fallback = null
            } else if (fallback != null && qualifiedYearMatches(value.name) { releaseYear(value) } &&
                eligible(entry)
            ) {
                fallback.add(entry)
            }
        }
        return if (primary.isNotEmpty()) primary else fallback.orEmpty()
    }
}
