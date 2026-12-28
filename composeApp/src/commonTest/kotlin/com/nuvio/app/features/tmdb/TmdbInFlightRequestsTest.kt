package com.nuvio.app.features.tmdb

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TmdbInFlightRequestsTest {
    private val request = TmdbApplicationRequest("https://example.test/3/movie/1", emptyMap(), TmdbAuthMode.V3_API_KEY)

    @Test
    fun concurrentIdenticalRequestsExecuteOneTransportAndDoNotCacheAfterward() = runBlocking {
        var calls = 0
        val release = CompletableDeferred<Unit>()
        val flights = TmdbInFlightRequests()
        val load: suspend () -> String = { calls++; release.await(); "payload" }
        val requests = List(12) {
            async(start = CoroutineStart.UNDISPATCHED) { flights.get(request, load) }
        }
        release.complete(Unit)
        assertEquals(List(12) { "payload" }, requests.map { it.await() })
        assertEquals(1, calls)
        assertEquals("new", flights.get(request) { calls++; "new" })
        assertEquals(2, calls)
    }

    @Test
    fun differentCredentialsAndQueryStringsNeverShareResponse() = runBlocking {
        val flights = TmdbInFlightRequests()
        val release = CompletableDeferred<Unit>()
        val variants = listOf(
            request,
            request.copy(headers = mapOf("Authorization" to "Bearer synthetic-test")),
            request.copy(url = request.url + "?language=en-US"),
        )
        var calls = 0
        val jobs = variants.mapIndexed { index, variant ->
            async(start = CoroutineStart.UNDISPATCHED) {
                flights.get(variant) { calls++; release.await(); "$index" }
            }
        }
        release.complete(Unit)
        assertEquals(listOf("0", "1", "2"), jobs.map { it.await() })
        assertEquals(3, calls)
    }

    @Test
    fun cancellingFollowerDoesNotCancelTransportOrOtherWaiters() = runBlocking {
        var calls = 0
        val release = CompletableDeferred<Unit>()
        val flights = TmdbInFlightRequests()
        val load: suspend () -> String = { calls++; release.await(); "payload" }
        val leader = async(start = CoroutineStart.UNDISPATCHED) { flights.get(request, load) }
        val cancelled = async(start = CoroutineStart.UNDISPATCHED) { flights.get(request, load) }
        val remaining = async(start = CoroutineStart.UNDISPATCHED) { flights.get(request, load) }
        cancelled.cancelAndJoin()
        release.complete(Unit)
        assertEquals("payload", leader.await())
        assertEquals("payload", remaining.await())
        assertEquals(1, calls)
    }

    @Test
    fun cancellingLeaderLetsActiveFollowersShareOneFreshTransport() = runBlocking {
        var initialCalls = 0
        var replacementCalls = 0
        val blocked = CompletableDeferred<Unit>()
        val replacementStarted = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val flights = TmdbInFlightRequests()
        val leader = async(start = CoroutineStart.UNDISPATCHED) {
            flights.get(request) { initialCalls++; blocked.await(); "never" }
        }
        val followers = List(5) {
            async(start = CoroutineStart.UNDISPATCHED) {
                flights.get(request) { replacementCalls++; replacementStarted.complete(Unit); release.await(); "new" }
            }
        }
        leader.cancelAndJoin()
        replacementStarted.await()
        yield()
        release.complete(Unit)
        assertEquals(List(5) { "new" }, followers.map { it.await() })
        assertEquals(1, initialCalls)
        assertEquals(1, replacementCalls)
    }

    @Test
    fun capacityLimitDoesNotEvictAFlightOrBlockDistinctRequests() = runBlocking {
        var primaryCalls = 0
        var overflowCalls = 0
        val flights = TmdbInFlightRequests(maxEntries = 1)
        val release = CompletableDeferred<Unit>()
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            flights.get(request) { primaryCalls++; release.await(); "primary" }
        }
        val overflow = request.copy(url = request.url + "?different")
        assertEquals("overflow1", flights.get(overflow) { overflowCalls++; "overflow1" })
        assertEquals("overflow2", flights.get(overflow) { overflowCalls++; "overflow2" })
        val follower = async(start = CoroutineStart.UNDISPATCHED) {
            flights.get(request) { primaryCalls++; "wrong" }
        }
        release.complete(Unit)
        assertEquals("primary", first.await())
        assertEquals("primary", follower.await())
        assertEquals(1, primaryCalls)
        assertEquals(2, overflowCalls)
    }

    @Test
    fun concurrentTransportFailureIsSharedButNotRetained() = runBlocking {
        var calls = 0
        val flights = TmdbInFlightRequests()
        val release = CompletableDeferred<Unit>()
        val load: suspend () -> String = { calls++; release.await(); error("synthetic transport failure") }
        val requests = List(6) {
            async(start = CoroutineStart.UNDISPATCHED) { runCatching { flights.get(request, load) } }
        }
        release.complete(Unit)
        assertEquals(List(6) { "synthetic transport failure" }, requests.map { it.await().exceptionOrNull()?.message })
        assertEquals(1, calls)
        assertEquals("recovered", flights.get(request) { calls++; "recovered" })
        assertEquals(2, calls)
    }

    @Test
    fun failureDoesNotPoisonLaterRequest() = runBlocking {
        val flights = TmdbInFlightRequests()
        assertFailsWith<IllegalStateException> {
            flights.get(request) { error("synthetic transport failure") }
        }
        assertEquals("recovered", flights.get(request) { "recovered" })
    }
}
