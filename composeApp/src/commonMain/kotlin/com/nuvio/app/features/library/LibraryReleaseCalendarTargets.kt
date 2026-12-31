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
    // A single record per alias; non-overlapping aliases share their original
    // immutable set instead of allocating a redundant mutable set per alias.
    val libraryByAlias = mutableMapOf<String, CalendarAliasRecord>()
    fun aliasesFor(item: LibraryItem): Set<String> = item.expandedCalendarAliases(siblings)

    library.asSequence()
        .filter { it.isCalendarSeries() }
        .forEach { item ->
            val aliases = aliasesFor(item)
            aliases.forEach { alias ->
                // Preserve the first library item and the ordered union for shared aliases.
                val existing = libraryByAlias[alias]
                if (existing == null) libraryByAlias[alias] = CalendarAliasRecord(item, aliases)
                else existing.addAliases(aliases)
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

    val selected = ArrayList<LibraryItem>()
    val selectedAliases = HashSet<String>()
    val followedIds = HashSet<String>()
    var acceptedCount = 0L

    // Upcoming shows can survive the cap. In that case even a non-upcoming candidate
    // must still participate in alias de-duplication, exactly as it did before capping.
    fun canFollowMore(): Boolean = acceptedCount < safeLimit || upcomingIds.isNotEmpty()

    fun follow(candidate: LibraryItem) {
        if (!canFollowMore()) return
        val target = libraryByAlias[candidate.id]?.first ?: candidate
        val directAliases = aliasesFor(target)
        val knownAliases = libraryByAlias[target.id]?.aliases.orEmpty()
        val aliases = when {
            knownAliases.isEmpty() -> directAliases
            knownAliases.containsAll(directAliases) -> knownAliases
            else -> knownAliases + directAliases
        }
        if (aliases.any { it in followedIds } || target.id in followedIds) return
        followedIds += aliases
        followedIds += target.id
        // Every accepted target still participates in history alias de-duplication.
        // Keep only the original capped prefix and admissible upcoming extras, in
        // original order, rather than materializing an arbitrarily large tail.
        if (acceptedCount < safeLimit) {
            selected += target
            if (upcomingIds.isNotEmpty()) {
                selectedAliases += directAliases
                selectedAliases += target.id
            }
        } else if (target.id in upcomingIds || aliases.any { it in upcomingIds }) {
            if (target.id !in selectedAliases && aliases.none { it in selectedAliases }) {
                selected += target
                selectedAliases += aliases
                selectedAliases += target.id
            }
        }
        acceptedCount++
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
        // Four static rank buckets have exactly the original stable comparator
        // order. Compute rank once, avoid sorting unused ranks, and keep an
        // already-newest-first repository snapshot in its original order.
        val followedByRank = Array(4) { ArrayList<LibraryItem>() }
        val completed = ArrayList<LibraryItem>()
        for (item in library) {
            if (!item.isCalendarSeries() || !item.id.isCalendarTrackable() ||
                !item.isFollowedForCalendar() || isLeftOut(item)
            ) continue
            val status = item.calendarSimklStatus()
            if (status == SimklListStatus.COMPLETED) completed += item
            else followedByRank[status.calendarFollowRank()] += item
        }
        fun followRankBucket(bucket: MutableList<LibraryItem>) {
            if (!canFollowMore()) return
            for (index in 1 until bucket.size) {
                if (bucket[index - 1].savedAtEpochMs < bucket[index].savedAtEpochMs) {
                    bucket.sortByDescending { it.savedAtEpochMs }
                    break
                }
            }
            for (item in bucket) {
                if (!canFollowMore()) break
                follow(item)
            }
        }
        followedByRank.forEach(::followRankBucket)
        followHistory(Long.MIN_VALUE)
        followRankBucket(completed)
    }

    if (premiereExclusions == null) return selected

    val selectedIds = selected.flatMapTo(HashSet()) { aliasesFor(it) + it.id }
    val premiereNewest = StableCalendarNewest(premiereLimit.coerceAtLeast(0))
    library.asSequence()
        .filter { it.isCalendarSeries() && it.id.isCalendarTrackable() && it.isFollowedForCalendar() }
        .filterNot(::isLeftOut)
        .forEach { item ->
            val related = aliasesFor(item)
            if (related.any { it in premiereExclusions }) return@forEach
            val releaseYear = item.releaseInfo?.let(calendarReleaseYearPattern::find)?.value?.toIntOrNull()
            if (releaseYear != null && releaseYear < currentYear - 1) return@forEach
            if (item.id in selectedIds || related.any { it in selectedIds }) return@forEach
            // The old sorted-then-distinct pass chose the newest member of each
            // alias group (first input on timestamp ties). Keep only winning top-K.
            premiereNewest.offer(item, related.sorted().joinToString("|"))
        }
    return selected + premiereNewest.results()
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
    fun aliasesFor(item: LibraryItem): Set<String> = item.expandedCalendarAliases(siblings)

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

    val newest = StableCalendarNewest(limit.coerceAtLeast(0))
    val distinct = HashSet<String>()
    library.asSequence()
        .filter { it.isCalendarSeries() && it.id.isCalendarTrackable() && it.isFollowedForCalendar() }
        .forEach { item ->
            val aliases = aliasesFor(item)
            if (item.isPausedOrDroppedForCalendar() ||
                aliases.any { alias ->
                    alias in excludedAliases ||
                        alias in hiddenIds ||
                        alias in progressIds ||
                        alias in watchedEpisodeIds ||
                        isDropped(alias)
                }
            ) return@forEach
            val releaseYear = item.releaseInfo?.let(calendarReleaseYearPattern::find)?.value?.toIntOrNull()
            if (releaseYear != null && releaseYear < currentYear - 1) return@forEach
            val key = aliases.sorted().joinToString("|")
            // Here the original distinct-before-sort policy retained the first
            // input even if a later duplicate was newer; preserve that exactly.
            if (distinct.add(key)) newest.offer(item, key)
        }
    return newest.results()
}

/** The same first item and insertion-ordered alias union, copied only on overlap. */
private class CalendarAliasRecord(
    val first: LibraryItem,
    private val initial: Set<String>,
) {
    private var merged: MutableSet<String>? = null
    val aliases: Set<String> get() = merged ?: initial

    fun addAliases(incoming: Set<String>) {
        val existing = merged
        if (existing != null) {
            existing.addAll(incoming)
        } else if (!initial.containsAll(incoming)) {
            merged = initial.toMutableSet().also { it.addAll(incoming) }
        }
    }
}

/** Preserve exact direct-first sibling order without allocating an empty expansion. */
private fun LibraryItem.expandedCalendarAliases(siblings: Map<String, Set<String>>): Set<String> {
    val direct = calendarIdentityAliases()
    if (siblings.isEmpty()) return direct
    var expanded: MutableSet<String>? = null
    for (id in direct) {
        for (alias in siblings[id].orEmpty()) {
            if (alias in direct) continue
            val result = expanded ?: direct.toMutableSet().also { expanded = it }
            result += alias
        }
    }
    return expanded ?: direct
}

/**
 * Bounded, stable top-K of the best member per alias group, preserving input
 * order for equal saved timestamps. The worst retained member is at the root.
 * The cutoff can only improve, so evicted groups need not remain in the index.
 */
private class StableCalendarNewest(private val limit: Int) {
    private data class Ranked(val item: LibraryItem, val key: String, val ordinal: Long)
    private val heap = ArrayList<Ranked>(minOf(limit, 64))
    private val positions = HashMap<String, Int>()
    private var ordinal = 0L

    private fun better(a: Ranked, b: Ranked): Boolean =
        better(a.item.savedAtEpochMs, a.ordinal, b)

    private fun better(timestamp: Long, inputOrdinal: Long, b: Ranked): Boolean =
        timestamp > b.item.savedAtEpochMs || timestamp == b.item.savedAtEpochMs && inputOrdinal < b.ordinal

    fun offer(item: LibraryItem, key: String) {
        if (limit == 0) return
        val inputOrdinal = ordinal++
        val timestamp = item.savedAtEpochMs
        val existing = positions[key]
        if (existing != null) {
            if (!better(timestamp, inputOrdinal, heap[existing])) return
            heap[existing] = Ranked(item, key, inputOrdinal)
            sink(existing)
        } else if (heap.size < limit) {
            positions[key] = heap.size
            heap += Ranked(item, key, inputOrdinal)
            rise(heap.lastIndex)
        } else if (better(timestamp, inputOrdinal, heap[0])) {
            positions.remove(heap[0].key)
            heap[0] = Ranked(item, key, inputOrdinal)
            positions[key] = 0
            sink(0)
        }
    }

    private fun swap(a: Int, b: Int) {
        val left = heap[a]
        val right = heap[b]
        heap[a] = right
        heap[b] = left
        positions[left.key] = b
        positions[right.key] = a
    }

    private fun rise(start: Int) {
        var index = start
        while (index > 0) {
            val parent = (index - 1) / 2
            if (!better(heap[parent], heap[index])) break
            swap(parent, index)
            index = parent
        }
    }

    private fun sink(start: Int) {
        var index = start
        while (index < heap.size / 2) {
            val left = 2 * index + 1
            val right = left + 1
            val child = if (right < heap.size && better(heap[left], heap[right])) right else left
            if (!better(heap[index], heap[child])) break
            swap(index, child)
            index = child
        }
    }

    fun results(): List<LibraryItem> =
        heap.sortedWith(
            compareByDescending<Ranked> { it.item.savedAtEpochMs }.thenBy { it.ordinal },
        ).map { it.item }
}

private fun LibraryItem.isFollowedForCalendar(): Boolean =
    listKeys.isEmpty() || listKeys.any { key -> calendarReadOnlyListPrefixes.none(key::startsWith) }

private fun LibraryItem.calendarSimklStatus(): SimklListStatus? =
    listKeys.firstNotNullOfOrNull(calendarSimklStatusByKey::get)

private fun LibraryItem.isPausedOrDroppedForCalendar(): Boolean =
    calendarSimklStatus() == SimklListStatus.DROPPED ||
        calendarSimklStatus() == SimklListStatus.ON_HOLD ||
        status == TrackingListStatus.DROPPED || status == TrackingListStatus.ON_HOLD

private fun SimklListStatus?.calendarFollowRank(): Int = when (this) {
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
