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

    // A progressive result owns only this series. Preserve every unrelated series' rows,
    // including its fallback, until that series itself publishes a replacement.
    val monthsWithEpisodes = merged.asSequence()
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
            event.date.iso.take(7) in monthsWithEpisodes
    }.sortedLibraryCalendarEvents()
}
