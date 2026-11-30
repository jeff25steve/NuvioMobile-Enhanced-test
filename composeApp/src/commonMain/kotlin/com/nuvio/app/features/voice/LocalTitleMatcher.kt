package com.nuvio.app.features.voice

import kotlin.math.abs

internal data class LocalTitleCandidate(
    val id: String,
    val type: String,
    val title: String,
    val artworkUrl: String? = null,
) {
    val normalizedMediaType: String = LocalTitleMatcher.normalizeMediaType(type)
    val normalizedTitle: String = LocalTitleMatcher.normalize(title)
    val normalizedWords: Set<String> = LocalTitleMatcher.words(normalizedTitle)
}

internal data class ScoredLocalTitleCandidate(
    val candidate: LocalTitleCandidate,
    val score: Int,
)

internal sealed interface LocalTitleMatch {
    data class Found(val candidate: LocalTitleCandidate, val score: Int) : LocalTitleMatch
    data class Ambiguous(val candidates: List<ScoredLocalTitleCandidate>) : LocalTitleMatch
    data object NoMatch : LocalTitleMatch
}

/**
 * Deterministic title matching only. No model, embedding, web search or remote metadata lookup.
 */
internal object LocalTitleMatcher {
    private val punctuationRegex = Regex("[^\\p{L}\\p{N}]+")
    private val whitespaceRegex = Regex("\\s+")
    fun match(
        spokenTitle: String,
        candidates: List<LocalTitleCandidate>,
        includeMovies: Boolean,
        includeTvShows: Boolean,
    ): LocalTitleMatch {
        val query = normalize(spokenTitle)
        if (query.length < 3 || (!includeMovies && !includeTvShows)) {
            return LocalTitleMatch.NoMatch
        }

        val queryWords = words(query)
        val scored = candidates.asSequence()
            .filter { candidate ->
                when (candidate.normalizedMediaType) {
                    "movie" -> includeMovies
                    "series" -> includeTvShows
                    else -> false
                }
            }
            .distinctBy { "${it.normalizedMediaType}:${it.id}" }
            .mapNotNull { candidate ->
                val title = candidate.normalizedTitle
                if (title.isBlank()) return@mapNotNull null
                score(query, queryWords, title, candidate.normalizedWords)?.let { candidate to it }
            }
            .sortedByDescending { it.second }
            .toList()

        val best = scored.firstOrNull() ?: return LocalTitleMatch.NoMatch
        val nearMatches = scored.takeWhile { best.second - it.second < 35 }
        if (nearMatches.size > 1) {
            return LocalTitleMatch.Ambiguous(
                nearMatches.map { (candidate, score) -> ScoredLocalTitleCandidate(candidate, score) },
            )
        }

        val secondScore = scored.getOrNull(1)?.second ?: Int.MIN_VALUE
        if (best.second < 820 || (secondScore != Int.MIN_VALUE && best.second - secondScore < 35)) {
            return LocalTitleMatch.NoMatch
        }
        return LocalTitleMatch.Found(best.first, best.second)
    }

    internal fun normalize(value: String): String = value
        .lowercase()
        .replace(punctuationRegex, " ")
        .trim()
        .replace(whitespaceRegex, " ")

    internal fun words(normalizedValue: String): Set<String> =
        if (normalizedValue.isBlank()) emptySet() else normalizedValue.split(' ').toSet()

    internal fun scoreTitle(spokenTitle: String, candidateTitle: String): Int? {
        val query = normalize(spokenTitle)
        val title = normalize(candidateTitle)
        if (query.length < 2 || title.isBlank()) return null
        return score(query, words(query), title, words(title))
    }

    private fun score(query: String, queryWords: Set<String>, title: String, titleWords: Set<String>): Int? {
        if (query == title) return 1_000

        if (queryWords == titleWords) return 975

        if (title.startsWith(query) && query.length >= 4) return 930
        if (query.startsWith(title) && title.length >= 5) return 900

        if (query.length < 5) return null
        val longest = maxOf(query.length, title.length)
        // A similarity threshold of 0.84 permits at most 16% edit distance.
        // Reject impossible candidates before allocating DP rows, then calculate only the
        // diagonal band that could still meet the threshold.
        val maximumDistance = longest * 16 / 100
        val distance = levenshteinWithinDistance(query, title, maximumDistance) ?: return null
        val similarity = (longest - distance).toDouble() / longest.toDouble()
        return (similarity * 1_000).toInt()
    }

    private fun levenshteinWithinDistance(
        left: String,
        right: String,
        maximumDistance: Int,
    ): Int? {
        if (abs(left.length - right.length) > maximumDistance) return null

        val outsideBand = maximumDistance + 1
        var previous = IntArray(right.length + 1) { minOf(it, outsideBand) }
        var current = IntArray(right.length + 1) { outsideBand }

        for (i in left.indices) {
            val row = i + 1
            val startColumn = maxOf(1, row - maximumDistance)
            val endColumn = minOf(right.length, row + maximumDistance)

            current[0] = if (row <= maximumDistance) row else outsideBand
            if (startColumn > 1) current[startColumn - 1] = outsideBand

            var rowMinimum = current[0]
            for (column in startColumn..endColumn) {
                val substitution = previous[column - 1] +
                    if (left[i] == right[column - 1]) 0 else 1
                val deletion = previous[column] + 1
                val insertion = current[column - 1] + 1
                val distance = minOf(substitution, deletion, insertion)
                current[column] = distance
                rowMinimum = minOf(rowMinimum, distance)
            }

            // The next row's band can expand by only one cell at this edge.
            if (endColumn < right.length) current[endColumn + 1] = outsideBand
            if (rowMinimum > maximumDistance) return null

            val swap = previous
            previous = current
            current = swap
        }

        return previous[right.length].takeIf { it <= maximumDistance }
    }

    internal fun normalizeMediaType(type: String): String = when (
        type.trim().lowercase().replace(" ", "").replace("_", "")
    ) {
        "movie", "film" -> "movie"
        "series", "show", "tv", "tvshow" -> "series"
        else -> type.trim().lowercase()
    }
}
