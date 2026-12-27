package com.nuvio.app.features.streams

import android.app.Application
import com.nuvio.app.features.servers.ServerStreamSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StreamSearchSessionsTest {
    private var loads = 0

    @Before
    fun reset() = runBlocking {
        StreamSearchSessions.clear()
        loads = 0
    }

    @Test
    fun aSecondSearchForTheSameEpisodeReusesTheResults() = runBlocking {
        val first = StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()
        val second = StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()

        assertEquals(1, loads)
        assertEquals(first, second)
    }

    @Test
    fun forceRefreshStartsANewSearch() = runBlocking {
        StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()
        StreamSearchSessions.search(PROFILE, targets(), forceRefresh = true).toList()

        assertEquals(2, loads)
    }

    @Test
    fun anotherEpisodeIsASeparateSearch() = runBlocking {
        StreamSearchSessions.search(PROFILE, targets(episode = 1), forceRefresh = false).toList()
        StreamSearchSessions.search(PROFILE, targets(episode = 2), forceRefresh = false).toList()

        assertEquals(2, loads)
    }

    @Test
    fun anotherProfileIsASeparateSearch() = runBlocking {
        StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()
        StreamSearchSessions.search(PROFILE + 1, targets(), forceRefresh = false).toList()

        assertEquals(2, loads)
    }

    @Test
    fun aChangedSourceSetupIsASeparateSearch() = runBlocking {
        StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()
        StreamSearchSessions.search(PROFILE, targets(sourceId = "server:other"), forceRefresh = false).toList()

        assertEquals(2, loads)
    }

    @Test
    fun immediateRetryAfterEmptyResultFetchesAgain() = runBlocking {
        // An unconfined collector can begin the retry before the session's terminal
        // StateFlow update returns. No delay or force refresh should be necessary.
        val attempts = AtomicInteger()
        val loading = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val request = StreamSearchTargets(
            type = "series",
            videoId = "tt2026:1:1",
            season = 1,
            episode = 1,
            streamAddons = emptyList(),
            serverSources = listOf(ServerStreamSource("server:test", "Server", false) {
                if (attempts.incrementAndGet() == 1) {
                    loading.complete(Unit)
                    release.await()
                    emptyList()
                } else {
                    listOf(StreamItem(name = "1080p", addonId = "server:test", addonName = "Server"))
                }
            }),
            pluginProviderGroups = emptyList(),
        )
        val search = async(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            val first = StreamSearchSessions.search(PROFILE, request, forceRefresh = false).toList()
            assertEquals(0, (first.single() as StreamLoadCompletion.Addon).group.streams.size)
            StreamSearchSessions.search(PROFILE, request, forceRefresh = false).toList()
        }
        try {
            withTimeout(5_000) {
                loading.await()
                release.complete(Unit)
                val second = search.await()
                assertEquals(2, attempts.get())
                assertEquals(1, (second.single() as StreamLoadCompletion.Addon).group.streams.size)
            }
        } finally {
            release.complete(Unit)
            search.cancel()
        }
    }

    private fun targets(episode: Int = 1, sourceId: String = "server:test") = StreamSearchTargets(
        type = "series",
        videoId = "tt2026:1:$episode",
        season = 1,
        episode = episode,
        streamAddons = emptyList(),
        serverSources = listOf(
            ServerStreamSource(addonId = sourceId, addonName = "Server", preferred = false) {
                loads++
                listOf(StreamItem(name = "1080p", url = "https://example.com/$episode.mkv", addonName = "Server", addonId = sourceId))
            },
        ),
        pluginProviderGroups = emptyList(),
    )

    private companion object {
        const val PROFILE = 1
    }
}
