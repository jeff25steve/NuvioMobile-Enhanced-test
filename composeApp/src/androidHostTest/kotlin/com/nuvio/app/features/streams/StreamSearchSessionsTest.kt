package com.nuvio.app.features.streams

import android.app.Application
import com.nuvio.app.features.servers.ServerStreamSource
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.plugins.PluginRepositoryItem
import com.nuvio.app.features.plugins.PluginScraper
import com.nuvio.app.features.usenet.UsenetSourceConfiguration
import com.nuvio.app.features.usenet.UsenetStreamSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StreamSearchSessionsTest {
    private var loads = 0
    private val profiles = ProfileSettingsOwnership(PROFILE)
    private var profileId = PROFILE
    private var account = "account-a"
    private var row = "row-a"
    private var resolver: Any? = null
    private val ownerChanges = MutableStateFlow(0)

    @Before
    fun reset() = runBlocking {
        StreamSearchSessions.clear()
        loads = 0
        check(profiles.finishSelection(profiles.beginSelection(PROFILE) {}))
    }

    private fun owner(): OwnedStreamSearch {
        val lease = checkNotNull(profiles.capture(profileId))
        val expectedAccount = account
        val expectedRow = row
        val expectedResolver = resolver
        val metadataOwner = MetadataAccessOwner(Triple(lease, expectedAccount, expectedRow)) { action ->
            profiles.runIfCurrent(lease) {
                if (account != expectedAccount || row != expectedRow) false
                else { action(); true }
            } == true
        }
        return OwnedStreamSearch(StreamSearchAuthority(
            lease.profileId, metadataOwner, expectedResolver, ownerChanges.map { Unit },
        ) { action -> if (resolver !== expectedResolver) false else { action(); true } }, cacheCheckCredential = null)
    }

    private fun switchOwner(nextProfile: Int = profileId) {
        val next = profiles.beginSelection(nextProfile) {}
        profileId = nextProfile
        account += "-next"
        row += "-next"
        check(profiles.finishSelection(next))
        ownerChanges.value++
    }

    @Test
    fun aSecondSearchForTheSameEpisodeReusesTheResults() = runBlocking {
        val first = StreamSearchSessions.search(owner(), targets(), forceRefresh = false).toList()
        val second = StreamSearchSessions.search(owner(), targets(), forceRefresh = false).toList()

        assertEquals(1, loads)
        assertEquals(first, second)
    }

    @Test
    fun forceRefreshStartsANewSearch() = runBlocking {
        StreamSearchSessions.search(owner(), targets(), forceRefresh = false).toList()
        StreamSearchSessions.search(owner(), targets(), forceRefresh = true).toList()

        assertEquals(2, loads)
    }

    @Test
    fun anotherEpisodeIsASeparateSearch() = runBlocking {
        StreamSearchSessions.search(owner(), targets(episode = 1), forceRefresh = false).toList()
        StreamSearchSessions.search(owner(), targets(episode = 2), forceRefresh = false).toList()

        assertEquals(2, loads)
    }

    @Test
    fun anotherProfileIsASeparateSearch() = runBlocking {
        StreamSearchSessions.search(owner(), targets(), forceRefresh = false).toList()
        switchOwner(PROFILE + 1)
        StreamSearchSessions.search(owner(), targets(), forceRefresh = false).toList()

        assertEquals(2, loads)
    }

    @Test
    fun aChangedSourceSetupIsASeparateSearch() = runBlocking {
        StreamSearchSessions.search(owner(), targets(), forceRefresh = false).toList()
        StreamSearchSessions.search(owner(), targets(sourceId = "server:other"), forceRefresh = false).toList()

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
            val first = StreamSearchSessions.search(owner(), request, forceRefresh = false).toList()
            assertEquals(0, (first.single() as StreamLoadCompletion.Addon).group.streams.size)
            StreamSearchSessions.search(owner(), request, forceRefresh = false).toList()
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

    @Test
    fun differentConsumersShareOneInFlightSearchAndCompletedResult() = runBlocking {
        val loads = AtomicInteger()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val request = StreamSearchTargets(
            type = "series", videoId = "shared", season = 1, episode = 2,
            streamAddons = emptyList(),
            serverSources = listOf(ServerStreamSource("server:test", "Server", false) {
                loads.incrementAndGet()
                entered.complete(Unit)
                release.await()
                listOf(StreamItem(url = "https://example.test/episode.mkv", addonName = "Server", addonId = "server:test"))
            }),
            pluginProviderGroups = emptyList(), parentMetaId = "show-a",
        )
        val first = async { StreamSearchSessions.search(owner(), request, forceRefresh = false).toList() }
        try {
            withTimeout(5_000) {
                entered.await()
                val player = async(start = CoroutineStart.UNDISPATCHED) { StreamSearchSessions.search(owner(), request, forceRefresh = false,
                    allowPluginScrapingDuringPlayback = true).toList() }
                release.complete(Unit)
                val firstRows = first.await()
                assertEquals(firstRows, player.await())
                assertEquals(firstRows, StreamSearchSessions.search(owner(), request, forceRefresh = false).toList())
                assertEquals(1, loads.get())
            }
        } finally {
            release.complete(Unit)
            first.cancel()
        }
    }

    @Test
    fun staleSameIndexOwnerCannotStartOrEvictReplacementSearch() = runBlocking {
        val previous = owner()
        switchOwner()
        assertTrue(StreamSearchSessions.search(previous, targets(), forceRefresh = false).toList().isEmpty())
        assertEquals(0, loads)
        val current = owner()
        val rows = StreamSearchSessions.search(current, targets(), forceRefresh = false).toList()
        assertTrue(StreamSearchSessions.search(previous, targets(), forceRefresh = true).toList().isEmpty())
        assertEquals(rows, StreamSearchSessions.search(owner(), targets(), forceRefresh = false).toList())
        assertEquals(1, loads)
    }

    @Test
    fun sameVideoIdDifferentTypedParentAndCredentialAreSeparateSearches() = runBlocking {
        StreamSearchSessions.search(owner(), targets(parent = "show-a"), forceRefresh = false).toList()
        StreamSearchSessions.search(owner(), targets(parent = "show-b"), forceRefresh = false).toList()
        StreamSearchSessions.search(owner(), targets(parent = "show-b", parentType = "movie"), forceRefresh = false).toList()
        val old = owner()
        resolver = Any()
        ownerChanges.value++
        assertTrue(StreamSearchSessions.search(old, targets(parent = "show-b", parentType = "movie"), forceRefresh = false).toList().isEmpty())
        StreamSearchSessions.search(owner(), targets(parent = "show-b", parentType = "movie"), forceRefresh = false).toList()
        assertEquals(4, loads)
    }

    @Test
    fun revokedOwnerCancelsInFlightProviderAndCannotPublishLateRows() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val attempts = AtomicInteger()
        val request = StreamSearchTargets(
            type = "series", videoId = "shared", season = 1, episode = 2,
            streamAddons = emptyList(), pluginProviderGroups = emptyList(),
            serverSources = listOf(ServerStreamSource("server:test", "Server", false) {
                if (attempts.incrementAndGet() == 1) {
                    entered.complete(Unit)
                    try {
                        CompletableDeferred<Unit>().await()
                    } finally {
                        cancelled.complete(Unit)
                    }
                }
                listOf(StreamItem(url = "https://example.test/current", addonName = "Server", addonId = "server:test"))
            }),
            parentMetaId = "show-a",
        )
        val old = owner()
        val search = async { StreamSearchSessions.search(old, request, forceRefresh = false).toList() }
        try {
            withTimeout(5_000) {
                entered.await()
                switchOwner()
                cancelled.await()
                assertTrue(search.await().isEmpty())
                val current = StreamSearchSessions.search(owner(), request, forceRefresh = false).toList()
                assertEquals(1, current.size)
                assertEquals(2, attempts.get())
            }
        } finally {
            search.cancel()
            StreamSearchSessions.clear()
        }
    }

    @Test
    fun equivalentServerSnapshotRevisionSharesButChangedRevisionFetchesAgain() = runBlocking {
        StreamSearchSessions.search(owner(), targets(sourceRevision = 1), forceRefresh = false).toList()
        StreamSearchSessions.search(owner(), targets(sourceRevision = 1), forceRefresh = false).toList()
        assertEquals(1, loads)
        StreamSearchSessions.search(owner(), targets(sourceRevision = 2), forceRefresh = false).toList()
        assertEquals(2, loads)
    }

    @Test
    fun sourceInstanceTokensAreStableButReplacementSnapshotsInvalidateWithoutRawKeys() {
        val manifest = AddonManifest("addon", "Addon", "", "1", resources = emptyList(), types = listOf("series"),
            transportUrl = "https://example.test/private?token=synthetic-secret")
        val scraper = PluginScraper("scraper", "https://example.test/plugin", "Plugin", "", "1", "main.js",
            listOf("series"), enabled = true, manifestEnabled = true, code = "synthetic")
        val config = UsenetSourceConfiguration()
        fun targets(a: AddonManifest = manifest, p: PluginScraper = scraper, u: UsenetSourceConfiguration = config) =
            StreamSearchTargets(
                type = "series", videoId = "episode", season = 1, episode = 2,
                streamAddons = listOf(InstalledStreamAddonTarget("Addon", "addon:opaque", a)),
                serverSources = emptyList(),
                pluginProviderGroups = listOf(PluginProviderGroup("plugin:scraper", "Plugin", listOf(p))),
                usenetSource = UsenetStreamSource(u, "series", "episode", 1, 2),
            )
        val first = targets().sourceConfiguration
        assertEquals(first, targets().sourceConfiguration)
        assertNotEquals(first, targets(a = manifest.copy()).sourceConfiguration)
        assertNotEquals(first, targets(p = scraper.copy()).sourceConfiguration)
        assertNotEquals(first, targets(u = config.copy()).sourceConfiguration)
        assertFalse(first.toString().contains("synthetic-secret"))
    }


    @Test
    fun obsoleteConfigurationCannotStartOrEvictCurrentInFlightSearch() = runBlocking {
        val revisions = MutableStateFlow(Any())
        val oldVersion = revisions.value
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val oldLoads = AtomicInteger()
        val currentLoads = AtomicInteger()
        fun request(version: Any, sourceId: String, load: suspend () -> List<StreamItem>) = StreamSearchTargets(
            type = "series", videoId = "shared", season = 1, episode = 2,
            streamAddons = emptyList(), pluginProviderGroups = emptyList(),
            serverSources = listOf(ServerStreamSource(sourceId, "Server", false, loader = load)),
            parentMetaId = "show-a",
            sourceVersion = StreamSearchSourceConfiguration(listOf(version), emptyList(), 0, emptyList(), null),
            configurationChanges = revisions.map { Unit },
            isConfigurationCurrent = { revisions.value === version },
        )
        val obsolete = request(oldVersion, "server:old") { oldLoads.incrementAndGet(); emptyList() }
        val queued = StreamSearchSessions.search(owner(), obsolete, forceRefresh = true)
        val currentVersion = Any()
        revisions.value = currentVersion
        val current = request(currentVersion, "server:current") {
            currentLoads.incrementAndGet()
            entered.complete(Unit)
            release.await()
            listOf(StreamItem(url = "https://example.test/current", addonName = "Server", addonId = "server:current"))
        }
        val search = async { StreamSearchSessions.search(owner(), current, forceRefresh = false).toList() }
        try {
            withTimeout(5_000) {
                entered.await()
                assertTrue(queued.toList().isEmpty())
                assertEquals(0, oldLoads.get())
                release.complete(Unit)
                val rows = search.await()
                assertEquals(1, rows.size)
                assertEquals(rows, StreamSearchSessions.search(owner(), current, forceRefresh = false).toList())
                assertEquals(1, currentLoads.get())
            }
        } finally {
            release.complete(Unit)
            search.cancel()
            StreamSearchSessions.clear()
        }
    }

    @Test
    fun actualPresentationRenameInvalidatesButHarmlessStatusAndEquivalentManifestRetain() {
        val manifest = AddonManifest("addon", "Addon", "", "1", resources = emptyList(), types = listOf("series"),
            transportUrl = "https://example.test/private?token=synthetic-secret")
        val original = ManagedAddon(manifest.transportUrl, manifest)
        val harmless = original.copy(isRefreshing = true, manifest = manifest.copy()).withStableStreamSearchIdentityFrom(original)
        assertTrue(harmless.manifest === manifest)
        assertTrue(harmless.streamSearchPresentationToken === original.streamSearchPresentationToken)
        val renamed = harmless.copy(userSetName = "Renamed").withStableStreamSearchIdentityFrom(harmless)
        assertFalse(renamed.streamSearchPresentationToken === original.streamSearchPresentationToken)
        val repo = PluginRepositoryItem("https://example.test/plugin", "Provider")
        val status = repo.copy(isRefreshing = true).withStableStreamSearchIdentityFrom(repo)
        assertTrue(status.streamSearchPresentationToken === repo.streamSearchPresentationToken)
        val renamedRepo = status.copy(name = "Renamed provider").withStableStreamSearchIdentityFrom(status)
        assertFalse(renamedRepo.streamSearchPresentationToken === repo.streamSearchPresentationToken)
    }

    private fun targets(episode: Int = 1, sourceId: String = "server:test",
        parent: String = "show-a", parentType: String = "series", sourceRevision: Int = 0) = StreamSearchTargets(
        type = "series",
        videoId = "tt2026:1:$episode",
        season = 1,
        episode = episode,
        streamAddons = emptyList(),
        serverSources = listOf(
            ServerStreamSource(addonId = sourceId, addonName = "Server", preferred = false, sourceRevision = sourceRevision) {
                loads++
                listOf(StreamItem(name = "1080p", url = "https://example.com/$episode.mkv", addonName = "Server", addonId = sourceId))
            },
        ),
        pluginProviderGroups = emptyList(),
        parentMetaId = parent,
        parentMetaType = parentType,
    )

    private companion object {
        const val PROFILE = 1
    }
}
