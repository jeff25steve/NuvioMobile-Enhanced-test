package com.nuvio.app.features.downloads

import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BatchSourceWorkersHostTest {
    @Test
    fun twoThousandEpisodesUseOnlyTwoJobsAndExactlyOneRequestEach() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val permits = Semaphore(2)
        val jobs = mutableSetOf<Job>()
        val requested = mutableListOf<Int>()
        var inFlight = 0
        var maxInFlight = 0
        forEachBoundedBatchSource((0 until 2_000).toList(), 2, permits, dispatcher, { true }) { episode ->
            jobs += currentCoroutineContext()[Job]!!
            requested += episode
            maxInFlight = maxOf(maxInFlight, ++inFlight)
            delay(1)
            inFlight--
        }
        assertEquals(2, jobs.size)
        assertEquals(2, maxInFlight)
        assertEquals(0, inFlight)
        assertEquals((0 until 2_000).toList(), requested)
    }

    @Test
    fun differentSeasonWorkersShareGlobalPermitsWithoutWaitingForEntireOlderSeason() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val permits = Semaphore(2)
        val order = mutableListOf<String>()
        var inFlight = 0
        var peak = 0
        suspend fun request(episode: String) {
            order += episode
            peak = maxOf(peak, ++inFlight)
            delay(1)
            inFlight--
        }
        val a = launch {
            forEachBoundedBatchSource(List(100) { "a-$it" }, 2, permits, dispatcher, { true }, ::request)
        }
        runCurrent()
        val b = launch {
            forEachBoundedBatchSource(List(3) { "b-$it" }, 2, permits, dispatcher, { true }, ::request)
        }
        a.join()
        b.join()
        assertEquals(2, peak)
        assertEquals(103, order.size)
        assertEquals(103, order.toSet().size)
        assertTrue(order.indexOf("b-0") < order.indexOf("a-99"))
        assertEquals(List(100) { "a-$it" }, order.filter { it.startsWith("a-") })
        assertEquals(List(3) { "b-$it" }, order.filter { it.startsWith("b-") })
    }

    @Test
    fun retiredPlanOrOwnerStartsNothingAfterWaitingForPermit() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val permits = Semaphore(2)
        permits.acquire()
        permits.acquire()
        var current = true
        var requests = 0
        val job = launch {
            forEachBoundedBatchSource(List(2_000) { it }, 2, permits, dispatcher, { current }) {
                requests++
            }
        }
        runCurrent()
        current = false
        permits.release()
        permits.release()
        job.join()
        assertEquals(0, requests)
        assertEquals(2, permits.availablePermits)
    }

    @Test
    fun cancelledPlanRetiresWorkersAndAllUnstartedEpisodes() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val permits = Semaphore(2)
        var requests = 0
        var finished = 0
        val job = launch {
            forEachBoundedBatchSource(List(2_000) { it }, 2, permits, dispatcher, { true }) {
                requests++
                try {
                    awaitCancellation()
                } finally {
                    finished++
                }
            }
        }
        runCurrent()
        assertEquals(2, requests)
        job.cancelAndJoin()
        assertEquals(2, finished)
        assertEquals(2, permits.availablePermits)
    }

    private data class Row(val episode: Int, val status: String)
    @Test
    fun actualResultsCopyOnceButFinallyNoOpRetainsExactListAcrossLargeSeason() {
        var rows: List<Row> = List(2_000) { Row(it, "loading") }
        var actualCopies = 0
        var noOpCopies = 0
        repeat(2_000) { episode ->
            val updated = updateBatchMatchingItems(rows, { it.episode == episode }) { it.copy(status = "ready") }
            if (updated !== rows) actualCopies++
            rows = updated
            val noOp = updateBatchMatchingItems(rows, { it.episode == episode }) {
                if (it.status == "loading") it.copy(status = "unavailable") else it
            }
            if (noOp !== rows) noOpCopies++
            rows = noOp
        }
        assertEquals(2_000, actualCopies)
        assertEquals(0, noOpCopies)
        assertTrue(rows.all { it.status == "ready" })
    }

    @Test
    fun matchingDuplicatesPreserveOrderAndEqualReplacementIsExactNoOp() {
        val original = listOf(Row(1, "loading"), Row(2, "ready"), Row(1, "loading"))
        val changed = updateBatchMatchingItems(original, { it.episode == 1 }) { it.copy(status = "unavailable") }
        assertEquals(listOf(Row(1, "unavailable"), Row(2, "ready"), Row(1, "unavailable")), changed)
        assertSame(original[1], changed[1])
        assertSame(changed, updateBatchMatchingItems(changed, { it.episode == 1 }) { it.copy() })
        assertSame(changed, updateBatchMatchingItems(changed, { it.episode == 99 }) { error("no match") })
    }

    @Test
    fun planOwnerRejectsSameIndexReloadReplacementAndAccountSwitch() {
        val owner = BatchSourceOwnerStamp(1, "profile-a", "account-a", 7L)
        assertTrue(owner.matches(1, "profile-a", "account-a", 7L))
        assertFalse(owner.matches(1, "profile-a", "account-a", 8L))
        assertFalse(owner.matches(1, "profile-b", "account-a", 7L))
        assertFalse(owner.matches(1, "profile-a", "account-b", 7L))
        assertFalse(owner.matches(2, "profile-a", "account-a", 7L))
    }
}
