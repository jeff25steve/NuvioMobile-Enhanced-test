package com.nuvio.app.features.library

/**
 * One series' release-calendar result. A null events value means the lookup failed; an empty
 * list means it succeeded but returned no dated episodes for the requested months.
 */
internal data class LibraryCalendarSeriesProgress(
    val item: LibraryItem,
    val events: List<LibraryCalendarEvent>?,
)

/**
 * StateFlow suppresses equal snapshots. Determine whether an emission is possible before
 * resolving the full library and watch history to validate ownership. An empty success
 * can still remove stale episodes, so it must go through the normal merge.
 */
internal inline fun LibraryReleaseCalendarCacheState.withSeriesProgress(
    progress: LibraryCalendarSeriesProgress,
    targetMonthKeys: Set<String>,
    isCurrent: () -> Boolean,
): LibraryReleaseCalendarCacheState {
    val merged = mergeLibraryCalendarSeriesProgress(events, progress, targetMonthKeys)
    if (merged == events || !isCurrent()) return this
    return copy(events = merged)
}

/**
 * Replaces one series' episode rows only in the months being refreshed.
 *
 * Failed lookups retain their existing events. Successful empty lookups remove stale episode
 * rows but preserve the library-item fallback. A fallback is suppressed only when that same
 * series has a replacement episode in one of the target months.
 */
internal fun mergeLibraryCalendarSeriesProgress(
    currentEvents: List<LibraryCalendarEvent>,
    progress: LibraryCalendarSeriesProgress,
    targetMonthKeys: Set<String>,
): List<LibraryCalendarEvent> {
    val refreshedEvents = progress.events ?: return currentEvents
    val seriesKey = progress.item.librarySeriesKey()

    val merged = currentEvents.filterNot { event ->
        event.key.startsWith("episode:") &&
            event.item.librarySeriesKey() == seriesKey &&
            event.date.iso.take(7) in targetMonthKeys
    } + refreshedEvents.filter { event ->
        event.key.startsWith("episode:") &&
            event.item.librarySeriesKey() == seriesKey &&
            event.date.iso.take(7) in targetMonthKeys
    }

    // Only the series being refreshed may have its fallback replaced, and only in
    // months for which this successful lookup returned a replacement episode. Existing
    // episodes belonging to other series (or another month) must not suppress their fallbacks.
    val refreshedEpisodeMonths = refreshedEvents.asSequence()
        .filter { event ->
            event.key.startsWith("episode:") &&
                event.item.librarySeriesKey() == seriesKey &&
                event.date.iso.take(7) in targetMonthKeys
        }
        .map { event -> event.date.iso.take(7) }
        .toSet()

    return merged.filterNot { event ->
        !event.key.startsWith("episode:") &&
            event.item.librarySeriesKey() == seriesKey &&
            event.date.iso.take(7) in refreshedEpisodeMonths
    }.sortedLibraryCalendarEvents()
}

/**
 * Keep the last known premiere when its metadata lookup fails, just as the calendar does.
 * A successful empty result is authoritative and removes that series' previous episodes.
 * Membership in the current target list is authoritative even when a lookup fails.
 */
internal fun LibraryReleaseCalendarPremiereState.mergeRefresh(
    dueKeys: Set<String>,
    freshEvents: List<LibraryCalendarEvent>,
    failedKeys: Set<String>,
    candidateIds: Set<String>,
): LibraryReleaseCalendarPremiereState {
    val refreshedKeys = dueKeys - failedKeys
    val currentFreshEvents = freshEvents.filter { it.item.librarySeriesKey() in candidateIds }
    val mergedEvents = (
        events.filterNot { it.item.librarySeriesKey() in refreshedKeys } + currentFreshEvents
    ).filter { it.item.librarySeriesKey() in candidateIds }.sortedLibraryCalendarEvents()
    val updatedSeriesWithEpisodes = (
        (seriesWithEpisodes - refreshedKeys) + currentFreshEvents.map { it.item.librarySeriesKey() }
    ).intersect(candidateIds)
    val updatedFailedKeys = ((failedSeriesKeys - dueKeys) + failedKeys).intersect(candidateIds)
    return copy(
        events = mergedEvents,
        candidateIds = candidateIds,
        seriesWithEpisodes = updatedSeriesWithEpisodes,
        failedSeriesKeys = updatedFailedKeys,
    )
}

/**
 * Finalize a retry of failed series lookups without dropping episodes in separately
 * loaded months. Those months remain marked loaded and were not part of this retry.
 */
internal fun mergeLibraryCalendarRetryResults(
    previousEvents: List<LibraryCalendarEvent>,
    refreshedEvents: List<LibraryCalendarEvent>,
    recoveredSeriesKeys: Set<String>,
    targetMonthKeys: Set<String>,
): List<LibraryCalendarEvent> =
    (previousEvents.filterNot { event ->
        event.key.startsWith("episode:") &&
            event.item.librarySeriesKey() in recoveredSeriesKeys &&
            event.date.iso.take(7) in targetMonthKeys
    } + refreshedEvents).withoutSupersededFallbacks(targetMonthKeys)
