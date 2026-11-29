package com.nuvio.app.features.voice

internal data class LocalTitleCandidate(
    val id: String,
    val type: String,
    val title: String,
)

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

        val scored = candidates.asSequence()
            .filter { candidate ->
                when (normalizeMediaType(candidate.type)) {
                    "movie" -> includeMovies
                    "series" -> includeTvShows
                    else -> false
                }
            }
            .distinctBy { "${normalizeMediaType(it.type)}:${it.id}" }
            .mapNotNull { candidate ->
                val title = normalize(candidate.title)
                if (title.isBlank()) return@mapNotNull null
                score(query, title)?.let { candidate to it }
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
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

    internal fun scoreTitle(spokenTitle: String, candidateTitle: String): Int? {
        val query = normalize(spokenTitle)
        val title = normalize(candidateTitle)
        if (query.length < 2 || title.isBlank()) return null
        return score(query, title)
    }

    private fun score(query: String, title: String): Int? {
        if (query == title) return 1_000

        val queryWords = query.split(' ').toSet()
        val titleWords = title.split(' ').toSet()
        if (queryWords == titleWords) return 975

        if (title.startsWith(query) && query.length >= 4) return 930
        if (query.startsWith(title) && title.length >= 5) return 900

        val distance = levenshtein(query, title)
        val longest = maxOf(query.length, title.length)
        val similarity = (longest - distance).toDouble() / longest.toDouble()
        if (query.length >= 5 && similarity >= 0.84) {
            return (similarity * 1_000).toInt()
        }
        return null
    }

    private fun levenshtein(left: String, right: String): Int {
        if (left == right) return 0
        if (left.isEmpty()) return right.length
        if (right.isEmpty()) return left.length

        var previous = IntArray(right.length + 1) { it }
        var current = IntArray(right.length + 1)
        for (i in left.indices) {
            current[0] = i + 1
            for (j in right.indices) {
                val substitution = previous[j] + if (left[i] == right[j]) 0 else 1
                current[j + 1] = minOf(
                    previous[j + 1] + 1,
                    current[j] + 1,
                    substitution,
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[right.length]
    }

    private fun normalizeMediaType(type: String): String = when (
        type.trim().lowercase().replace(" ", "").replace("_", "")
    ) {
        "movie", "film" -> "movie"
        "series", "show", "tv", "tvshow" -> "series"
        else -> type.trim().lowercase()
    }
}
