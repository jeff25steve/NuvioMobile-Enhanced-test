package com.nuvio.app.features.details

private const val EPISODE_MARKER_DIAGNOSTIC_SAMPLE_LIMIT = 10

internal data class EpisodeMarkerSummary(
    val matchCount: Int,
    val sampleKeys: List<String>,
)

/** Computes the full match count while retaining only the bounded diagnostic sample. */
internal fun summarizeEpisodeMarkerKeys(
    episodeCount: Int,
    watchedKeys: Set<String>,
    keyAt: (Int) -> String,
): EpisodeMarkerSummary {
    require(episodeCount >= 0) { "episodeCount must be non-negative" }
    val sampleKeys = ArrayList<String>(minOf(episodeCount, EPISODE_MARKER_DIAGNOSTIC_SAMPLE_LIMIT))
    var matchCount = 0

    for (index in 0 until episodeCount) {
        val key = keyAt(index)
        if (key in watchedKeys) matchCount++
        if (index < EPISODE_MARKER_DIAGNOSTIC_SAMPLE_LIMIT) sampleKeys += key
    }

    return EpisodeMarkerSummary(matchCount = matchCount, sampleKeys = sampleKeys)
}
