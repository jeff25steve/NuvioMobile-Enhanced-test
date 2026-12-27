package com.nuvio.app.features.cloud

import com.nuvio.app.features.debrid.DebridProvider
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridServiceCredential
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CloudLibraryStoreTest {
    @Test
    fun `refresh keeps separate WebDAV connection identities even when credentials match`() = runBlocking {
        val firstConnection = DebridProvider(
            id = "webdav-first",
            displayName = "First NAS",
            shortName = "First NAS",
            visibleInUi = false,
            capabilities = setOf(DebridProviderCapability.CloudLibrary),
        )
        val secondConnection = DebridProvider(
            id = "webdav-second",
            displayName = "Second NAS",
            shortName = "Second NAS",
            visibleInUi = false,
            capabilities = setOf(DebridProviderCapability.CloudLibrary),
        )
        val requestedIds = mutableListOf<String>()
        val api = object : CloudLibraryProviderApi {
            override val provider = DebridProvider(
                id = "webdav-provider",
                displayName = "WebDAV",
                shortName = "WebDAV",
                visibleInUi = false,
                capabilities = setOf(DebridProviderCapability.CloudLibrary),
            )

            override fun supportsProviderId(providerId: String): Boolean =
                isWebDavProviderId(providerId)

            override suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>> =
                Result.failure(IllegalStateException("Connection identity required"))

            override suspend fun listItems(credential: DebridServiceCredential): Result<List<CloudLibraryItem>> {
                requestedIds += credential.provider.id
                return Result.success(
                    listOf(
                        CloudLibraryItem(
                            providerId = credential.provider.id,
                            providerName = credential.provider.displayName,
                            id = "root",
                            type = CloudLibraryItemType.File,
                            name = credential.provider.displayName,
                        ),
                    ),
                )
            }

            override suspend fun resolvePlayback(
                apiKey: String,
                item: CloudLibraryItem,
                file: CloudLibraryFile,
            ): CloudLibraryPlaybackResult = CloudLibraryPlaybackResult.NotPlayable
        }
        val store = CloudLibraryStore(
            credentialsProvider = {
                listOf(
                    DebridServiceCredential(firstConnection, "same-fingerprint"),
                    DebridServiceCredential(secondConnection, "same-fingerprint"),
                )
            },
            providerApis = listOf(api),
        )

        val state = store.refresh()

        assertEquals(listOf("webdav-first", "webdav-second"), requestedIds)
        assertEquals(listOf("webdav-first", "webdav-second"), state.providers.map { it.providerId })
        assertEquals(listOf("webdav-first", "webdav-second"), state.items.map { it.providerId })
    }

    @Test
    fun `registered WebDAV provider resolves connection-scoped ids and preserves authenticated playback resolution`() {
        val api = assertNotNull(CloudLibraryProviderApis.apiFor("webdav-connection-123"))

        assertTrue(api.supportsProviderId("webdav-connection-123"))
        assertFalse(api.supportsProviderId("torbox"))

        val cachedFile = CloudLibraryFile(
            id = "https://dav.example.test/library/movie.mkv",
            name = "movie.mkv",
            playbackUrl = "https://dav.example.test/library/movie.mkv",
        )
        assertNull(
            api.cachedPlaybackResult(
                CloudLibraryItem(
                    providerId = "webdav-connection-123",
                    providerName = "NAS",
                    id = "folder:test",
                    type = CloudLibraryItemType.File,
                    name = "Movies",
                    files = listOf(cachedFile),
                ),
                cachedFile,
            ),
        )
    }

    @Test
    fun `stale selected provider falls back to all currently connected providers`() {
        val alpha = cloudProvider(id = "alpha", name = "Alpha")
        val beta = cloudProvider(id = "beta", name = "Beta")
        val providers = listOf(
            CloudLibraryProviderState(provider = alpha),
            CloudLibraryProviderState(provider = beta),
        )

        assertEquals("alpha", effectiveCloudLibraryProviderId("alpha", providers))
        assertEquals(null, effectiveCloudLibraryProviderId("removed", providers))
        assertEquals(null, effectiveCloudLibraryProviderId(null, providers))
    }
    @Test
    fun `stale provider selection is not reported as an active cloud filter`() {
        assertFalse(cloudLibraryHasActiveFilters(null, null, ""))
        assertFalse(cloudLibraryHasActiveFilters(null, null, "   "))
        assertTrue(cloudLibraryHasActiveFilters("alpha", null, ""))
        assertTrue(cloudLibraryHasActiveFilters(null, CloudLibraryItemType.Torrent, ""))
        assertTrue(cloudLibraryHasActiveFilters(null, null, "movie"))
    }

    @Test
    fun `selected cloud item is cleared only after a completed refresh removes it`() {
        val provider = cloudProvider(id = "alpha", name = "Alpha")
        val item = cloudItem(provider, "one")
        val selectedKey = item.stableKey

        assertEquals(
            selectedKey,
            reconcileCloudLibrarySelectedItemKey(selectedKey, CloudLibraryUiState()),
        )
        assertEquals(
            selectedKey,
            reconcileCloudLibrarySelectedItemKey(
                selectedKey,
                CloudLibraryUiState(isLoaded = true, isRefreshing = true),
            ),
        )
        assertEquals(
            selectedKey,
            reconcileCloudLibrarySelectedItemKey(
                selectedKey,
                CloudLibraryUiState(isLoaded = true, providers = listOf(CloudLibraryProviderState(provider, items = listOf(item)))),
            ),
        )
        assertEquals(
            null,
            reconcileCloudLibrarySelectedItemKey(
                selectedKey,
                CloudLibraryUiState(isLoaded = true, providers = listOf(CloudLibraryProviderState(provider))),
            ),
        )
    }

    @Test
    fun `only the latest refresh for unchanged enabled connections can publish`() {
        val connectionKeys = listOf("alpha:123", "beta:456")

        assertTrue(
            shouldApplyCloudLibraryRefresh(
                requestGeneration = 4,
                latestRequestGeneration = 4,
                requestedConnectionSignature = connectionKeys,
                currentConnectionSignature = connectionKeys,
                cloudLibraryEnabled = true,
            ),
        )
        assertFalse(
            shouldApplyCloudLibraryRefresh(
                requestGeneration = 3,
                latestRequestGeneration = 4,
                requestedConnectionSignature = connectionKeys,
                currentConnectionSignature = connectionKeys,
                cloudLibraryEnabled = true,
            ),
        )
    }

    @Test
    fun `cache restore cannot overwrite a completed network refresh for the same connections`() {
        val connectionSignature = listOf("alpha:123")

        assertFalse(
            shouldApplyCloudLibraryCacheRestore(
                requestGeneration = 9,
                latestRequestGeneration = 9,
                requestedConnectionSignature = connectionSignature,
                currentConnectionSignature = connectionSignature,
                loadedConnectionSignature = connectionSignature,
                restoredConnectionSignature = null,
            ),
        )
        assertFalse(
            shouldApplyCloudLibraryCacheRestore(
                requestGeneration = 9,
                latestRequestGeneration = 9,
                requestedConnectionSignature = connectionSignature,
                currentConnectionSignature = connectionSignature,
                loadedConnectionSignature = null,
                restoredConnectionSignature = connectionSignature,
            ),
        )
        assertTrue(
            shouldApplyCloudLibraryCacheRestore(
                requestGeneration = 9,
                latestRequestGeneration = 9,
                requestedConnectionSignature = connectionSignature,
                currentConnectionSignature = connectionSignature,
                loadedConnectionSignature = null,
                restoredConnectionSignature = null,
            ),
        )
    }

    @Test
    fun `cache restore is rejected after a newer refresh or connection change`() {
        val connectionSignature = listOf("alpha:123")

        assertFalse(
            shouldApplyCloudLibraryCacheRestore(
                requestGeneration = 8,
                latestRequestGeneration = 9,
                requestedConnectionSignature = connectionSignature,
                currentConnectionSignature = connectionSignature,
                loadedConnectionSignature = null,
                restoredConnectionSignature = null,
            ),
        )
        assertFalse(
            shouldApplyCloudLibraryCacheRestore(
                requestGeneration = 9,
                latestRequestGeneration = 9,
                requestedConnectionSignature = connectionSignature,
                currentConnectionSignature = listOf("alpha:999"),
                loadedConnectionSignature = null,
                restoredConnectionSignature = null,
            ),
        )
    }

    @Test
    fun `refresh result is rejected when provider connections change or library is disabled`() {
        assertFalse(
            shouldApplyCloudLibraryRefresh(
                requestGeneration = 7,
                latestRequestGeneration = 7,
                requestedConnectionSignature = listOf("alpha:123"),
                currentConnectionSignature = listOf("alpha:999"),
                cloudLibraryEnabled = true,
            ),
        )
        assertFalse(
            shouldApplyCloudLibraryRefresh(
                requestGeneration = 7,
                latestRequestGeneration = 7,
                requestedConnectionSignature = listOf("alpha:123"),
                currentConnectionSignature = listOf("alpha:123"),
                cloudLibraryEnabled = false,
            ),
        )
    }

    @Test
    fun `refresh aggregates multiple providers without provider-specific assumptions`() = runBlocking {
        val firstProvider = cloudProvider(id = "alpha", name = "Alpha")
        val secondProvider = cloudProvider(id = "beta", name = "Beta")
        val store = CloudLibraryStore(
            credentialsProvider = {
                listOf(
                    DebridServiceCredential(firstProvider, "alpha-token"),
                    DebridServiceCredential(secondProvider, "beta-token"),
                )
            },
            providerApis = listOf(
                FakeCloudProviderApi(
                    provider = firstProvider,
                    items = listOf(cloudItem(firstProvider, "one")),
                ),
                FakeCloudProviderApi(
                    provider = secondProvider,
                    items = listOf(cloudItem(secondProvider, "two")),
                ),
            ),
        )

        val state = store.refresh()

        assertTrue(state.isLoaded)
        assertEquals(listOf("alpha", "beta"), state.providers.map { it.providerId })
        assertEquals(listOf("one", "two"), state.items.map { it.id })
    }

    @Test
    fun `refresh loads independent providers concurrently`() = runBlocking {
        val firstProvider = cloudProvider(id = "alpha", name = "Alpha")
        val secondProvider = cloudProvider(id = "beta", name = "Beta")
        val startedProviders = mutableSetOf<String>()
        val bothStarted = CompletableDeferred<Unit>()
        val releaseRequests = CompletableDeferred<Unit>()
        fun blockingApi(debridProvider: DebridProvider, itemId: String) = object : CloudLibraryProviderApi {
            override val provider = debridProvider

            override suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>> {
                startedProviders += provider.id
                if (startedProviders.size == 2) bothStarted.complete(Unit)
                releaseRequests.await()
                return Result.success(listOf(cloudItem(provider, itemId)))
            }

            override suspend fun resolvePlayback(
                apiKey: String,
                item: CloudLibraryItem,
                file: CloudLibraryFile,
            ): CloudLibraryPlaybackResult = CloudLibraryPlaybackResult.NotPlayable
        }
        val store = CloudLibraryStore(
            credentialsProvider = {
                listOf(
                    DebridServiceCredential(firstProvider, "alpha-token"),
                    DebridServiceCredential(secondProvider, "beta-token"),
                )
            },
            providerApis = listOf(
                blockingApi(firstProvider, "one"),
                blockingApi(secondProvider, "two"),
            ),
        )

        val refresh = async { store.refresh() }
        try {
            withTimeout(5_000) { bothStarted.await() }
        } finally {
            releaseRequests.complete(Unit)
        }

        val state = refresh.await()
        assertEquals(setOf("alpha", "beta"), startedProviders)
        assertEquals(listOf("one", "two"), state.items.map { it.id })
    }

    @Test
    fun `refresh ignores connected providers without cloud library capability`() = runBlocking {
        val cloudProvider = cloudProvider(id = "cloud", name = "Cloud")
        val unsupportedProvider = DebridProvider(
            id = "plain",
            displayName = "Plain",
            shortName = "P",
            capabilities = setOf(DebridProviderCapability.ClientResolve),
        )
        val store = CloudLibraryStore(
            credentialsProvider = {
                listOf(
                    DebridServiceCredential(cloudProvider, "cloud-token"),
                    DebridServiceCredential(unsupportedProvider, "plain-token"),
                )
            },
            providerApis = listOf(
                FakeCloudProviderApi(
                    provider = cloudProvider,
                    items = listOf(cloudItem(cloudProvider, "cloud-item")),
                ),
            ),
        )

        val state = store.refresh()

        assertEquals(listOf("cloud"), state.providers.map { it.providerId })
        assertEquals(listOf("cloud-item"), state.items.map { it.id })
    }

    @Test
    fun `playback target lookup matches cloud watch progress video id`() {
        val provider = cloudProvider(id = "torbox", name = "TorBox")
        val item = CloudLibraryItem(
            providerId = provider.id,
            providerName = provider.displayName,
            id = "29773238",
            type = CloudLibraryItemType.Torrent,
            name = "Torrent",
            files = listOf(
                CloudLibraryFile(id = "7", name = "sample.mkv", playable = true),
                CloudLibraryFile(id = "8", name = "movie.mkv", playable = true),
            ),
        )
        val state = CloudLibraryUiState(
            isLoaded = true,
            providers = listOf(
                CloudLibraryProviderState(
                    provider = provider,
                    items = listOf(item),
                ),
            ),
        )

        val target = assertNotNull(
            state.findPlaybackTargetForProgress(
                contentId = "torbox:Torrent:29773238",
                videoId = "torbox:Torrent:29773238:8",
            ),
        )

        assertEquals(item, target.item)
        assertEquals("8", target.file.id)
    }

    @Test
    fun `playback target lookup falls back to single playable file`() {
        val provider = cloudProvider(id = "torbox", name = "TorBox")
        val item = cloudItem(provider, "29773238").copy(
            files = listOf(
                CloudLibraryFile(id = "ignored", name = "ignored.txt", playable = false),
                CloudLibraryFile(id = "only-playable", name = "only-playable.mkv"),
            ),
        )
        val state = CloudLibraryUiState(
            isLoaded = true,
            providers = listOf(
                CloudLibraryProviderState(
                    provider = provider,
                    items = listOf(item),
                ),
            ),
        )

        val target = assertNotNull(
            state.findPlaybackTargetForProgress(
                contentId = item.stableKey,
                videoId = item.stableKey,
            ),
        )

        assertEquals(item, target.item)
        assertEquals(item.playableFiles.single(), target.file)
    }

    @Test
    fun `playback target lookup checks later duplicate content items before ambiguous fallback`() {
        val provider = cloudProvider(id = "torbox", name = "TorBox")
        val firstItem = cloudItem(provider, "duplicate")
        val laterItem = firstItem.copy(
            files = listOf(CloudLibraryFile(id = "8", name = "later.mkv")),
        )
        val state = CloudLibraryUiState(
            isLoaded = true,
            providers = listOf(
                CloudLibraryProviderState(
                    provider = provider,
                    items = listOf(firstItem, laterItem),
                ),
            ),
        )

        val target = assertNotNull(
            state.findPlaybackTargetForProgress(
                contentId = firstItem.stableKey,
                videoId = laterItem.playbackVideoId(laterItem.files.single()),
            ),
        )

        assertEquals(laterItem, target.item)
        assertEquals("8", target.file.id)
    }

    @Test
    fun `playback target lookup does not use single file fallback for duplicate items`() {
        val provider = cloudProvider(id = "torbox", name = "TorBox")
        val firstItem = cloudItem(provider, "duplicate")
        val secondItem = firstItem.copy(name = "different display name")
        val state = CloudLibraryUiState(
            isLoaded = true,
            providers = listOf(
                CloudLibraryProviderState(
                    provider = provider,
                    items = listOf(firstItem, secondItem),
                ),
            ),
        )

        assertNull(
            state.findPlaybackTargetForProgress(
                contentId = firstItem.stableKey,
                videoId = "unmatched-video-id",
            ),
        )
    }

    @Test
    fun `playback target lookup does not use fallback when the unique item has multiple playable files`() {
        val provider = cloudProvider(id = "torbox", name = "TorBox")
        val item = cloudItem(provider, "multiple").copy(
            files = listOf(
                CloudLibraryFile(id = "1", name = "one.mkv"),
                CloudLibraryFile(id = "2", name = "two.mkv"),
            ),
        )
        val state = CloudLibraryUiState(
            isLoaded = true,
            providers = listOf(
                CloudLibraryProviderState(
                    provider = provider,
                    items = listOf(item),
                ),
            ),
        )

        assertNull(
            state.findPlaybackTargetForProgress(
                contentId = item.stableKey,
                videoId = "unmatched-video-id",
            ),
        )
    }

    @Test
    fun `resolve playback reuses already resolved file url`() = runBlocking {
        val provider = cloudProvider(id = "premiumize", name = "Premiumize")
        val api = FakeCloudProviderApi(
            provider = provider,
            items = emptyList(),
        )
        val store = CloudLibraryStore(
            credentialsProvider = {
                listOf(DebridServiceCredential(provider, "token"))
            },
            providerApis = listOf(api),
        )
        val item = cloudItem(provider, "ready")
        val file = item.playableFiles.single().copy(playbackUrl = "https://cached.example/video.mkv")

        val result = store.resolvePlayback(item = item, file = file)

        assertTrue(result is CloudLibraryPlaybackResult.Success)
        assertEquals("https://cached.example/video.mkv", result.url)
        assertEquals(0, api.resolvePlaybackCalls)
    }

    @Test
    fun `resolved playback url is remembered in cloud library state`() {
        val provider = cloudProvider(id = "torbox", name = "TorBox")
        val item = cloudItem(provider, "29773238")
        val file = item.playableFiles.single()
        val state = CloudLibraryUiState(
            isLoaded = true,
            providers = listOf(
                CloudLibraryProviderState(
                    provider = provider,
                    items = listOf(item),
                ),
            ),
        )

        val updated = state.withResolvedPlaybackUrl(
            item = item,
            file = file,
            url = "https://resolved.example/movie.mkv",
        )

        val target = assertNotNull(
            updated.findPlaybackTargetForProgress(
                contentId = item.stableKey,
                videoId = item.playbackVideoId(file),
            ),
        )
        assertEquals("https://resolved.example/movie.mkv", target.file.playbackUrl)
    }

    @Test
    fun `refresh reuses supplied WebDAV items without issuing a provider request`() = runBlocking {
        val connection = DebridProvider(
            id = "webdav-connection-1",
            displayName = "Home NAS",
            shortName = "Home NAS",
            visibleInUi = false,
            capabilities = setOf(DebridProviderCapability.CloudLibrary),
        )
        val cachedItem = cloudItem(connection, "cached-movie")
        var listCalls = 0
        val api = object : CloudLibraryProviderApi {
            override val provider = DebridProvider(
                id = "webdav-provider",
                displayName = "WebDAV",
                shortName = "WebDAV",
                visibleInUi = false,
                capabilities = setOf(DebridProviderCapability.CloudLibrary),
            )

            override fun supportsProviderId(providerId: String): Boolean = isWebDavProviderId(providerId)

            override suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>> {
                listCalls += 1
                return Result.failure(IllegalStateException("Network request should be skipped"))
            }

            override suspend fun resolvePlayback(
                apiKey: String,
                item: CloudLibraryItem,
                file: CloudLibraryFile,
            ): CloudLibraryPlaybackResult = CloudLibraryPlaybackResult.NotPlayable
        }
        val store = CloudLibraryStore(
            credentialsProvider = { listOf(DebridServiceCredential(connection, "credential")) },
            providerApis = listOf(api),
        )

        val state = store.refresh { providerId ->
            if (providerId == connection.id) listOf(cachedItem) else null
        }

        assertEquals(0, listCalls)
        assertEquals(listOf(cachedItem), state.items)
    }

    @Test
    fun `WebDAV cache is reusable only within its bounded age window`() {
        val savedAt = 1_000_000L

        assertTrue(isFreshWebDavCloudLibraryCache("webdav-connection-1", savedAt, savedAt))
        assertTrue(
            isFreshWebDavCloudLibraryCache(
                "webdav-connection-1",
                savedAt,
                savedAt + WebDavCloudLibraryCacheMaxAgeMs - 1L,
            ),
        )
        assertFalse(
            isFreshWebDavCloudLibraryCache(
                "webdav-connection-1",
                savedAt,
                savedAt + WebDavCloudLibraryCacheMaxAgeMs,
            ),
        )
        assertFalse(isFreshWebDavCloudLibraryCache("webdav-connection-1", savedAt, savedAt - 1L))
        assertFalse(isFreshWebDavCloudLibraryCache("webdav-connection-1", 0L, savedAt))
        assertFalse(isFreshWebDavCloudLibraryCache("torbox", savedAt, savedAt))
    }

    @Test
    fun `reusable WebDAV cache snapshot excludes stale failed and non WebDAV providers`() {
        val fresh = cloudProvider(id = "webdav-fresh", name = "Fresh NAS")
        val stale = cloudProvider(id = "webdav-stale", name = "Stale NAS")
        val failed = cloudProvider(id = "webdav-failed", name = "Failed NAS")
        val other = cloudProvider(id = "torbox", name = "TorBox")
        val now = 10_000_000L
        val providers = listOf(
            CloudLibraryProviderState(fresh, items = listOf(cloudItem(fresh, "fresh"))),
            CloudLibraryProviderState(stale, items = listOf(cloudItem(stale, "stale"))),
            CloudLibraryProviderState(failed, items = listOf(cloudItem(failed, "failed")), errorMessage = "offline"),
            CloudLibraryProviderState(other, items = listOf(cloudItem(other, "other"))),
        )
        val savedAt = mapOf(
            fresh.id to now - 1L,
            stale.id to now - WebDavCloudLibraryCacheMaxAgeMs,
            failed.id to now - 1L,
            other.id to now - 1L,
        )

        val reusable = reusableWebDavCloudLibraryItems(
            providers = providers,
            savedAtEpochMs = savedAt,
            nowEpochMs = now,
        )

        assertEquals(setOf(fresh.id), reusable.keys)
        assertEquals(listOf("fresh"), reusable.getValue(fresh.id).map { it.id })
    }

    @Test
    fun `captured credential and gate do not consult the live provider`() = runBlocking {
        val provider = cloudProvider("alpha", "Alpha")
        val credential = DebridServiceCredential(provider, "synthetic-a")
        val item = cloudItem(provider, "shared")
        val api = FakeCloudProviderApi(provider, listOf(item))
        val store = CloudLibraryStore(credentialsProvider = { error("Live lookup forbidden") }, providerApis = listOf(api))
        assertEquals(listOf(item), store.refresh(listOf(credential)).items)
        assertTrue(store.refresh(listOf(credential), canStart = { false }).items.isEmpty())
        val cached = item.files.single().copy(playbackUrl = "https://example.test/a")
        assertEquals(CloudLibraryPlaybackResult.NotPlayable, store.resolvePlayback(credential, item, cached) { false })
        assertEquals(0, api.resolvePlaybackCalls)
        assertEquals(
            "https://example.test/a",
            (store.resolvePlayback(credential, item, cached) { true } as CloudLibraryPlaybackResult.Success).url,
        )
        assertEquals(0, api.resolvePlaybackCalls)
    }

    @Test
    fun `same owner refresh selects current source while a revoked grant cannot select another account row`() {
        val provider = cloudProvider("alpha", "Alpha")
        val ownership = CloudSourceOwnership<String>()
        ownership.reconcile("profile", mapOf("alpha" to "synthetic-a"))
        val grant = ownership.token("alpha")
        val original = cloudItem(provider, "shared").copy(sourceToken = grant)
        val refreshed = original.copy(name = "Updated", files = listOf(
            original.files.single().copy(playbackUrl = "https://example.test/current"),
        ))
        val current = CloudLibraryUiState(providers = listOf(CloudLibraryProviderState(provider, items = listOf(refreshed))))
        val selected = assertNotNull(current.currentOwnedPlaybackTarget(original, original.files.single(), grant))
        assertSame(refreshed, selected.item)
        assertEquals("https://example.test/current", selected.file.playbackUrl)
        val updated = current.withResolvedPlaybackUrl(selected.item, selected.file, "https://example.test/resolved")
        assertSame(grant, updated.items.single().sourceToken)
        ownership.reconcile("profile", mapOf("alpha" to "synthetic-b"))
        val newGrant = ownership.token("alpha")
        val replacement = refreshed.copy(sourceToken = newGrant)
        val replacementState = current.copy(providers = listOf(CloudLibraryProviderState(provider, items = listOf(replacement))))
        assertNull(replacementState.currentOwnedPlaybackTarget(original, original.files.single(), newGrant))
        assertNull(current.currentOwnedPlaybackTarget(original, original.files.single().copy(id = "missing"), grant))
    }

    @Test
    fun `only unchanged credential rows are retained after provider failure`() {
        val first = cloudProvider("alpha", "Alpha")
        val second = cloudProvider("beta", "Beta")
        val ownership = CloudSourceOwnership<String>()
        ownership.reconcile("profile", mapOf("alpha" to "a1", "beta" to "b1"))
        val previous = CloudLibraryUiState(providers = listOf(
            CloudLibraryProviderState(first, items = listOf(cloudItem(first, "old-a"))),
            CloudLibraryProviderState(second, items = listOf(cloudItem(second, "old-b"))),
        ))
        val retained = ownership.reconcile("profile", mapOf("alpha" to "a2", "beta" to "b1"))
        val validPrevious = previous.copy(providers = previous.providers.filter { it.providerId in retained })
        val failed = CloudLibraryUiState(providers = listOf(
            CloudLibraryProviderState(first, errorMessage = "offline"),
            CloudLibraryProviderState(second, errorMessage = "offline"),
        )).keepingItemsOnFailure(validPrevious)
        assertTrue(failed.providers[0].items.isEmpty())
        assertEquals(listOf("old-b"), failed.providers[1].items.map { it.id })
    }

    @Test
    fun `delayed captured refresh cannot relabel a replacement credential's rows`() = runBlocking {
        val provider = cloudProvider("alpha", "Alpha")
        val credential = DebridServiceCredential(provider, "synthetic-a")
        val ownership = CloudSourceOwnership<String>()
        ownership.reconcile("profile", mapOf("alpha" to "a1"))
        val grant = ownership.token("alpha")
        val original = cloudItem(provider, "shared").copy(sourceToken = grant)
        val started = CompletableDeferred<String>()
        val release = CompletableDeferred<Unit>()
        val capturedProvider = provider
        val api = object : CloudLibraryProviderApi {
            override val provider = capturedProvider
            override suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>> {
                started.complete(apiKey)
                release.await()
                return Result.success(listOf(original))
            }
            override suspend fun resolvePlayback(apiKey: String, item: CloudLibraryItem, file: CloudLibraryFile) =
                CloudLibraryPlaybackResult.NotPlayable
        }
        val store = CloudLibraryStore(credentialsProvider = { error("Live lookup forbidden") }, providerApis = listOf(api))
        val delayed = async { store.refresh(listOf(credential)) }
        assertEquals("synthetic-a", withTimeout(5_000) { started.await() })
        ownership.reconcile("profile", mapOf("alpha" to "a2"))
        val newGrant = ownership.token("alpha")
        release.complete(Unit)
        val oldResult = delayed.await().items.single()
        val replacement = original.copy(sourceToken = newGrant)
        val state = CloudLibraryUiState(providers = listOf(CloudLibraryProviderState(provider, items = listOf(replacement))))
        assertNull(state.currentOwnedPlaybackTarget(oldResult, oldResult.files.single(), newGrant))
    }

    @Test
    fun `provider poster urls are mapped for cloud services`() {
        assertEquals(
            TorboxCloudLibraryPosterUrl,
            cloudLibraryProviderPosterUrl("torbox:Torrent:29773238"),
        )
        assertEquals(
            PremiumizeCloudLibraryPosterUrl,
            cloudLibraryProviderPosterUrl("cloud:premiumize"),
        )
        assertTrue(
            cloudLibraryDisplayArtworkUrl(TorboxCloudLibraryPosterUrl)
                ?.startsWith("data:image/svg+xml;base64,") == true,
        )
        assertEquals(
            PremiumizeCloudLibraryPosterUrl,
            cloudLibraryDisplayArtworkUrl(PremiumizeCloudLibraryPosterUrl),
        )
    }
}

private class FakeCloudProviderApi(
    override val provider: DebridProvider,
    private val items: List<CloudLibraryItem>,
) : CloudLibraryProviderApi {
    var resolvePlaybackCalls: Int = 0
        private set

    override suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>> =
        Result.success(items)

    override suspend fun resolvePlayback(
        apiKey: String,
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult {
        resolvePlaybackCalls += 1
        return CloudLibraryPlaybackResult.Success(url = "https://example.test/${item.id}/${file.id}")
    }
}

private fun cloudProvider(id: String, name: String): DebridProvider =
    DebridProvider(
        id = id,
        displayName = name,
        shortName = name.take(1),
        capabilities = setOf(DebridProviderCapability.CloudLibrary),
    )

private fun cloudItem(provider: DebridProvider, id: String): CloudLibraryItem =
    CloudLibraryItem(
        providerId = provider.id,
        providerName = provider.displayName,
        id = id,
        type = CloudLibraryItemType.Torrent,
        name = id,
        files = listOf(
            CloudLibraryFile(
                id = "file-$id",
                name = "$id.mkv",
                playable = true,
            ),
        ),
    )
