package com.nuvio.app.features.details

private const val EPISODE_MARKER_DIAGNOSTIC_SAMPLE_LIMIT = 10

internal data class EpisodeMarkerSummary(
    val matchCount: Int,
    val completedProgressCount: Int,
    val sampleKeys: List<String>,
)

/** Computes watched-marker matches and completed progress in one pass, retaining a bounded sample. */
internal fun <T> summarizeEpisodeMarkerState(
    episodes: List<T>,
    watchedKeys: Set<String>,
    keyOf: (T) -> String,
    isEffectivelyCompleted: (T) -> Boolean,
): EpisodeMarkerSummary {
    val sampleKeys = ArrayList<String>(minOf(episodes.size, EPISODE_MARKER_DIAGNOSTIC_SAMPLE_LIMIT))
    var matchCount = 0
    var completedProgressCount = 0

    for ((index, episode) in episodes.withIndex()) {
        val key = keyOf(episode)
        if (key in watchedKeys) matchCount++
        if (index < EPISODE_MARKER_DIAGNOSTIC_SAMPLE_LIMIT) sampleKeys += key
        if (isEffectivelyCompleted(episode)) completedProgressCount++
    }

    return EpisodeMarkerSummary(
        matchCount = matchCount,
        completedProgressCount = completedProgressCount,
        sampleKeys = sampleKeys,
    )
}
