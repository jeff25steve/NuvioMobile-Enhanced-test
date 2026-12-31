package com.nuvio.app.features.settings

import com.nuvio.app.core.logging.InAppLogEntry

internal const val DEBUG_LOG_VISIBLE_LIMIT = 500
private const val DEBUG_LOG_KEYWORD_LIMIT = 128

/** Keep only bounded, single-line transient input; never save or log the keyword. */
internal fun boundedDebugLogKeyword(input: String): String {
    val prefix = input.take(DEBUG_LOG_KEYWORD_LIMIT)
    val complete = if (prefix.lastOrNull()?.isHighSurrogate() == true) prefix.dropLast(1) else prefix
    return complete.filterNot { it.code < 0x20 || it.code in 0x7f..0x9f }
}

/** Search only the already-visible window after the existing category/level filters. */
internal fun visibleDebugLogMatches(entries: List<InAppLogEntry>, keyword: String): List<InAppLogEntry> {
    val window = entries.takeLast(DEBUG_LOG_VISIBLE_LIMIT)
    val query = boundedDebugLogKeyword(keyword).trim()
    if (query.isEmpty()) return window
    // The usual short keyword uses the platform implementation. For a longer
    // near-match in repetitive logs, don't rescan its prefix for every character.
    if (query.length < 8 || query.any(Char::isDebugLogSurrogate)) {
        return window.filter { it.line.contains(query, ignoreCase = true) }
    }
    val matcher = DebugLogKeywordMatcher(query)
    return window.filter { matcher.contains(it.line) }
}

private fun Char.isDebugLogSurrogate(): Boolean = code in 0xD800..0xDFFF

// Kotlin's character ignore-case equality uses upper-case then lower-case equivalence.
private fun Char.debugLogFold(): Char = uppercaseChar().lowercaseChar()

/** Bounded prefix table: O(line length + query length) with no folded copies of log lines. */
private class DebugLogKeywordMatcher(private val query: String) {
    private val needle = CharArray(query.length) { query[it].debugLogFold() }
    private val prefix = IntArray(needle.size).also { table ->
        var matched = 0
        for (index in 1 until needle.size) {
            while (matched > 0 && needle[index] != needle[matched]) matched = table[matched - 1]
            if (needle[index] == needle[matched]) matched++
            table[index] = matched
        }
    }

    fun contains(line: String): Boolean {
        if (line.length < needle.size) return false
        // Preserve the actual platform's supplementary-code-point matching behavior.
        if (line.any(Char::isDebugLogSurrogate)) return line.contains(query, ignoreCase = true)
        var matched = 0
        for (char in line) {
            val folded = char.debugLogFold()
            while (matched > 0 && folded != needle[matched]) matched = prefix[matched - 1]
            if (folded == needle[matched]) {
                if (++matched == needle.size) return true
            }
        }
        return false
    }
}

/** An explicit Copy may retain its visible lines across an append, never across clear/eviction/replacement. */
internal fun debugLogCopyEntriesStillRetained(
    displayed: List<InAppLogEntry>,
    retained: List<InAppLogEntry>,
): Boolean {
    if (displayed.isEmpty()) return false
    var index = 0
    for (entry in retained) {
        if (entry === displayed[index]) {
            if (++index == displayed.size) return true
        }
    }
    return false
}
