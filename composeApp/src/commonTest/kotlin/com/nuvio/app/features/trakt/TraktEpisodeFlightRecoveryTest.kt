package com.nuvio.app.features.trakt

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class TraktEpisodeFlightRecoveryTest {
    private val service = TraktEpisodeMappingService
    private val episodes = listOf(EpisodeMappingEntry(1, 1, title = "Pilot"))

    @Test
    fun cancelledAddonOwnerReleasesWaiterAndAllowsRetry() = runBlocking {
        val original = service.addonEpisodesSource
        val started = CompletableDeferred<Unit>()
        var attempts = 0
        service.clearCache()
        service.addonEpisodesSource = { _, _ ->
            if (++attempts == 1) {
                started.complete(Unit)
                awaitCancellation()
            }
            episodes
        }
        try {
            val owner = async { service.getAddonEpisodes("tt9000001", "series") }
            started.await()
            val waiter = async(start = CoroutineStart.UNDISPATCHED) {
                service.getAddonEpisodes("tt9000001", "series")
            }
            try {
                owner.cancelAndJoin()
                assertEquals(emptyList(), withTimeout(1_000) { waiter.await() })
                assertEquals(episodes, service.getAddonEpisodes("tt9000001", "series"))
                assertEquals(2, attempts)
            } finally {
                waiter.cancelAndJoin()
            }
        } finally {
            service.addonEpisodesSource = original
            service.clearCache()
        }
    }

    @Test
    fun cancellingWaiterDoesNotCancelSharedOwnerOrSwallowCancellation() = runBlocking {
        val original = service.addonEpisodesSource
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var attempts = 0
        var cancelledWaiterReturned = false
        service.clearCache()
        service.addonEpisodesSource = { _, _ ->
            attempts++
            started.complete(Unit)
            release.await()
            episodes
        }
        try {
            val owner = async { service.getAddonEpisodes("tt9000005", "series") }
            started.await()
            val cancelledWaiter = async(start = CoroutineStart.UNDISPATCHED) {
                service.getAddonEpisodes("tt9000005", "series")
                cancelledWaiterReturned = true
            }
            val activeWaiter = async(start = CoroutineStart.UNDISPATCHED) {
                service.getAddonEpisodes("tt9000005", "series")
            }
            try {
                cancelledWaiter.cancelAndJoin()
                assertFalse(cancelledWaiterReturned)
                release.complete(Unit)
                assertEquals(episodes, owner.await())
                assertEquals(episodes, activeWaiter.await())
                assertEquals(1, attempts)
            } finally {
                release.complete(Unit)
                activeWaiter.cancelAndJoin()
                owner.cancelAndJoin()
            }
        } finally {
            service.addonEpisodesSource = original
            service.clearCache()
        }
    }

    @Test
    fun transientEmptyAddonEpisodesAreNotCached() = runBlocking {
        val original = service.addonEpisodesSource
        var attempts = 0
        service.clearCache()
        service.addonEpisodesSource = { _, _ -> if (++attempts == 1) emptyList() else episodes }
        try {
            assertEquals(emptyList(), service.getAddonEpisodes("tt9000002", "series"))
            assertEquals(episodes, service.getAddonEpisodes("tt9000002", "series"))
            assertEquals(episodes, service.getAddonEpisodes("tt9000002", "series"))
            assertEquals(2, attempts)
        } finally {
            service.addonEpisodesSource = original
            service.clearCache()
        }
    }

    @Test
    fun cancelledTraktRequestReleasesWaiterAndAllowsRetry() = runBlocking {
        val originalAddon = service.addonEpisodesSource
        val originalHeaders = service.traktHeaders
        val originalGet = service.traktGet
        val started = CompletableDeferred<Unit>()
        var attempts = 0
        service.clearCache()
        service.addonEpisodesSource = { _, _ -> episodes }
        service.traktHeaders = { emptyMap() }
        service.traktGet = { _, _ ->
            if (++attempts == 1) {
                started.complete(Unit)
                awaitCancellation()
            }
            """[{"number":1,"episodes":[{"season":1,"number":1,"title":"Pilot"}]}]"""
        }
        try {
            val owner = async { service.resolveAddonEpisode("tt9000004", "series", 1, 1) }
            started.await()
            val waiter = async(start = CoroutineStart.UNDISPATCHED) {
                service.resolveAddonEpisode("tt9000004", "series", 1, 1)
            }
            try {
                owner.cancelAndJoin()
                assertEquals(AddonEpisodeResolution.Unavailable, withTimeout(1_000) { waiter.await() })
                assertEquals(AddonEpisodeResolution.Unchanged, service.resolveAddonEpisode("tt9000004", "series", 1, 1))
                assertEquals(2, attempts)
            } finally {
                waiter.cancelAndJoin()
            }
        } finally {
            service.addonEpisodesSource = originalAddon
            service.traktHeaders = originalHeaders
            service.traktGet = originalGet
            service.clearCache()
        }
    }

    @Test
    fun unavailableTraktHeadersReleaseWaiterAndAllowRetry() = runBlocking {
        val originalAddon = service.addonEpisodesSource
        val originalHeaders = service.traktHeaders
        val originalGet = service.traktGet
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var attempts = 0
        service.clearCache()
        service.addonEpisodesSource = { _, _ -> episodes }
        service.traktHeaders = {
            if (++attempts == 1) {
                started.complete(Unit)
                release.await()
                null
            } else emptyMap()
        }
        service.traktGet = { _, _ -> """[{"number":1,"episodes":[{"season":1,"number":1,"title":"Pilot"}]}]""" }
        try {
            val owner = async { service.resolveAddonEpisode("tt9000003", "series", 1, 1) }
            started.await()
            val waiter = async(start = CoroutineStart.UNDISPATCHED) {
                service.resolveAddonEpisode("tt9000003", "series", 1, 1)
            }
            try {
                release.complete(Unit)
                assertEquals(AddonEpisodeResolution.Unavailable, owner.await())
                assertEquals(AddonEpisodeResolution.Unavailable, withTimeout(1_000) { waiter.await() })
                assertEquals(AddonEpisodeResolution.Unchanged, service.resolveAddonEpisode("tt9000003", "series", 1, 1))
                assertEquals(2, attempts)
            } finally {
                release.complete(Unit)
                waiter.cancelAndJoin()
            }
        } finally {
            service.addonEpisodesSource = originalAddon
            service.traktHeaders = originalHeaders
            service.traktGet = originalGet
            service.clearCache()
        }
    }
}
