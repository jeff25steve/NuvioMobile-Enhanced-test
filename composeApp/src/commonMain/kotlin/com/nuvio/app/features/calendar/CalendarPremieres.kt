package com.nuvio.app.features.calendar

import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.notifications.isSeriesLibraryType
import com.nuvio.app.features.servers.ServerItemRef
import com.nuvio.app.features.watchprogress.WatchProgressEntry

internal const val PREMIERE_LEAD_MS = 7 * CALENDAR_DAY_MS
internal const val PREMIERE_WINDOW_MS = 7 * CALENDAR_DAY_MS
internal const val CALENDAR_MAX_PREMIERE_CANDIDATES = 50

private val YEAR_PATTERN = Regex("\\d{4}")

internal fun calendarPremiereProgressIds(entries: List<WatchProgressEntry>): Pair<Set<String>, Set<String>> {
    val contentIds = HashSet<String>()
    val seriesIds = HashSet<String>()
    for (entry in entries) {
        // A standalone movie can share a provider ID with an unrelated series.
        // Keep legacy/unknown media types and any episode coordinates as history evidence.
        val type = entry.parentMetaType.trim()
        if (entry.seasonNumber == null && entry.episodeNumber == null &&
            (type.equals("movie", ignoreCase = true) || type.equals("film", ignoreCase = true))
        ) continue
        contentIds += entry.parentMetaId
        videoSeriesId(entry.videoId)?.let(seriesIds::add)
    }
    return contentIds to seriesIds
}

internal fun calendarPremiereCandidates(
    library: List<LibraryItem>,
    progressContentIds: Set<String>,
    progressSeriesIds: Set<String> = emptySet(),
    watchedContentIds: Set<String>,
    siblings: Map<String, Set<String>>,
    isDropped: (String) -> Boolean,
    currentYear: Int,
    limit: Int = CALENDAR_MAX_PREMIERE_CANDIDATES,
): List<CalendarTarget> {
    val droppedInLibrary = calendarPausedOrDroppedIds(library, siblings)
    return library.asSequence()
        .filter { item ->
            isSeriesLibraryType(item.type) &&
                item.id.isNotBlank() &&
                !ServerItemRef.isServerId(item.id) &&
                item.isFollowedList()
        }
        .filter { item -> releaseStartYear(item.releaseInfo)?.let { it >= currentYear - 1 } ?: true }
        .filterNot { item ->
            item.id in progressSeriesIds || validCalendarSiblingIds(siblings, item.id).any { id ->
                id in progressContentIds || id in watchedContentIds || id in droppedInLibrary
            }
        }
        .filterNot { item -> isDropped(item.id) }
        .distinctBy { it.id }
        .sortedByDescending { it.savedAtEpochMs }
        .take(limit)
        .map { item ->
            CalendarTarget(
                contentId = item.id,
                contentType = item.type,
                name = item.name,
                poster = item.poster,
                background = item.banner,
                logo = item.logo,
            )
        }
        .toList()
}

internal fun releaseStartYear(releaseInfo: String?): Int? =
    releaseInfo?.let { YEAR_PATTERN.find(it)?.value?.toIntOrNull() }

internal fun CalendarSeries.premiereEpisode(): CalendarEpisode? =
    episodes.firstOrNull { it.season == 1 && it.episode == 1 }

internal fun needsPremiereCheck(series: CalendarSeries?, nowMs: Long): Boolean {
    if (series == null || series.episodes.isEmpty()) return true
    val premiere = series.premiereEpisode() ?: return false
    val releasedAt = parseEpisodeReleaseEpochMs(premiere.released) ?: return true
    return releasedAt > nowMs - PREMIERE_WINDOW_MS
}
