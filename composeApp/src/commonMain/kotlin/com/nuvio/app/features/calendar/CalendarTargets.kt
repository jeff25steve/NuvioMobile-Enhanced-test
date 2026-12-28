package com.nuvio.app.features.calendar

import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibrarySeriesTypes
import com.nuvio.app.features.mdblist.MDBLIST_DYNAMIC_LIST_KEY_PREFIX
import com.nuvio.app.features.mdblist.MDBLIST_EXTERNAL_LIST_KEY_PREFIX
import com.nuvio.app.features.mdblist.MDBLIST_LIKED_LIST_KEY_PREFIX
import com.nuvio.app.features.notifications.isSeriesLibraryType
import com.nuvio.app.features.servers.ServerItemRef
import com.nuvio.app.features.simkl.SimklListStatus
import com.nuvio.app.features.simkl.simklLibraryStatusDefinitions
import com.nuvio.app.features.tracking.TrackingListStatus
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry

internal const val CALENDAR_MAX_TARGETS = 150
internal const val CALENDAR_RECENT_PROGRESS_MS = 90L * CALENDAR_DAY_MS

internal fun calendarTargets(
    library: List<LibraryItem>,
    progress: List<WatchProgressEntry>,
    nowMs: Long,
    isDropped: (String) -> Boolean = { false },
    watched: List<WatchedItem> = emptyList(),
    siblings: Map<String, Set<String>> = emptyMap(),
    upcomingIds: Set<String> = emptySet(),
    limit: Int = CALENDAR_MAX_TARGETS,
): List<CalendarTarget> {
    val targets = ArrayList<CalendarTarget>()
    val followedIds = HashSet<String>()
    fun follow(target: CalendarTarget) {
        val ids = validCalendarSiblingIds(siblings, target.contentId)
        if (ids.any { it in followedIds }) return
        followedIds += ids
        targets += target
    }
    val recentCutoff = nowMs - CALENDAR_RECENT_PROGRESS_MS
    val droppedInLibrary = calendarPausedOrDroppedIds(library, siblings)
    fun isLeftOut(contentId: String) = isDropped(contentId) ||
        (droppedInLibrary.isNotEmpty() &&
            validCalendarSiblingIds(siblings, contentId).any { it in droppedInLibrary })
    // Only the newest row for an exact ID can win. Resolve aliases later in
    // priority order, since sibling mappings need not be symmetric.
    val latest = HashMap<String, HistoryEntry>()
    progress.forEachIndexed { index, entry ->
        latest.record(entry.parentMetaId, entry.parentMetaType, entry.lastUpdatedEpochMs, index) {
            CalendarTarget(
                contentId = entry.parentMetaId,
                contentType = entry.parentMetaType,
                name = entry.title,
                poster = entry.poster,
                background = entry.background,
                logo = entry.logo,
            )
        }
    }
    watched.forEachIndexed { index, item ->
        latest.record(item.id, item.type, item.markedAtEpochMs, progress.size + index) {
            CalendarTarget(
                contentId = item.id,
                contentType = item.type,
                name = item.name,
                poster = item.poster,
                background = null,
                logo = null,
            )
        }
    }
    val history = latest.values.filterNot { isLeftOut(it.target.contentId) }
        .sortedWith(compareByDescending<HistoryEntry> { it.watchedAt }.thenBy { it.index })
    var next = 0
    while (next < history.size && history[next].watchedAt >= recentCutoff) {
        follow(history[next++].target)
    }
    val (completedLibrary, activeLibrary) = library.asSequence()
        .filter { isSeriesLibraryType(it.type) && it.id.isTrackable() && it.isFollowedList() }
        .filterNot { isLeftOut(it.id) }
        .sortedWith(compareBy<LibraryItem> { it.followRank() }.thenByDescending { it.savedAtEpochMs })
        .partition { it.simklStatus() == SimklListStatus.COMPLETED }
    activeLibrary.forEach { follow(it.toCalendarTarget()) }
    while (next < history.size) follow(history[next++].target)
    completedLibrary.forEach { follow(it.toCalendarTarget()) }
    val upcomingPastLimit = targets.drop(limit).filter { target ->
        validCalendarSiblingIds(siblings, target.contentId).any { it in upcomingIds }
    }
    return targets.take(limit) + upcomingPastLimit
}

private class HistoryEntry(val watchedAt: Long, val index: Int, val target: CalendarTarget)

private inline fun MutableMap<String, HistoryEntry>.record(
    id: String,
    type: String,
    watchedAt: Long,
    index: Int,
    target: () -> CalendarTarget,
) {
    if (!isSeriesLibraryType(type) || !id.isTrackable()) return
    // Ties retain the first row in progress-then-watched encounter order.
    val previous = this[id]
    if (previous == null || watchedAt > previous.watchedAt) {
        this[id] = HistoryEntry(watchedAt, index, target())
    }
}

private fun LibraryItem.toCalendarTarget(): CalendarTarget = CalendarTarget(
    contentId = id,
    contentType = type,
    name = name,
    poster = poster,
    background = banner,
    logo = logo,
)

private val VIDEO_SERIES_NAMESPACES = setOf("kitsu", "mal", "anilist", "anidb", "tmdb", "tvdb", "trakt", "simkl")

internal fun videoSeriesId(videoId: String): String? {
    val first = videoId.indexOf(':')
    if (first <= 0) return null
    if (videoId.startsWith("tt") && first > 2 && (2 until first).all { videoId[it].isDigit() }) {
        return videoId.substring(0, first)
    }
    val second = videoId.indexOf(':', first + 1)
    if (second <= first + 1) return null
    if (VIDEO_SERIES_NAMESPACES.none { namespace ->
            namespace.length == first && videoId.regionMatches(0, namespace, 0, first, ignoreCase = true)
        }
    ) return null
    return videoId.substring(0, second)
}

private val readOnlyMdbListPrefixes = listOf(
    MDBLIST_DYNAMIC_LIST_KEY_PREFIX,
    MDBLIST_EXTERNAL_LIST_KEY_PREFIX,
    MDBLIST_LIKED_LIST_KEY_PREFIX,
)

internal fun LibraryItem.isFollowedList(): Boolean =
    listKeys.isEmpty() || listKeys.any { key -> readOnlyMdbListPrefixes.none { key.startsWith(it) } }

private val simklStatusByListKey = simklLibraryStatusDefinitions.associate { it.key to it.status }

private fun LibraryItem.simklStatus(): SimklListStatus? = listKeys.firstNotNullOfOrNull(simklStatusByListKey::get)

internal fun LibraryItem.isPausedOrDropped(): Boolean =
    simklStatus() == SimklListStatus.DROPPED || simklStatus() == SimklListStatus.ON_HOLD ||
        status == TrackingListStatus.DROPPED || status == TrackingListStatus.ON_HOLD

internal fun calendarPausedOrDroppedIds(
    library: List<LibraryItem>,
    siblings: Map<String, Set<String>>,
): Set<String> = library.asSequence()
    // Only series status can veto an episode target. Keep anime status seeds so
    // their established, valid series aliases remain excluded as before.
    .filter { it.type.trim().lowercase() in LibrarySeriesTypes && it.isPausedOrDropped() }
    .flatMap { validCalendarSiblingIds(siblings, it.id) }
    .toHashSet()

private fun LibraryItem.followRank(): Int = when (simklStatus()) {
    SimklListStatus.WATCHING -> 0
    null -> 1
    SimklListStatus.PLAN_TO_WATCH -> 2
    else -> 3
}

private fun String.isTrackable(): Boolean = isNotBlank() && !ServerItemRef.isServerId(this)
