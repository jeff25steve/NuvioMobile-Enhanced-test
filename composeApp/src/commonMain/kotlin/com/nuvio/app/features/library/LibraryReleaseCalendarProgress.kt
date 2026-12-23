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
