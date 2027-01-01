package com.nuvio.app.features.downloads

import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * A fixed number of workers per season, all sharing the existing global permits.
 * No episode lookup is launched after its plan's ownership has been retired.
 */
internal suspend fun <T> forEachBoundedBatchSource(
    items: List<T>,
    parallelism: Int,
    permits: Semaphore,
    dispatcher: CoroutineDispatcher,
    isCurrent: () -> Boolean,
    request: suspend (T) -> Unit,
) = coroutineScope {
    require(parallelism > 0)
    val nextIndex = atomic(0)
    repeat(minOf(parallelism, items.size)) {
        launch(dispatcher) {
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!isCurrent()) return@launch
                if (nextIndex.value >= items.size) return@launch
                val processed = permits.withPermit {
                    currentCoroutineContext().ensureActive()
                    if (!isCurrent()) return@withPermit false
                    // Claim only once the shared permit is admitted. A worker waiting behind
                    // another season must not reserve an earlier episode out of request order.
                    val index = nextIndex.getAndIncrement()
                    if (index >= items.size) return@withPermit false
                    request(items[index])
                    true
                }
                if (!processed) return@launch
            }
        }
    }
}

/** Copy the immutable season list only if at least one matching row actually changes. */
internal fun <T> updateBatchMatchingItems(
    items: List<T>,
    matches: (T) -> Boolean,
    transform: (T) -> T,
): List<T> {
    var changed: MutableList<T>? = null
    for (index in items.indices) {
        val current = items[index]
        if (!matches(current)) continue
        val updated = transform(current)
        if (updated == current) continue
        val copy = changed ?: items.toMutableList().also { changed = it }
        copy[index] = updated
    }
    return changed ?: items
}

/** A local plan owner includes the profile selection revision, not just a reusable index. */
internal data class BatchSourceOwnerStamp(
    val profileIndex: Int,
    val profileId: String?,
    val userId: String?,
    val settingsRevision: Long,
) {
    fun matches(profileIndex: Int, profileId: String?, userId: String?, settingsRevision: Long): Boolean =
        this.profileIndex == profileIndex && this.profileId == profileId && this.userId == userId &&
            this.settingsRevision == settingsRevision
}
