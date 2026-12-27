package com.nuvio.app.features.library

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal const val LIBRARY_METADATA_MAX_CONCURRENT_FETCHES = 4

/**
 * Hydrates only the current viewport while retaining work for keys that remain visible.
 *
 * The source should emit the current visible item list whenever the viewport changes.
 * A request is started once per key while that key remains visible, and is cancelled
 * as soon as its key leaves the viewport. Results are sent as soon as each request
 * completes, independent of slower sibling requests.
 */
internal fun <T, K, R : Any> libraryMetadataResults(
    items: Flow<List<T>>,
    keyOf: (T) -> K,
    maxConcurrent: Int = LIBRARY_METADATA_MAX_CONCURRENT_FETCHES,
    fetch: suspend (T) -> R?,
): Flow<Pair<K, R>> = channelFlow {
    require(maxConcurrent > 0) { "maxConcurrent must be greater than zero" }

    val semaphore = Semaphore(maxConcurrent)
    val activeJobs = mutableMapOf<K, Job>()
    val attemptedKeys = mutableSetOf<K>()
    val jobsLock = SynchronizedObject()
    val output = this

    try {
        items.collect { visibleItems ->
            val visibleByKey = linkedMapOf<K, T>()
            visibleItems.forEach { item ->
                val key = keyOf(item)
                if (key !in visibleByKey) visibleByKey[key] = item
            }

            val jobsToCancel = ArrayList<Job>()
            val jobsToStart = ArrayList<Job>()
            synchronized(jobsLock) {
                val visibleKeys = visibleByKey.keys
                val staleKeys = activeJobs.keys.filter { it !in visibleKeys }
                staleKeys.forEach { key ->
                    activeJobs.remove(key)?.let(jobsToCancel::add)
                }
                // Failed requests are suppressed only while their item remains visible.
                // Leaving and re-entering the viewport permits one fresh attempt.
                attemptedKeys.retainAll(visibleKeys)

                visibleByKey.forEach { (key, item) ->
                    if (!attemptedKeys.add(key)) return@forEach

                    // Register before starting so even an immediately completing fetch can
                    // remove only its own job and cannot race a later request for the key.
                    val job = launch(start = CoroutineStart.LAZY) {
                        val ownJob = checkNotNull(currentCoroutineContext()[Job])
                        try {
                            semaphore.withPermit {
                                fetch(item)?.let { result ->
                                    // A provider can finish while unwinding cancellation,
                                    // and a buffered send may not suspend to check it.
                                    val stillOwned = synchronized(jobsLock) {
                                        activeJobs[key] === ownJob
                                    }
                                    if (stillOwned) {
                                        ownJob.ensureActive()
                                        output.send(key to result)
                                    }
                                }
                            }
                        } finally {
                            synchronized(jobsLock) {
                                if (activeJobs[key] === ownJob) {
                                    activeJobs.remove(key)
                                }
                            }
                        }
                    }
                    activeJobs[key] = job
                    jobsToStart += job
                }
            }

            jobsToCancel.forEach { it.cancel() }
            jobsToStart.forEach { it.start() }
        }
    } finally {
        val remainingJobs = synchronized(jobsLock) {
            activeJobs.values.toList().also {
                activeJobs.clear()
                attemptedKeys.clear()
            }
        }
        remainingJobs.forEach { it.cancel() }
    }
}

/** Selects only posters represented by currently visible lazy-layout keys. */
internal fun libraryVisibleMetadataItems(
    layoutMode: LibraryLayoutMode,
    visibleItemKeys: Set<String>,
    columns: Int,
    sections: List<LibrarySection>,
    projection: LibraryVerticalProjection,
    projectionEntryIndexes: Map<String, Int> = emptyMap(),
    horizontalVisibleItemKeys: Map<String, Set<String>> = emptyMap(),
    previewLimit: Int = 18,
): List<LibraryItem> {
    val visible = linkedMapOf<String, LibraryItem>()
    fun add(item: LibraryItem) {
        val key = item.libraryReleaseInfoKey()
        if (key !in visible) visible[key] = item
    }
    val entryIndexes = projectionEntryIndexes.ifEmpty {
        libraryProjectionEntryIndexByLazyKey(projection)
    }
    when (layoutMode) {
        LibraryLayoutMode.HORIZONTAL -> sections.forEach { section ->
            if ("library-horizontal:${section.type}" in visibleItemKeys) {
                val visiblePosterKeys = horizontalVisibleItemKeys[section.type].orEmpty()
                section.items.take(previewLimit.coerceAtLeast(0)).forEach { item ->
                    if (librarySectionItemKey(section.type, item) in visiblePosterKeys) add(item)
                }
            }
        }
        LibraryLayoutMode.VERTICAL -> if (columns > 0) visibleItemKeys.forEach { key ->
            val firstIndex = entryIndexes[key] ?: -1
            if (firstIndex >= 0) projection.rowAt(firstIndex / columns, columns).forEach { add(it.item) }
        }
        LibraryLayoutMode.LIST -> visibleItemKeys.forEach { key ->
            val index = entryIndexes[key] ?: -1
            projection.entries.getOrNull(index)?.item?.let(::add)
        }
    }
    return visible.values.toList()
}

/** Pre-indexes list and grid lazy keys once per projection rather than scanning on each scroll. */
internal fun libraryProjectionEntryIndexByLazyKey(
    projection: LibraryVerticalProjection,
): Map<String, Int> = buildMap(projection.entries.size * 2) {
    projection.entries.forEachIndexed { index, entry ->
        put("library-vertical:${entry.item.type}:${entry.item.id}", index)
        put("library-list:${libraryDisplayItemKey(entry.item)}", index)
    }
}
