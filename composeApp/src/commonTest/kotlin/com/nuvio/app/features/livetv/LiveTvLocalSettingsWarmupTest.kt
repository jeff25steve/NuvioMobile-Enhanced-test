package com.nuvio.app.features.livetv

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

@OptIn(ExperimentalCoroutinesApi::class)
class LiveTvLocalSettingsWarmupTest {
    private class State {
        var owner = LiveTvLocalSettingsOwner("synthetic", 1, 1)
        val generation = LiveTvRequestGeneration()
        var loaded: Pair<LiveTvLocalSettingsOwner, String>? = null
        var reads = 0
        var warmupRevoked = false
        var authRevision = 0L
        var authOpen = true
        var capturedAuthRevision = -1L
        val published = mutableListOf<String>()

        fun begin(): LiveTvLocalSettingsTicket? {
            if (warmupRevoked || !authOpen || loaded?.first == owner) return null
            capturedAuthRevision = authRevision
            return LiveTvLocalSettingsTicket(owner, generation.begin())
        }

        fun clear() {
            warmupRevoked = true
            generation.invalidate()
            loaded = null
        }

        fun synchronousReload(owner: LiveTvLocalSettingsOwner, snapshot: String) {
            this.owner = owner
            generation.invalidate()
            publish(owner, snapshot)
        }

        fun publishIfCurrent(ticket: LiveTvLocalSettingsTicket, snapshot: String) {
            if (warmupRevoked || !authOpen || capturedAuthRevision != authRevision ||
                ticket.owner != owner || !generation.isCurrent(ticket.generation)
            ) return
            if (loaded?.first != ticket.owner) publish(ticket.owner, snapshot)
        }

        private fun publish(owner: LiveTvLocalSettingsOwner, snapshot: String) {
            loaded = owner to snapshot
            published += snapshot
        }
    }

    @Test
    fun slowWarmupCannotOverwriteSynchronousProfileSelection() = runTest {
        val state = State()
        val ioDispatcher = StandardTestDispatcher(testScheduler, "settings-read")
        val stateDispatcher = StandardTestDispatcher(testScheduler, "settings-state")
        val release = CompletableDeferred<Unit>()
        val warmup = async {
            runLiveTvLocalSettingsWarmup(
                stateDispatcher,
                ioDispatcher,
                state::begin,
                read = {
                    assertSame(ioDispatcher, currentCoroutineContext()[ContinuationInterceptor])
                    state.reads++
                    release.await()
                    "old"
                },
                publishIfCurrent = state::publishIfCurrent,
            )
        }
        runCurrent()
        assertEquals(1, state.reads)
        assertNull(state.loaded)

        val nextOwner = LiveTvLocalSettingsOwner("synthetic", 2, 2)
        state.synchronousReload(nextOwner, "new")
        release.complete(Unit)
        warmup.await()

        assertEquals(listOf("new"), state.published)
        assertEquals(nextOwner to "new", state.loaded)
        assertEquals(1, state.reads) // the synchronous reload already did the work
    }

    @Test
    fun sameIndexAbaAndAccountChangeNeverRetryObsoleteStartup() = runTest {
        val state = State()
        val ioDispatcher = StandardTestDispatcher(testScheduler, "settings-read")
        val stateDispatcher = StandardTestDispatcher(testScheduler, "settings-state")
        val release = CompletableDeferred<Unit>()
        val warmup = async {
            runLiveTvLocalSettingsWarmup(
                stateDispatcher,
                ioDispatcher,
                state::begin,
                read = {
                    state.reads++
                    if (state.reads == 1) {
                        release.await()
                        "obsolete"
                    } else "fresh"
                },
                publishIfCurrent = state::publishIfCurrent,
            )
        }
        runCurrent()
        state.owner = LiveTvLocalSettingsOwner("different", 2, 2)
        state.owner = LiveTvLocalSettingsOwner("synthetic", 1, 3)
        release.complete(Unit)
        warmup.await()
        assertEquals(emptyList<String>(), state.published)
        assertNull(state.loaded)
        assertEquals(1, state.reads)
        state.synchronousReload(state.owner, "fresh")
        assertEquals(state.owner to "fresh", state.loaded)
    }

    @Test
    fun clearWhileOldIdentityRemainsDoesNotReviveAndBlocksNewStartupAdmission() = runTest {
        val state = State()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val oldOwner = state.owner
        val release = CompletableDeferred<Unit>()
        val warmup = async {
            runLiveTvLocalSettingsWarmup(
                dispatcher, dispatcher, state::begin,
                read = { state.reads++; release.await(); "old" },
                publishIfCurrent = state::publishIfCurrent,
            )
        }
        runCurrent()
        state.clear()
        assertEquals(oldOwner, state.owner) // Account cleanup wipes storage after this clear.
        release.complete(Unit)
        warmup.await()
        assertNull(state.loaded)
        assertEquals(emptyList<String>(), state.published)
        assertEquals(1, state.reads)

        runLiveTvLocalSettingsWarmup(
            dispatcher, dispatcher, state::begin,
            read = { state.reads++; "unexpected" },
            publishIfCurrent = state::publishIfCurrent,
        )
        assertEquals(1, state.reads)
        val replacement = LiveTvLocalSettingsOwner("replacement", 1, 2)
        state.synchronousReload(replacement, "new")
        assertEquals(replacement to "new", state.loaded)
    }

    @Test
    fun reservedAuthResetAndReopenCannotPublishPriorLease() = runTest {
        val state = State()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val release = CompletableDeferred<Unit>()
        val warmup = async {
            runLiveTvLocalSettingsWarmup(
                dispatcher, dispatcher, state::begin,
                read = { state.reads++; release.await(); "old" },
                publishIfCurrent = state::publishIfCurrent,
            )
        }
        runCurrent()
        state.authOpen = false
        state.authRevision++ // Durable reset reservation, even if the same session reopens.
        state.authOpen = true
        release.complete(Unit)
        warmup.await()
        assertEquals(emptyList<String>(), state.published)
        assertEquals(1, state.reads)
        assertNull(state.loaded)
    }

    @Test
    fun alreadyLoadedSettingsAreNotReadAgainAndCancellationCannotPublish() = runTest {
        val state = State()
        val dispatcher = StandardTestDispatcher(testScheduler)
        state.synchronousReload(state.owner, "current")
        runLiveTvLocalSettingsWarmup(
            dispatcher,
            dispatcher,
            state::begin,
            read = { state.reads++; "unexpected" },
            publishIfCurrent = state::publishIfCurrent,
        )
        assertEquals(0, state.reads)

        state.owner = LiveTvLocalSettingsOwner("synthetic", 3, 3)
        val release = CompletableDeferred<Unit>()
        val warmup = async {
            runLiveTvLocalSettingsWarmup(
                dispatcher,
                dispatcher,
                state::begin,
                read = { state.reads++; release.await(); "cancelled" },
                publishIfCurrent = state::publishIfCurrent,
            )
        }
        runCurrent()
        warmup.cancel()
        release.complete(Unit)
        warmup.join()
        assertEquals(listOf("current"), state.published)
    }
}
