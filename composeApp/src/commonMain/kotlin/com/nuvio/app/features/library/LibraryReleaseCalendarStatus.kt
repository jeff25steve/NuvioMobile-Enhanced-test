package com.nuvio.app.features.library

internal enum class LibraryCalendarEventStatus {
    PREMIERE,
    NEW_SEASON,
    STANDARD,
}

internal fun libraryCalendarEventStatus(event: LibraryCalendarEvent): LibraryCalendarEventStatus = when {
    event.seasonNumber == 1 && event.episodeNumber == 1 -> LibraryCalendarEventStatus.PREMIERE
    event.seasonNumber != null && event.seasonNumber > 1 && event.episodeNumber == 1 ->
        LibraryCalendarEventStatus.NEW_SEASON
    else -> LibraryCalendarEventStatus.STANDARD
}
