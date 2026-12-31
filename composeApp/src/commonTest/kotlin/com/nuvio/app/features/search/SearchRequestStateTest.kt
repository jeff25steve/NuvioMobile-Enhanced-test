package com.nuvio.app.features.search

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonExtraProperty
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.servers.ServerFailure
import com.nuvio.app.features.servers.ServersUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SearchRequestStateTest {
    @Test
    fun `matching request reuses completed state`() {
        assertTrue(
            canReuseRequestState(
                forceRefresh = false,
                requestKey = "query:addons:settings",
                cachedRequestKey = "query:addons:settings",
            ),
        )
    }

    @Test
    fun `changed or forced request reloads state`() {
        assertFalse(
            canReuseRequestState(
                forceRefresh = false,
                requestKey = "new-query",
                cachedRequestKey = "old-query",
            ),
        )
        assertFalse(
            canReuseRequestState(
                forceRefresh = true,
                requestKey = "same-query",
                cachedRequestKey = "same-query",
            ),
        )
    }

    @Test
    fun `addon search signature includes every request and displayed descriptor`() {
        val manifest = AddonManifest(
            id = "cinemeta",
            name = "CineMeta",
            description = "",
            version = "1.0.0",
            resources = listOf(AddonResource(name = "meta", types = listOf("movie"))),
            types = listOf("movie"),
            transportUrl = "https://addon.example/manifest.json",
        )
        val addon = ManagedAddon(
            manifestUrl = "https://addon.example/configured.json",
            manifest = manifest,
        )
        val request = SearchCatalogRequest(
            addon = addon,
            catalogId = "popular",
            catalogName = "Popular",
            type = "movie",
            query = "matrix",
            supportsPagination = false,
        )
        val baseline = request.toRequestSignature()
        val changedRequests = listOf(
            request.copy(addon = addon.copy(manifestUrl = "https://new.example/manifest.json")),
            request.copy(addon = addon.copy(manifest = manifest.copy(id = "other-addon"))),
            request.copy(addon = addon.copy(manifest = manifest.copy(transportUrl = "https://new.example/transport"))),
            request.copy(addon = addon.copy(manifest = manifest.copy(name = "Updated CineMeta"))),
            request.copy(addon = addon.copy(userSetName = "My Addon")),
            request.copy(catalogId = "trending"),
            request.copy(catalogName = "Trending"),
            request.copy(type = "series"),
            request.copy(supportsPagination = true),
        )

        assertTrue(changedRequests.all { it.toRequestSignature() != baseline })
    }

    @Test
    fun `search request signature preserves query normalization and filter inputs`() {
        val first = buildSearchRequestSignature(
            query = "  MATRIX ",
            hideUnreleasedContent = false,
            hasPendingAddonManifests = false,
            addonRequests = emptyList(),
            serverRequests = emptyList(),
        )
        val normalized = buildSearchRequestSignature(
            query = "matrix",
            hideUnreleasedContent = false,
            hasPendingAddonManifests = false,
            addonRequests = emptyList(),
            serverRequests = emptyList(),
        )

        assertEquals(first, normalized)
        assertNotEquals(
            first,
            buildSearchRequestSignature(
                query = "matrix",
                hideUnreleasedContent = true,
                hasPendingAddonManifests = false,
                addonRequests = emptyList(),
                serverRequests = emptyList(),
            ),
        )
        assertNotEquals(
            first,
            buildSearchRequestSignature(
                query = "matrix",
                hideUnreleasedContent = false,
                hasPendingAddonManifests = true,
                addonRequests = emptyList(),
                serverRequests = emptyList(),
            ),
        )
    }

    @Test
    fun `local dedup admits only the exact current remote publication even while loading`() {
        val request = buildSearchRequestSignature("Matrix", true, false, emptyList(), emptyList())
        val partial = SearchUiState(isLoading = true)
        val equalButRetired = partial.copy()
        assertTrue(searchPublicationMatchesRequest(request, partial, partial, " MATRIX ", true))
        assertFalse(searchPublicationMatchesRequest(request, partial, equalButRetired, "matrix", true))
        assertFalse(searchPublicationMatchesRequest(request, partial, partial, "other", true))
        assertFalse(searchPublicationMatchesRequest(request, partial, partial, "matrix", false))
        assertFalse(searchPublicationMatchesRequest(null, partial, partial, "matrix", true))
    }

    @Test
    fun `server configuration revision flow ignores failure-only updates`() = runTest {
        val serverState = MutableStateFlow(ServersUiState())
        val revisions = mutableListOf<Int>()

        backgroundScope.launch(Dispatchers.Unconfined) {
            serverConfigurationRevisionFlow(serverState).collect(revisions::add)
        }

        assertEquals(listOf(0), revisions)
        serverState.value = serverState.value.copy(
            failures = mapOf("server" to ServerFailure.UNREACHABLE),
        )
        assertEquals(listOf(0), revisions)

        serverState.value = serverState.value.copy(revision = 1)
        assertEquals(listOf(0, 1), revisions)

        serverState.value = serverState.value.copy(failures = emptyMap())
        assertEquals(listOf(0, 1), revisions)

        serverState.value = serverState.value.copy(revision = 2)
        assertEquals(listOf(0, 1, 2), revisions)
    }

    @Test
    fun `discover request key includes server configuration revision`() {
        val source = discoverCatalog(
            key = "server:connection:library",
            type = "movie",
        ).copy(server = CatalogTarget.Server("connection", "library", "movie"))
        val baseline = DiscoverRequestKey(
            sources = listOf(source),
            hideUnreleasedContent = false,
            hasPendingAddonManifests = false,
            serverConfigurationRevision = 1,
        )

        assertNotEquals(baseline, baseline.copy(serverConfigurationRevision = 2))
        assertEquals(baseline, baseline.copy(serverConfigurationRevision = 1))
    }

    @Test
    fun `preferred discover catalog is restored ahead of current fallback`() {
        val fallback = discoverCatalog(key = "fallback", type = "movie")
        val preferred = discoverCatalog(key = "preferred", type = "series")

        val selected = resolveDiscoverCatalog(
            sources = listOf(fallback, preferred),
            preferredCatalogKey = preferred.key,
            currentCatalogKey = fallback.key,
        )

        assertEquals(preferred, selected)
    }

    @Test
    fun `current discover catalog remains when preference is unavailable`() {
        val current = discoverCatalog(key = "current", type = "movie")

        val selected = resolveDiscoverCatalog(
            sources = listOf(discoverCatalog(key = "first", type = "movie"), current),
            preferredCatalogKey = "unavailable",
            currentCatalogKey = current.key,
        )

        assertEquals(current, selected)
    }

    @Test
    fun `unresolved addon stays loading before surfacing manifest failure`() {
        val pendingAddon = ManagedAddon(
            manifestUrl = "https://pending.example/manifest.json",
            isRefreshing = true,
        )
        val failedAddon = pendingAddon.copy(
            isRefreshing = false,
            errorMessage = "Timed out",
        )

        try {
            SearchRepository.reset()
            SearchRepository.search(query = "movie", addons = listOf(pendingAddon))
            SearchRepository.refreshDiscover(addons = listOf(pendingAddon))

            assertTrue(SearchRepository.uiState.value.isLoading)
            assertEquals(null, SearchRepository.uiState.value.emptyStateReason)
            assertTrue(SearchRepository.discoverUiState.value.isLoading)
            assertEquals(null, SearchRepository.discoverUiState.value.emptyStateReason)

            SearchRepository.search(query = "movie", addons = listOf(failedAddon))
            SearchRepository.refreshDiscover(addons = listOf(failedAddon))

            assertFalse(SearchRepository.uiState.value.isLoading)
            assertEquals(SearchEmptyStateReason.RequestFailed, SearchRepository.uiState.value.emptyStateReason)
            assertEquals("Timed out", SearchRepository.uiState.value.errorMessage)
            assertFalse(SearchRepository.discoverUiState.value.isLoading)
            assertEquals(
                DiscoverEmptyStateReason.RequestFailed,
                SearchRepository.discoverUiState.value.emptyStateReason,
            )
            assertEquals("Timed out", SearchRepository.discoverUiState.value.errorMessage)
        } finally {
            SearchRepository.reset()
        }
    }

    @Test
    fun `pending addon settles to catalog capability empty states`() {
        val loadedAddon = ManagedAddon(
            manifestUrl = "https://loaded.example/manifest.json",
            manifest = AddonManifest(
                id = "loaded",
                name = "Loaded",
                description = "",
                version = "1.0.0",
                resources = listOf(AddonResource(name = "meta", types = listOf("movie"))),
                types = listOf("movie"),
                catalogs = emptyList(),
                transportUrl = "https://loaded.example/manifest.json",
            ),
        )
        val pendingAddon = ManagedAddon(
            manifestUrl = "https://pending.example/manifest.json",
            isRefreshing = true,
        )
        val failedAddon = pendingAddon.copy(
            isRefreshing = false,
            errorMessage = "Timed out",
        )

        try {
            SearchRepository.reset()
            SearchRepository.search(query = "movie", addons = listOf(loadedAddon, pendingAddon))
            SearchRepository.refreshDiscover(addons = listOf(loadedAddon, pendingAddon))

            assertTrue(SearchRepository.uiState.value.isLoading)
            assertTrue(SearchRepository.discoverUiState.value.isLoading)

            SearchRepository.search(query = "movie", addons = listOf(loadedAddon, failedAddon))
            SearchRepository.refreshDiscover(addons = listOf(loadedAddon, failedAddon))

            assertFalse(SearchRepository.uiState.value.isLoading)
            assertEquals(SearchEmptyStateReason.NoSearchCatalogs, SearchRepository.uiState.value.emptyStateReason)
            assertFalse(SearchRepository.discoverUiState.value.isLoading)
            assertEquals(
                DiscoverEmptyStateReason.NoDiscoverCatalogs,
                SearchRepository.discoverUiState.value.emptyStateReason,
            )
        } finally {
            SearchRepository.reset()
        }
    }


    @Test
    fun `search catalog builder preserves addon and catalog order and filters unsupported catalogs`() {
        val firstAddon = managedAddon(
            id = "first",
            name = "First addon",
            catalogs = listOf(
                AddonCatalog(
                    type = "movie",
                    id = "popular",
                    name = "Popular",
                    extra = listOf(AddonExtraProperty(name = "search")),
                ),
                AddonCatalog(type = "movie", id = "all", name = "All"),
                AddonCatalog(
                    type = "movie",
                    id = "restricted",
                    name = "Restricted",
                    extra = listOf(
                        AddonExtraProperty(name = "search"),
                        AddonExtraProperty(name = "genre", isRequired = true),
                    ),
                ),
            ),
        )
        val secondAddon = managedAddon(
            id = "second",
            name = "Second addon",
            catalogs = listOf(
                AddonCatalog(
                    type = "series",
                    id = "trending",
                    name = "Trending",
                    extra = listOf(
                        AddonExtraProperty(name = "search"),
                        AddonExtraProperty(name = "skip"),
                    ),
                ),
            ),
        )

        val requests = SearchRepository.buildSearchRequests(
            addons = listOf(
                firstAddon,
                ManagedAddon(manifestUrl = "https://pending.example/manifest.json"),
                secondAddon,
            ),
            query = "matrix",
        )

        assertEquals(listOf("popular", "trending"), requests.map { it.catalogId })
        assertEquals(listOf("First addon", "Second addon"), requests.map { it.addon.displayTitle })
        assertEquals(listOf("matrix", "matrix"), requests.map { it.query })
        assertEquals(listOf(false, true), requests.map { it.supportsPagination })
    }

    @Test
    fun `discover source builder preserves supported catalogs and genre metadata in source order`() {
        val addon = managedAddon(
            id = "discover",
            name = "Discover addon",
            catalogs = listOf(
                AddonCatalog(type = "movie", id = "featured", name = "Featured"),
                AddonCatalog(
                    type = "series",
                    id = "genre",
                    name = "By genre",
                    extra = listOf(
                        AddonExtraProperty(
                            name = "genre",
                            isRequired = true,
                            options = listOf("Action", "Drama"),
                        ),
                    ),
                ),
                AddonCatalog(
                    type = "movie",
                    id = "empty-genre",
                    name = "Empty genre",
                    extra = listOf(AddonExtraProperty(name = "genre", isRequired = true)),
                ),
                AddonCatalog(
                    type = "movie",
                    id = "search-required",
                    name = "Search required",
                    extra = listOf(AddonExtraProperty(name = "search", isRequired = true)),
                ),
                AddonCatalog(
                    type = "movie",
                    id = "other-required",
                    name = "Other required",
                    extra = listOf(AddonExtraProperty(name = "region", isRequired = true)),
                ),
                AddonCatalog(
                    type = "anime",
                    id = "paged",
                    name = "Paged",
                    extra = listOf(AddonExtraProperty(name = "skip")),
                ),
            ),
        )

        val sources = SearchRepository.buildDiscoverSources(
            addons = listOf(addon, ManagedAddon(manifestUrl = "https://pending.example/manifest.json")),
        )

        assertEquals(
            listOf(
                "discover:movie:featured",
                "discover:series:genre",
                "discover:anime:paged",
            ),
            sources.map { it.legacySelectionKey },
        )
        assertEquals(
            listOf(
                "addon:75318e92587f791a6631b9577b154663652d86bf968c5f2ee87ed84d5a91a320",
                "addon:44fc30c0e5de4d503cf1f4be073d8b533587f0a80e1ce040acf4b4f5e0b380f3",
                "addon:d055a14787b6b1f2ae5a5d747a5968cee43c7610e8a820541409b9bf6210e1c1",
            ),
            sources.map { it.key },
        )
        assertEquals(listOf("Action", "Drama"), sources[1].genreOptions)
        assertTrue(sources[1].genreRequired)
        assertTrue(sources[2].supportsPagination)
        assertEquals("Discover addon", sources[0].addonName)
        assertEquals(addon.manifestUrl, sources[0].manifestUrl)
    }

    @Test
    fun `configured instances with the same manifest and catalog stay independently selectable`() {
        val catalog = AddonCatalog(type = "movie", id = "shared", name = "Shared")
        val first = managedAddon("same-id", "First", listOf(catalog))
        val secondUrl = "https://same-id.example/synthetic-second-config/manifest.json"
        val second = first.copy(
            manifestUrl = secondUrl,
            manifest = requireNotNull(first.manifest).copy(name = "Second", transportUrl = secondUrl),
        )
        val options = SearchRepository.buildDiscoverSources(listOf(first, second))
        assertEquals(2, options.map { it.key }.distinct().size)
        assertEquals(listOf("same-id:movie:shared", "same-id:movie:shared"), options.map { it.legacySelectionKey })
        assertEquals(listOf(first.manifestUrl, secondUrl), options.map { it.manifestUrl })
        assertTrue(options.all { it.key.matches(Regex("addon:[0-9a-f]{64}")) })

        val selected = DiscoverUiState(catalogOptions = options, selectedCatalogKey = options[1].key).selectedCatalog
        assertEquals(secondUrl, selected?.manifestUrl)
        assertEquals(
            options.map { it.key }.reversed(),
            SearchRepository.buildDiscoverSources(listOf(second, first)).map { it.key },
        )
        assertEquals(options[1], resolveDiscoverCatalog(options.reversed(), options[1].key, options[0].key))
    }

    @Test
    fun `delimiter characters in catalog type and id cannot alias another catalog`() {
        val addon = managedAddon(
            id = "shared",
            name = "Configured add-on",
            catalogs = listOf(
                AddonCatalog(type = "movie:x", id = "y", name = "First"),
                AddonCatalog(type = "movie", id = "x:y", name = "Second"),
            ),
        ).let { it.copy(manifest = requireNotNull(it.manifest).copy(id = "shared:manifest")) }
        val options = SearchRepository.buildDiscoverSources(listOf(addon))
        assertEquals(2, options.map { it.key }.distinct().size)
        assertEquals(listOf("shared:manifest:movie:x:y", "shared:manifest:movie:x:y"), options.map { it.legacySelectionKey })
        assertEquals("y", resolveDiscoverCatalog(options, options[0].key, options[1].key)?.catalogId)
        assertEquals("x:y", resolveDiscoverCatalog(options, options[1].key, options[0].key)?.catalogId)
        assertEquals(options.first(), resolveDiscoverCatalog(options, options.first().legacySelectionKey, null))
    }

    @Test
    fun `legacy discover preference restores the prior first or preserves its current instance across reorder`() {
        val first = discoverCatalog("addon:first:legacy", "movie").copy(legacySelectionKey = "legacy")
        val second = discoverCatalog("addon:second:legacy", "movie").copy(legacySelectionKey = "legacy")
        val unrelated = discoverCatalog("unrelated", "movie")
        val server = discoverCatalog("server:connection:library", "movie").copy(
            server = CatalogTarget.Server("connection", "library", "movie"),
        )
        val sources = listOf(first, second, unrelated, server)
        assertEquals(first, resolveDiscoverCatalog(sources, "legacy", null))
        assertEquals(first, resolveDiscoverCatalog(listOf(second, first, unrelated, server), "legacy", first.key))
        assertEquals(second, resolveDiscoverCatalog(sources, second.key, first.key))
        assertEquals(first, resolveDiscoverCatalog(sources, "legacy", unrelated.key))
        assertEquals(first, resolveDiscoverCatalog(sources, null, "legacy"))
        assertEquals(server, resolveDiscoverCatalog(sources, server.key, first.key))
        assertEquals(unrelated, resolveDiscoverCatalog(sources, "removed", unrelated.key))
        assertEquals(first, resolveDiscoverCatalog(sources, null, null))
        assertEquals(null, resolveDiscoverCatalog(emptyList(), "legacy", null))
    }

    private fun managedAddon(
        id: String,
        name: String,
        catalogs: List<AddonCatalog>,
    ): ManagedAddon {
        val manifestUrl = "https://$id.example/manifest.json"
        return ManagedAddon(
            manifestUrl = manifestUrl,
            manifest = AddonManifest(
                id = id,
                name = name,
                description = "",
                version = "1.0.0",
                resources = listOf(AddonResource(name = "meta", types = listOf("movie", "series", "anime"))),
                types = listOf("movie", "series", "anime"),
                catalogs = catalogs,
                transportUrl = manifestUrl,
            ),
        )
    }

    private fun discoverCatalog(key: String, type: String): DiscoverCatalogOption =
        DiscoverCatalogOption(
            key = key,
            addonName = "Addon",
            manifestUrl = "https://example.com/manifest.json",
            type = type,
            catalogId = key,
            catalogName = key,
        )
}
