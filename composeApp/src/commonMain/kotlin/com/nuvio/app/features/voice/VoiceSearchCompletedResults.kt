package com.nuvio.app.features.voice

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keep every completed provider result when the shared deadline cancels slower providers.
 * Preserve request order in the final list, while still publishing each completion immediately.
 */
internal suspend fun <T> collectCompletedVoiceSearchResults(
    requests: List<suspend () -> List<T>>,
    timeoutMs: Long,
    start: CoroutineStart = CoroutineStart.DEFAULT,
    onCandidates: suspend (List<T>) -> Unit,
): List<T> {
    val resultLock = SynchronizedObject()
    val completed = MutableList<List<T>>(requests.size) { emptyList() }
    withTimeoutOrNull(timeoutMs) {
        coroutineScope {
            requests.mapIndexed { index, request ->
                async(start = start) {
                    currentCoroutineContext().ensureActive()
                    val result = request()
                    // Record before the potentially suspending Main-dispatcher delivery.
                    synchronized(resultLock) { completed[index] = result }
                    if (result.isNotEmpty()) onCandidates(result)
                }
            }.awaitAll()
        }
    }
    // A provider deadline is an optional partial result; cancellation of the search itself isn't.
    currentCoroutineContext().ensureActive()
    return synchronized(resultLock) { completed.flatten() }
}

/** The shared semaphore must see both source families before slow add-ons exhaust the deadline. */
internal suspend fun <T> collectConnectedVoiceSearchSourceFamilies(
    addonRequests: List<suspend () -> List<T>>,
    serverRequests: List<suspend () -> List<T>>,
    timeoutMs: Long,
    onCandidates: suspend (List<T>) -> Unit,
): List<T> = collectCompletedVoiceSearchResults(
    requests = interleaveVoiceSearchAlternatives(listOf(addonRequests, serverRequests)),
    timeoutMs = timeoutMs,
    // Start the non-blocking requests in queue order up to their first suspension;
    // Default-dispatcher scheduling must not undo the fair semaphore admission.
    start = CoroutineStart.UNDISPATCHED,
    onCandidates = onCandidates,
)
