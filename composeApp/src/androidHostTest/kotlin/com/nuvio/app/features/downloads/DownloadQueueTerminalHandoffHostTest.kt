package com.nuvio.app.features.downloads

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadQueueTerminalHandoffHostTest {
    private val ownerA = DownloadProfileOwner(1, "account", "a")
    private val ownerB = DownloadProfileOwner(2, "account", "b")

    private fun item(id: String, createdAt: Long, show: String? = null, episode: Int? = null) =
        DownloadItem(
            id = id,
            contentType = if (episode == null) "movie" else "series",
            parentMetaId = show ?: id,
            parentMetaType = if (episode == null) "movie" else "series",
            videoId = id,
            title = id,
            seasonNumber = episode?.let { 1 },
            episodeNumber = episode,
            streamTitle = "stream",
            providerName = "provider",
            sourceUrl = "https://example.test/video.mkv",
            fileName = "$id.mkv",
            status = DownloadStatus.Queued,
            createdAtEpochMs = createdAt,
            updatedAtEpochMs = createdAt,
        )

    @Test
    fun terminalHandoffFillsVacatedSlotButNotOtherwiseBlockedShow() {
        val gate = DownloadQueueDrainGate()
        val policy = DownloadQueuePolicy(3, 1, 1, true)
        val rows = listOf(
            item("a-1", 1, "a", 1).copy(status = DownloadStatus.Downloading),
            item("a-2", 2, "a", 2),
            item("b-1", 3, "b", 1),
            item("movie", 4).copy(status = DownloadStatus.Downloading),
        ).toMutableList()
        val key = DownloadOperationKey(ownerA, "a-1")
        val operations = mutableMapOf(key to 1L)
        val handles = mutableMapOf(key to Any())
        val started = mutableListOf<String>()
        completeOwnedDownloadOperation(key, 1L, operations, handles, {
            rows[0] = rows[0].copy(status = DownloadStatus.Completed)
            true
        }) { requested ->
            assertFalse(key in operations)
            assertFalse(key in handles)
            gate.request(requested, { it == ownerA }) {
                val next = policy.nextToStart(rows) ?: error("No eligible download")
                started += next.id
                rows[rows.indexOf(next)] = next.copy(status = DownloadStatus.Downloading)
                assertEquals(null, policy.nextToStart(rows))
            }
        }
        assertEquals(listOf("a-2"), started)
    }

    @Test
    fun synchronousTerminalBurstsAreIterativeAndPreserveOrdering() {
        val policy = DownloadQueuePolicy(1, 1, 1, true)
        val gate = DownloadQueueDrainGate()
        val operations = mutableMapOf<DownloadOperationKey, Long>()
        val handles = mutableMapOf<DownloadOperationKey, Any>()
        val rows = List(1_024) { item("episode-$it", it.toLong(), "a", it + 1) }.toMutableList()
        val started = mutableListOf<String>()
        var depth = 0
        var maxDepth = 0
        var generation = 0L
        lateinit var request: (DownloadProfileOwner) -> Unit
        request = { owner ->
            gate.request(owner, { it == ownerA }) {
                depth++
                maxDepth = maxOf(depth, maxDepth)
                try {
                    val next = policy.nextToStart(rows)
                    if (next != null) {
                        val index = rows.indexOf(next)
                        rows[index] = next.copy(status = DownloadStatus.Downloading)
                        started += next.id
                        val key = DownloadOperationKey(owner, next.id)
                        val currentGeneration = ++generation
                        operations[key] = currentGeneration
                        handles[key] = Any()
                        completeOwnedDownloadOperation(key, currentGeneration, operations, handles, {
                            rows[index] = rows[index].copy(
                                status = if (currentGeneration % 2L == 0L) DownloadStatus.Completed else DownloadStatus.Failed,
                            )
                            true
                        }, request)
                    }
                } finally {
                    depth--
                }
            }
        }
        request(ownerA)
        assertEquals(List(1_024) { "episode-$it" }, started)
        assertEquals(1, maxDepth)
        assertTrue(operations.isEmpty())
        assertTrue(handles.isEmpty())
        assertTrue(rows.none { it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued })
    }

    @Test
    fun staleAndUnchangedTerminalCallbacksCannotRetireOrWakeNewGeneration() {
        val key = DownloadOperationKey(ownerA, "episode")
        val operations = mutableMapOf(key to 2L)
        val currentHandle = Any()
        val handles = mutableMapOf(key to currentHandle)
        var requests = 0
        completeOwnedDownloadOperation(key, 1L, operations, handles, { error("Stale callback") }) {
            requests++
        }
        assertEquals(2L, operations[key])
        assertEquals(currentHandle, handles[key])
        completeOwnedDownloadOperation(key, 2L, operations, handles, { false }) { requests++ }
        assertTrue(operations.isEmpty())
        assertTrue(handles.isEmpty())
        assertEquals(0, requests)
    }

    @Test
    fun replacementDuringTerminalUpdateDoesNotRetireNewHandle() {
        val key = DownloadOperationKey(ownerA, "episode")
        val operations = mutableMapOf(key to 1L)
        val replacement = Any()
        val handles = mutableMapOf(key to Any())
        completeOwnedDownloadOperation(key, 1L, operations, handles, {
            operations[key] = 2L
            handles[key] = replacement
            true
        }) { assertEquals(ownerA, it) }
        assertEquals(2L, operations[key])
        assertEquals(replacement, handles[key])
    }

    @Test
    fun currentOwnerSupersedesPendingRetiredOwnerWithoutReentrancy() {
        val gate = DownloadQueueDrainGate()
        var owner = ownerA
        val drained = mutableListOf<DownloadProfileOwner>()
        lateinit var request: (DownloadProfileOwner) -> Unit
        request = { requested ->
            gate.request(requested, { it == owner }) {
                drained += it
                if (it == ownerA) {
                    request(ownerA)
                    owner = ownerB
                    request(ownerB)
                    request(ownerA)
                }
            }
        }
        request(ownerA)
        assertEquals(listOf(ownerA, ownerB), drained)
    }

    @Test
    fun failedDrainReleasesGateAndTerminalFailureRetiresExactOperation() {
        val gate = DownloadQueueDrainGate()
        assertFailsWith<IllegalStateException> {
            gate.request(ownerA, { true }) { error("fixture") }
        }
        var drained = false
        gate.request(ownerA, { true }) { drained = true }
        assertTrue(drained)
        val key = DownloadOperationKey(ownerA, "episode")
        val operations = mutableMapOf(key to 1L)
        val handles = mutableMapOf(key to Any())
        assertFailsWith<IllegalStateException> {
            completeOwnedDownloadOperation(key, 1L, operations, handles, { error("storage") }) {
                error("Uncommitted update must not drain")
            }
        }
        assertTrue(operations.isEmpty())
        assertTrue(handles.isEmpty())
    }

    @Test
    fun concurrentRequestWhileDrainingCannotLoseTheExitWakeup() {
        repeat(32) {
            val gate = DownloadQueueDrainGate()
            val entered = CountDownLatch(1)
            val requested = CountDownLatch(1)
            val passes = AtomicInteger()
            val concurrent = AtomicInteger()
            val maxConcurrent = AtomicInteger()
            val worker = thread {
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                gate.request(ownerA, { true }) { error("Concurrent drain must coalesce") }
                requested.countDown()
            }
            gate.request(ownerA, { true }) {
                val count = concurrent.incrementAndGet()
                maxConcurrent.updateAndGet { previous -> maxOf(previous, count) }
                try {
                    if (passes.incrementAndGet() == 1) {
                        entered.countDown()
                        assertTrue(requested.await(5, TimeUnit.SECONDS))
                    }
                } finally {
                    concurrent.decrementAndGet()
                }
            }
            worker.join(5_000)
            assertFalse(worker.isAlive)
            assertEquals(2, passes.get())
            assertEquals(1, maxConcurrent.get())
            gate.request(ownerA, { true }) { passes.incrementAndGet() }
            assertEquals(3, passes.get())
        }
    }

    @Test
    fun conflatedNativeProgressStillCommitsTheExactQueuedTerminalState() = runBlocking {
        for (terminal in listOf(DownloadStatus.Completed, DownloadStatus.Failed)) {
            val key = DownloadOperationKey(ownerA, "episode")
            val operations = mutableMapOf(key to 1L)
            val handles = mutableMapOf(key to Any())
            val states = MutableStateFlow(DownloadStatus.Queued)
            var row = item("episode", 1)
            var wakes = 0
            val observed = mutableListOf<DownloadStatus>()
            val observer = launch(start = CoroutineStart.UNDISPATCHED) {
                states.takeWhile { status ->
                    observed += status
                    if (status == terminal) {
                        repeat(2) {
                            completeOwnedDownloadOperation(key, 1L, operations, handles, {
                                if (row.isActive) {
                                    row = row.copy(status = status)
                                    true
                                } else false
                            }) { wakes++ }
                        }
                    }
                    status == DownloadStatus.Queued || status == DownloadStatus.Downloading
                }.collect()
            }
            // StateFlow, as used in the actual Android transfer observer, conflates intermediate
            // writes before the main dispatcher resumes the collector.
            states.value = DownloadStatus.Downloading
            states.value = terminal
            observer.join()
            assertEquals(listOf(DownloadStatus.Queued, terminal), observed)
            assertEquals(terminal, row.status)
            assertEquals(1, wakes)
            assertTrue(operations.isEmpty())
            assertTrue(handles.isEmpty())
        }
    }
}
