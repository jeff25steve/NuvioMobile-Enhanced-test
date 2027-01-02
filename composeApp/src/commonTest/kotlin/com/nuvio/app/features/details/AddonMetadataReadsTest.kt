package com.nuvio.app.features.details

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AddonMetadataReadsTest {
    private fun scope(user: Int = 1, revision: Long = 1) = AddonReadScope(
        MetadataAccessOwner(user) { action -> action(); true }, revision,
    )

    @Test
    fun overlappingSurfacesReleaseNetworkCapacityWithoutRetainingFinishedWork() = runTest {
        val reads = AddonMetadataReads()
        val permits = Semaphore(4)
        val ids = List(3) { listOf("one", "two", "three", "four") }.flatten()
        var requests = 0
        val results = ids.map { id ->
            async {
                reads.read(scope(), "https://example.test/$id", "series", id) {
                    permits.withPermit {
                        requests++
                        delay(100)
                        MetaDetails(id, "series", id)
                    }
                }
            }
        }.awaitAll()
        assertEquals(ids, results.map { it?.id })
        assertEquals(4, requests, "virtual completion at $currentTime ms")
        assertEquals(100L, currentTime)
        assertNull(reads.read(scope(), "https://example.test/one", "series", "one") { null })
    }

    @Test
    fun ownershipGenerationTransportAndExplicitRefreshDoNotShareWork() = runTest {
        val reads = AddonMetadataReads()
        val pending = CompletableDeferred<Unit>()
        var count = 0
        fun fetch(s: AddonReadScope?, url: String = "u", type: String = "movie", id: String = "1") =
            async {
                reads.read(s, url, type, id) {
                    val number = ++count
                    pending.await()
                    MetaDetails(id, type, number.toString())
                }?.name
            }
        val calls = listOf(
            fetch(scope()), fetch(scope()), fetch(scope(2)), fetch(scope(revision = 2)),
            fetch(scope(), "other"), fetch(scope(), type = "series"), fetch(scope(), id = "2"),
            fetch(null), fetch(null),
        )
        runCurrent()
        pending.complete(Unit)
        assertEquals(listOf("1", "1", "2", "3", "4", "5", "6", "7", "8"), calls.awaitAll())
    }

    @Test
    fun revocationDuringTheReadDiscardsTheResultForEveryWaiter() = runTest {
        var valid = true
        val owner = MetadataAccessOwner(1) { action ->
            if (valid) action()
            valid
        }
        val reads = AddonMetadataReads()
        val request = AddonReadScope(owner, 3)
        val pending = CompletableDeferred<Unit>()
        val calls = List(3) {
            async {
                reads.read(request, "u", "movie", "1") {
                    pending.await()
                    MetaDetails("1", "movie", "old")
                }
            }
        }
        runCurrent()
        valid = false
        pending.complete(Unit)
        assertTrue(calls.awaitAll().all { it == null })
        assertNull(reads.read(request, "u", "movie", "1") { error("Revoked owner started work") })
    }

    @Test
    fun independentTitlesKeepFourConcurrentSlotsAndOneReadPerTitle() = runTest {
        val reads = AddonMetadataReads()
        val permits = Semaphore(4)
        var count = 0
        val calls = List(12) { index ->
            async {
                val id = index.toString()
                reads.read(scope(), "u/$id", "series", id) {
                    permits.withPermit {
                        count++
                        delay(100)
                        MetaDetails(id, "series", id)
                    }
                }
            }
        }
        assertEquals((0..11).map(Int::toString), calls.awaitAll().map { it?.id })
        assertEquals(12, count)
        assertEquals(300L, currentTime)
    }

    @Test
    fun cancellationDoesNotStrandOrRevokeAnotherConsumer() = runTest {
        val reads = AddonMetadataReads()
        var starts = 0
        fun fetch() = async {
            reads.read(scope(), "u", "movie", "1") {
                if (++starts == 1) awaitCancellation()
                MetaDetails("1", "movie", "replacement")
            }
        }
        val first = fetch()
        val leaving = fetch()
        val staying = fetch()
        runCurrent()
        leaving.cancelAndJoin()
        assertTrue(first.isActive)
        assertEquals(1, starts)
        first.cancelAndJoin()
        assertEquals("replacement", staying.await()?.name)
        assertEquals(2, starts)
    }
}
