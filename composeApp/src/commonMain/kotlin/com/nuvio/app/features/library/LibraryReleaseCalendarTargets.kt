package com.nuvio.app.features.library

import com.nuvio.app.features.mdblist.MDBLIST_DYNAMIC_LIST_KEY_PREFIX
import com.nuvio.app.features.mdblist.MDBLIST_EXTERNAL_LIST_KEY_PREFIX
import com.nuvio.app.features.mdblist.MDBLIST_LIKED_LIST_KEY_PREFIX
import com.nuvio.app.features.servers.ServerItemRef
import com.nuvio.app.features.simkl.SimklListStatus
import com.nuvio.app.features.simkl.simklLibraryStatusDefinitions
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry

internal const val LIBRARY_RELEASE_CALENDAR_MAX_TARGETS = 150
internal const val LIBRARY_RELEASE_CALENDAR_RECENT_HISTORY_MS = 90L * 24L * 60L * 60L * 1_000L

private val calendarReadOnlyListPrefixes = listOf(
    MDBLIST_DYNAMIC_LIST_KEY_PREFIX,
    MDBLIST_EXTERNAL_LIST_KEY_PREFIX,
    MDBLIST_LIKED_LIST_KEY_PREFIX,
)
private val calendarSimklStatusByKey = simklLibraryStatusDefinitions.associate { it.key to it.status }

internal fun libraryReleaseCalendarTargetItems(
    library: List<LibraryItem>,
    progress: List<WatchProgressEntry>,
    watched: List<WatchedItem>,
    nowEpochMs: Long,
    isDropped: (String) -> Boolean = { false },
    upcomingIds: Set<String> = emptySet(),
    limit: Int = LIBRARY_RELEASE_CALENDAR_MAX_TARGETS,
): List<LibraryItem> {
    val safeLimit = limit.coerceAtLeast(0)
    val idsByAlias = mutableMapOf<String, MutableSet<String>>()
    val libraryByAlias = mutableMapOf<String, LibraryItem>()

    library.asSequence()
        .filter { it.isCalendarSeries() }
        .forEach { item ->
            val aliases = item.calendarIdentityAliases()
            aliases.forEach { alias ->
                idsByAlias.getOrPut(alias) { linkedSetOf() }.addAll(aliases)
                libraryByAlias.putIfAbsent(alias, item)
            }
        }

    val droppedInLibraryAliases = library.asSequence()
        .filter { it.isPausedOrDroppedForCalendar() }
        .flatMap { it.calendarIdentityAliases().asSequence() }
        .toSet()

    fun isLeftOut(item: LibraryItem): Boolean =
        item.calendarIdentityAliases().any { alias ->
            alias in droppedInLibraryAliases || isDropped(alias)
        } || item.isPausedOrDroppedForCalendar()

    val history = buildList {
        progress.asSequence()
            .filter { it.parentMetaType.isCalendarSeriesType() && it.parentMetaId.isCalendarTrackable() }
            .filterNot { isDropped(it.parentMetaId) }
            .forEach { entry ->
                add(
                    entry.lastUpdatedEpochMs to LibraryItem(
                        id = entry.parentMetaId,
                        type = entry.parentMetaType,
                        name = entry.title,
                        poster = entry.poster,
                        banner = entry.background,
                        logo = entry.logo,
                        savedAtEpochMs = entry.lastUpdatedEpochMs,
                    ),
                )
            }
        watched.asSequence()
            .filter { it.type.isCalendarSeriesType() && it.id.isCalendarTrackable() }
            .filterNot { isDropped(it.id) }
            .forEach { item ->
                add(
                    item.markedAtEpochMs to LibraryItem(
                        id = item.id,
                        type = item.type,
                        name = item.name,
                        poster = item.poster,
                        savedAtEpochMs = item.markedAtEpochMs,
                    ),
                )
            }
    }.filterNot { (_, item) -> isLeftOut(item) }
        .sortedByDescending { (updatedAt, _) -> updatedAt }

    val targets = ArrayList<LibraryItem>()
    val followedIds = HashSet<String>()

    fun follow(candidate: LibraryItem) {
        val target = libraryByAlias[candidate.id] ?: candidate
        val aliases = idsByAlias[target.id].orEmpty() + target.calendarIdentityAliases()
        if (aliases.any { it in followedIds } || target.id in followedIds) return
        followedIds += aliases
        followedIds += target.id
        targets += target
    }

    history.asSequence()
        .filter { (updatedAt, _) -> updatedAt >= nowEpochMs - LIBRARY_RELEASE_CALENDAR_RECENT_HISTORY_MS }
        .forEach { (_, item) -> follow(item) }

    val followedLibrary = library.asSequence()
        .filter { it.isCalendarSeries() && it.id.isCalendarTrackable() && it.isFollowedForCalendar() }
        .filterNot(::isLeftOut)
        .sortedWith(compareBy<LibraryItem> { it.calendarFollowRank() }.thenByDescending { it.savedAtEpochMs })
        .partition { it.calendarSimklStatus() == SimklListStatus.COMPLETED }

    followedLibrary.second.forEach(::follow)
    history.forEach { (_, item) -> follow(item) }
    followedLibrary.first.forEach(::follow)

    if (targets.size <= safeLimit) return targets
    val selected = targets.take(safeLimit).toMutableList()
    val selectedIds = selected.flatMapTo(HashSet()) { it.calendarIdentityAliases() + it.id }
    targets.drop(safeLimit)
        .filter { candidate ->
            (idsByAlias[candidate.id].orEmpty() + candidate.calendarIdentityAliases() + candidate.id)
                .any { it in upcomingIds }
        }
        .forEach { candidate ->
            val aliases = idsByAlias[candidate.id].orEmpty() + candidate.calendarIdentityAliases() + candidate.id
            if (aliases.none { it in selectedIds }) {
                selected += candidate
                selectedIds += aliases
            }
        }
    return selected
}

private fun LibraryItem.isFollowedForCalendar(): Boolean =
    listKeys.isEmpty() || listKeys.any { key -> calendarReadOnlyListPrefixes.none(key::startsWith) }

private fun LibraryItem.calendarSimklStatus(): SimklListStatus? =
    listKeys.firstNotNullOfOrNull(calendarSimklStatusByKey::get)

private fun LibraryItem.isPausedOrDroppedForCalendar(): Boolean =
    calendarSimklStatus() == SimklListStatus.DROPPED ||
        calendarSimklStatus() == SimklListStatus.ON_HOLD

private fun LibraryItem.calendarFollowRank(): Int = when (calendarSimklStatus()) {
    SimklListStatus.WATCHING -> 0
    null -> 1
    SimklListStatus.PLAN_TO_WATCH -> 2
    else -> 3
}

private fun LibraryItem.calendarIdentityAliases(): Set<String> = buildSet {
    id.trim().takeIf(String::isNotBlank)?.let(::add)
    imdbId?.trim()?.takeIf(String::isNotBlank)?.let(::add)
    tmdbId?.toString()?.let(::add)
    traktId?.toString()?.let(::add)
}

private fun LibraryItem.isCalendarSeries(): Boolean = type.isCalendarSeriesType()

private fun String.isCalendarSeriesType(): Boolean =
    equals("series", ignoreCase = true) ||
        equals("show", ignoreCase = true) ||
        equals("tv", ignoreCase = true) ||
        equals("tvshow", ignoreCase = true) ||
        equals("anime", ignoreCase = true)

private fun String.isCalendarTrackable(): Boolean =
    isNotBlank() && !ServerItemRef.isServerId(this)
