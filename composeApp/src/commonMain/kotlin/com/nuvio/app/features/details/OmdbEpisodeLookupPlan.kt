package com.nuvio.app.features.details

internal data class OmdbEpisodeLookupPlan(
    val episodes: List<Int>,
    val nextCursor: Int?,
)

/** [knownEpisodes] is sorted and distinct. Prefer unrated episodes, rotating across them
 * so permanently missing early ratings cannot consume the entire per-season budget.
 * Refresh previously resolved ratings only with the remaining budget.
 */
internal fun planOmdbEpisodeLookups(
    knownEpisodes: List<Int>,
    seasonRatings: Map<Int, Double>,
    previousRatings: Map<Int, Double>,
    previousCursor: Int?,
    maxLookups: Int,
): OmdbEpisodeLookupPlan {
    if (maxLookups <= 0) return OmdbEpisodeLookupPlan(emptyList(), previousCursor)
    val unrated = knownEpisodes.filterNot(seasonRatings::containsKey)
    val (unresolved, cached) = unrated.partition { it !in previousRatings }
    val missingLookups = unresolved.takeAfterCursor(previousCursor, maxLookups)
    val refreshLookups = cached.takeAfterCursor(previousCursor, maxLookups - missingLookups.size)
    return OmdbEpisodeLookupPlan(
        episodes = missingLookups + refreshLookups,
        nextCursor = refreshLookups.lastOrNull() ?: missingLookups.lastOrNull() ?: previousCursor,
    )
}

private fun List<Int>.takeAfterCursor(cursor: Int?, limit: Int): List<Int> {
    if (isEmpty() || limit <= 0) return emptyList()
    val start = if (cursor == null) 0 else indexOfFirst { it > cursor }.coerceAtLeast(0)
    return List(minOf(size, limit)) { index -> this[(start + index) % size] }
}
