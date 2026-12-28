package com.nuvio.app.features.library

import com.nuvio.app.features.mdblist.MDBLIST_DYNAMIC_LIST_KEY_PREFIX
import com.nuvio.app.features.mdblist.MDBLIST_EXTERNAL_LIST_KEY_PREFIX
import com.nuvio.app.features.mdblist.MDBLIST_LIKED_LIST_KEY_PREFIX
import com.nuvio.app.features.servers.ServerItemRef
import com.nuvio.app.features.simkl.SimklListStatus
import com.nuvio.app.features.simkl.simklLibraryStatusDefinitions
import com.nuvio.app.features.tracking.TrackingListStatus
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressEntry

internal const val LIBRARY_RELEASE_CALENDAR_MAX_TARGETS = 150
internal const val LIBRARY_RELEASE_CALENDAR_RECENT_HISTORY_MS = 90L * 24L * 60L * 60L * 1_000L
internal const val LIBRARY_RELEASE_CALENDAR_MAX_PREMIERE_TARGETS = 50

private val calendarReleaseYearPattern = Regex("\\d{4}")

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
    siblings: Map<String, Set<String>> = emptyMap(),
    currentYear: Int = CurrentDateProvider.todayIsoDate().take(4).toIntOrNull() ?: 0,
    limit: Int = LIBRARY_RELEASE_CALENDAR_MAX_TARGETS,
    premiereLimit: Int = LIBRARY_RELEASE_CALENDAR_MAX_PREMIERE_TARGETS,
): List<LibraryItem> {
    val safeLimit = limit.coerceAtLeast(0)
    val idsByAlias = mutableMapOf<String, MutableSet<String>>()
    val libraryByAlias = mutableMapOf<String, LibraryItem>()
    fun aliasesFor(item: LibraryItem): Set<String> {
        val direct = item.calendarIdentityAliases()
        return direct + direct.flatMap { siblings[it].orEmpty() }
    }

    library.asSequence()
        .filter { it.isCalendarSeries() }
        .forEach { item ->
            val aliases = aliasesFor(item)
            aliases.forEach { alias ->
                idsByAlias.getOrPut(alias) { linkedSetOf() }.addAll(aliases)
                // Preserve the first library item for shared aliases, matching putIfAbsent semantics.
                libraryByAlias.getOrPut(alias) { item }
            }
        }

    val droppedInLibraryAliases = library.asSequence()
        .filter { it.isPausedOrDroppedForCalendar() }
        .flatMap { aliasesFor(it).asSequence() }
        .toSet()

    fun isLeftOut(item: LibraryItem): Boolean =
        aliasesFor(item).any { alias ->
            alias in droppedInLibraryAliases || isDropped(alias)
        } || item.isPausedOrDroppedForCalendar()

    val targets = ArrayList<LibraryItem>()
    val followedIds = HashSet<String>()

    // Upcoming shows can survive the cap. In that case even a non-upcoming candidate
    // must still participate in alias de-duplication, exactly as it did before capping.
    fun canFollowMore(): Boolean = targets.size < safeLimit || upcomingIds.isNotEmpty()

    fun follow(candidate: LibraryItem) {
        if (!canFollowMore()) return
        val target = libraryByAlias[candidate.id] ?: candidate
        val aliases = idsByAlias[target.id].orEmpty() + aliasesFor(target)
        if (aliases.any { it in followedIds } || target.id in followedIds) return
        followedIds += aliases
        followedIds += target.id
        targets += target
    }

    // Premiere eligibility uses the full history, including rows beyond the regular cap.
    val premiereExclusions = if (library.isNotEmpty() && premiereLimit > 0) HashSet<String>() else null
    // Both repositories publish newest-first snapshots. Merge them in that order, taking
    // progress first on ties just like the stable sort of progress followed by watched.
    val progressRows = progress.newestFirst(WatchProgressEntry::lastUpdatedEpochMs) { entry ->
        if (premiereExclusions != null && entry.parentMetaType.isCalendarSeriesType()) {
            premiereExclusions.add(entry.parentMetaId)
        }
    }
    val watchedRows = watched.newestFirst(WatchedItem::markedAtEpochMs) { item ->
        if (item.season != null) premiereExclusions?.add(item.id)
    }
    var nextProgress = progressRows.nextOrNull()
    var nextWatched = watchedRows.nextOrNull()
    val seenHistoryIds = HashSet<String>()

    fun followHistory(since: Long) {
        while (canFollowMore()) {
            val entry = nextProgress
            val item = nextWatched
            val candidate = if (entry != null && (item == null || entry.lastUpdatedEpochMs >= item.markedAtEpochMs)) {
                if (entry.lastUpdatedEpochMs < since) return
                nextProgress = progressRows.nextOrNull()
                if (!entry.parentMetaType.isCalendarSeriesType() || !entry.parentMetaId.isCalendarTrackable()) continue
                if (!seenHistoryIds.add(entry.parentMetaId) || isDropped(entry.parentMetaId)) continue
                LibraryItem(
                    id = entry.parentMetaId,
                    type = entry.parentMetaType,
                    name = entry.title,
                    poster = entry.poster,
                    banner = entry.background,
                    logo = entry.logo,
                    savedAtEpochMs = entry.lastUpdatedEpochMs,
                )
            } else {
                if (item == null || item.markedAtEpochMs < since) return
                nextWatched = watchedRows.nextOrNull()
                if (!item.type.isCalendarSeriesType() || !item.id.isCalendarTrackable()) continue
                if (!seenHistoryIds.add(item.id) || isDropped(item.id)) continue
                LibraryItem(
                    id = item.id,
                    type = item.type,
                    name = item.name,
                    poster = item.poster,
                    savedAtEpochMs = item.markedAtEpochMs,
                )
            }
            if (!isLeftOut(candidate)) follow(candidate)
        }
    }

    followHistory(nowEpochMs - LIBRARY_RELEASE_CALENDAR_RECENT_HISTORY_MS)
    if (canFollowMore()) {
        val followedLibrary = library.asSequence()
            .filter { it.isCalendarSeries() && it.id.isCalendarTrackable() && it.isFollowedForCalendar() }
            .filterNot(::isLeftOut)
            .sortedWith(compareBy<LibraryItem> { it.calendarFollowRank() }.thenByDescending { it.savedAtEpochMs })
            .partition { it.calendarSimklStatus() == SimklListStatus.COMPLETED }

        followedLibrary.second.forEach(::follow)
        followHistory(Long.MIN_VALUE)
        followedLibrary.first.forEach(::follow)
    }

    val selected = if (targets.size <= safeLimit) {
        targets.toMutableList()
    } else {
        val capped = targets.take(safeLimit).toMutableList()
        val selectedIds = capped.flatMapTo(HashSet()) { aliasesFor(it) + it.id }
        targets.drop(safeLimit)
            .filter { candidate ->
                (idsByAlias[candidate.id].orEmpty() + aliasesFor(candidate) + candidate.id)
                    .any { it in upcomingIds }
            }
            .forEach { candidate ->
                val aliases = idsByAlias[candidate.id].orEmpty() + aliasesFor(candidate) + candidate.id
                if (aliases.none { it in selectedIds }) {
                    capped += candidate
                    selectedIds += aliases
                }
            }
        capped
    }

    if (premiereExclusions == null) return selected

    val premiereCandidates = library.asSequence()
        .filter { it.isCalendarSeries() && it.id.isCalendarTrackable() && it.isFollowedForCalendar() }
        .filterNot(::isLeftOut)
        .filter { item ->
            val related = aliasesFor(item)
            related.none { it in premiereExclusions }
        }
        .filter { item ->
            val releaseYear = item.releaseInfo?.let(calendarReleaseYearPattern::find)?.value?.toIntOrNull()
            releaseYear == null || releaseYear >= currentYear - 1
        }
        .sortedByDescending { it.savedAtEpochMs }
        .toList()

    val selectedIds = selected.flatMapTo(HashSet()) { aliasesFor(it) + it.id }
    val premiereExtras = premiereCandidates.asSequence()
        .filter { candidate -> (aliasesFor(candidate) + candidate.id).none { it in selectedIds } }
        .distinctBy { candidate -> aliasesFor(candidate).sorted().joinToString("|") }
        .take(premiereLimit.coerceAtLeast(0))
        .toList()
    return selected + premiereExtras
}

// Keep the selector valid for unordered inputs without copying either published snapshot.
private inline fun <T> List<T>.newestFirst(
    crossinline timestamp: (T) -> Long,
    collectPremiereExclusions: (T) -> Unit,
): Iterator<T> {
    var previous = Long.MAX_VALUE
    var ordered = true
    for (row in this) {
        collectPremiereExclusions(row)
        val time = timestamp(row)
        if (time > previous) ordered = false
        previous = time
    }
    return if (ordered) iterator() else sortedByDescending { timestamp(it) }.iterator()
}

private fun <T> Iterator<T>.nextOrNull(): T? = if (hasNext()) next() else null

internal fun libraryReleaseCalendarPremiereTargetItems(
    library: List<LibraryItem>,
    progress: List<WatchProgressEntry>,
    watched: List<WatchedItem>,
    isDropped: (String) -> Boolean = { false },
    hiddenIds: Set<String> = emptySet(),
    siblings: Map<String, Set<String>> = emptyMap(),
    currentYear: Int = CurrentDateProvider.todayIsoDate().take(4).toIntOrNull() ?: 0,
    limit: Int = LIBRARY_RELEASE_CALENDAR_MAX_PREMIERE_TARGETS,
): List<LibraryItem> {
    fun aliasesFor(item: LibraryItem): Set<String> {
        val direct = item.calendarIdentityAliases()
        return direct + direct.flatMap { siblings[it].orEmpty() }
    }

    val excludedAliases = library.asSequence()
        .filter { it.isPausedOrDroppedForCalendar() }
        .flatMap { aliasesFor(it).asSequence() }
        .toSet()
    val progressIds = progress.asSequence()
        .filter { it.parentMetaType.isCalendarSeriesType() }
        .mapTo(HashSet()) { it.parentMetaId }
    val watchedEpisodeIds = watched.asSequence()
        .filter { it.season != null }
        .mapTo(HashSet()) { it.id }

    return library.asSequence()
        .filter { it.isCalendarSeries() && it.id.isCalendarTrackable() && it.isFollowedForCalendar() }
        .filterNot { item ->
            val aliases = aliasesFor(item)
            item.isPausedOrDroppedForCalendar() ||
                aliases.any { alias ->
                    alias in excludedAliases ||
                        alias in hiddenIds ||
                        alias in progressIds ||
                        alias in watchedEpisodeIds ||
                        isDropped(alias)
                }
        }
        .filter { item ->
            val releaseYear = item.releaseInfo?.let(calendarReleaseYearPattern::find)?.value?.toIntOrNull()
            releaseYear == null || releaseYear >= currentYear - 1
        }
        .distinctBy { item -> aliasesFor(item).sorted().joinToString("|") }
        .sortedByDescending { it.savedAtEpochMs }
        .take(limit.coerceAtLeast(0))
        .toList()
}

private fun LibraryItem.isFollowedForCalendar(): Boolean =
    listKeys.isEmpty() || listKeys.any { key -> calendarReadOnlyListPrefixes.none(key::startsWith) }

private fun LibraryItem.calendarSimklStatus(): SimklListStatus? =
    listKeys.firstNotNullOfOrNull(calendarSimklStatusByKey::get)

private fun LibraryItem.isPausedOrDroppedForCalendar(): Boolean =
    calendarSimklStatus() == SimklListStatus.DROPPED ||
        calendarSimklStatus() == SimklListStatus.ON_HOLD ||
        status == TrackingListStatus.DROPPED || status == TrackingListStatus.ON_HOLD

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
