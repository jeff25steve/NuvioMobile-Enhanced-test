package com.nuvio.app.features.trakt

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TraktAddonEpisodeCacheTest {
    private val store = MemoryMappingStore()
    private val requests = mutableListOf<Triple<String, Int, Int>>()
    private var nowMs = 1_800_000_000_000L
    private var unavailable = false

    @BeforeTest
    fun setUp() {
        TraktAddonEpisodeCache.clear()
        TraktAddonEpisodeCache.storage = store
        TraktAddonEpisodeCache.activeProfileId = { 1 }
        TraktAddonEpisodeCache.now = { nowMs }
        TraktAddonEpisodeCache.saveDelayMs = 0L
        TraktAddonEpisodeCache.resolver = { contentId, season, episode, _ ->
            requests += Triple(contentId, season, episode)
            when {
                unavailable -> AddonEpisodeResolution.Unavailable
                season == 1 && episode == 26 -> AddonEpisodeResolution.Mapped(
                    EpisodeMappingEntry(2, 2, title = "Kitsu title", videoId = "kitsu:45857:2"),
                )
                else -> AddonEpisodeResolution.Unchanged
            }
        }
    }

    @AfterTest
    fun tearDown() {
        TraktAddonEpisodeCache.clear()
        TraktAddonEpisodeCache.workerScope = null
        TraktAddonEpisodeCache.storage = object : TraktEpisodeMappingPayloadStore {
            override fun load(profileId: Int): String? = TraktSyncStorage.loadEpisodeMappings(profileId)
            override suspend fun save(profileId: Int, payload: String) = TraktSyncStorage.saveEpisodeMappings(profileId, payload)
        }
        TraktAddonEpisodeCache.activeProfileId = { com.nuvio.app.features.profiles.ProfileRepository.activeProfileId }
        TraktAddonEpisodeCache.now = { TraktPlatformClock.nowEpochMs() }
        TraktAddonEpisodeCache.saveDelayMs = 1_000L
        TraktAddonEpisodeCache.resolver = { contentId, season, episode, title ->
            TraktEpisodeMappingService.resolveAddonEpisode(contentId, "series", season, episode, title)
        }
    }

    @Test
    fun `mappings resolved before a restart are not resolved again`() = runCacheTest {
        TraktAddonEpisodeCache.resolve("tt12343534", 1, 26)
        TraktAddonEpisodeCache.resolve("tt12343534", 1, 24)
        awaitSaved(episodes = 2)

        TraktAddonEpisodeCache.clear()
        val mapped = TraktAddonEpisodeCache.resolve("tt12343534", 1, 26)
        val unchanged = TraktAddonEpisodeCache.resolve("tt12343534", 1, 24)

        assertEquals(listOf(Triple("tt12343534", 1, 26), Triple("tt12343534", 1, 24)), requests)
        assertEquals(
            AddonEpisodeResolution.Mapped(EpisodeMappingEntry(2, 2, title = "Kitsu title", videoId = "kitsu:45857:2")),
            mapped,
        )
        assertEquals(AddonEpisodeResolution.Unchanged, unchanged)
        assertEquals("kitsu:45857:2", TraktAddonEpisodeCache.known("tt12343534", 1, 26)?.entry?.videoId)
    }

    @Test
    fun `mappings older than thirty days are resolved again`() = runCacheTest {
        TraktAddonEpisodeCache.resolve("tt12343534", 1, 26)
        awaitSaved(episodes = 1)

        TraktAddonEpisodeCache.clear()
        nowMs += 31L * 24L * 60L * 60L * 1_000L
        TraktAddonEpisodeCache.resolve("tt12343534", 1, 26)

        assertEquals(2, requests.size)
    }

    @Test
    fun `an unavailable addon list is not remembered`() = runCacheTest {
        unavailable = true
        assertEquals(AddonEpisodeResolution.Unavailable, TraktAddonEpisodeCache.resolve("tt12343534", 1, 26))
        assertNull(TraktAddonEpisodeCache.known("tt12343534", 1, 26))

        unavailable = false
        TraktAddonEpisodeCache.resolve("tt12343534", 1, 26)

        assertEquals(2, requests.size)
        assertTrue(TraktAddonEpisodeCache.known("tt12343534", 1, 26)?.entry != null)
    }

    @Test
    fun `a late mapping cannot replace a result after cache refresh`() = runCacheTest {
        val contentId = "tt12343534"
        val firstStarted = CompletableDeferred<Unit>()
        val finishFirst = CompletableDeferred<Unit>()
        val old = AddonEpisodeResolution.Mapped(EpisodeMappingEntry(2, 1, title = "Old mapping"))
        val fresh = AddonEpisodeResolution.Mapped(EpisodeMappingEntry(2, 2, title = "Fresh mapping"))

        TraktAddonEpisodeCache.resolver = { _, _, _, _ ->
            firstStarted.complete(Unit)
            finishFirst.await()
            old
        }
        val first = async { TraktAddonEpisodeCache.resolve(contentId, 1, 26) }
        firstStarted.await()

        TraktAddonEpisodeCache.clear()
        TraktAddonEpisodeCache.resolver = { _, _, _, _ -> fresh }
        assertEquals(fresh, TraktAddonEpisodeCache.resolve(contentId, 1, 26))
        awaitSaved(episodes = 1)

        finishFirst.complete(Unit)
        assertEquals(old, first.await())
        assertEquals(fresh.entry, TraktAddonEpisodeCache.known(contentId, 1, 26)?.entry)
        assertEquals(fresh, TraktAddonEpisodeCache.resolve(contentId, 1, 26))
    }

    @Test
    fun `mappings expire in a running process without requiring a restart`() = runCacheTest {
        TraktAddonEpisodeCache.resolve("tt12343534", 1, 26)
        awaitSaved(episodes = 1)
        nowMs += 31L * 24L * 60L * 60L * 1_000L

        assertNull(TraktAddonEpisodeCache.known("tt12343534", 1, 26))
        TraktAddonEpisodeCache.resolve("tt12343534", 1, 26)
        assertEquals(2, requests.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a delayed old save cannot replace a fresh mapping after clear`() = runCacheTest {
        val delayed = DelayedMappingStore()
        TraktAddonEpisodeCache.storage = delayed
        val contentId = "tt12343534"
        val old = AddonEpisodeResolution.Mapped(EpisodeMappingEntry(2, 1, title = "Old mapping"))
        val fresh = AddonEpisodeResolution.Mapped(EpisodeMappingEntry(2, 2, title = "Fresh mapping"))

        TraktAddonEpisodeCache.resolver = { _, _, _, _ -> old }
        assertEquals(old, TraktAddonEpisodeCache.resolve(contentId, 1, 26))
        delayed.firstSaveStarted.await()

        TraktAddonEpisodeCache.clear()
        TraktAddonEpisodeCache.resolver = { _, _, _, _ -> fresh }
        assertEquals(fresh, TraktAddonEpisodeCache.resolve(contentId, 1, 26))
        runCurrent()
        // The second save has been scheduled while the first write is blocked.
        // It must not reach storage ahead of the older snapshot.
        assertFalse(delayed.secondSaveFinished.isCompleted)
        delayed.finishFirstSave.complete(Unit)
        delayed.firstSaveFinished.await()
        delayed.secondSaveFinished.await()

        val persisted = delayed.payload.orEmpty()
        assertTrue(persisted.contains("Fresh mapping"))
        assertFalse(persisted.contains("Old mapping"))
        TraktAddonEpisodeCache.clear()
        TraktAddonEpisodeCache.resolver = { _, _, _, _ -> error("Expected persisted fresh mapping") }
        assertEquals(fresh, TraktAddonEpisodeCache.resolve(contentId, 1, 26))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a delayed save cannot erase another mapping in the same generation`() = runCacheTest {
        val delayed = DelayedMappingStore()
        TraktAddonEpisodeCache.storage = delayed
        val contentId = "tt12343534"
        val first = AddonEpisodeResolution.Mapped(EpisodeMappingEntry(2, 1, title = "First mapping"))
        val second = AddonEpisodeResolution.Mapped(EpisodeMappingEntry(2, 2, title = "Second mapping"))

        TraktAddonEpisodeCache.resolver = { _, _, _, _ -> first }
        assertEquals(first, TraktAddonEpisodeCache.resolve(contentId, 1, 26))
        delayed.firstSaveStarted.await()

        TraktAddonEpisodeCache.resolver = { _, _, _, _ -> second }
        assertEquals(second, TraktAddonEpisodeCache.resolve(contentId, 1, 27))
        runCurrent()
        // The second save has been scheduled while the first write is blocked.
        // It must not reach storage ahead of the older snapshot.
        assertFalse(delayed.secondSaveFinished.isCompleted)
        delayed.finishFirstSave.complete(Unit)
        delayed.firstSaveFinished.await()
        delayed.secondSaveFinished.await()

        val persisted = delayed.payload.orEmpty()
        assertTrue(persisted.contains("First mapping"))
        assertTrue(persisted.contains("Second mapping"))
        TraktAddonEpisodeCache.clear()
        TraktAddonEpisodeCache.resolver = { _, _, _, _ -> error("Expected persisted mappings") }
        assertEquals(first, TraktAddonEpisodeCache.resolve(contentId, 1, 26))
        assertEquals(second, TraktAddonEpisodeCache.resolve(contentId, 1, 27))
    }

    private class DelayedMappingStore : TraktEpisodeMappingPayloadStore {
        val firstSaveStarted = CompletableDeferred<Unit>()
        val finishFirstSave = CompletableDeferred<Unit>()
        val firstSaveFinished = CompletableDeferred<Unit>()
        val secondSaveFinished = CompletableDeferred<Unit>()
        var payload: String? = null
            private set

        override fun load(profileId: Int): String? = payload

        override suspend fun save(profileId: Int, payload: String) {
            val first = firstSaveStarted.complete(Unit)
            if (first) finishFirstSave.await()
            this.payload = payload
            if (first) firstSaveFinished.complete(Unit) else secondSaveFinished.complete(Unit)
        }
    }

    /** All fake storage jobs belong to this test, including earlier non-delayed cases. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun runCacheTest(block: suspend TestScope.() -> Unit) = runTest {
        TraktAddonEpisodeCache.workerScope = backgroundScope
        block()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun TestScope.awaitSaved(episodes: Int) {
        withTimeout(5_000) {
            store.payloads.first { payloads ->
                payloads[1]?.split("\"contentId\"")?.size?.minus(1) == episodes
            }
        }
        // The storage flow is published before its caller releases saveMutex.
        runCurrent()
    }

    private class MemoryMappingStore : TraktEpisodeMappingPayloadStore {
        val payloads = MutableStateFlow<Map<Int, String>>(emptyMap())

        override fun load(profileId: Int): String? = payloads.value[profileId]

        override suspend fun save(profileId: Int, payload: String) {
            payloads.update { it + (profileId to payload) }
        }
    }
}
