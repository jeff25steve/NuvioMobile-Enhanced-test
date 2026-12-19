package com.nuvio.app

import com.nuvio.app.features.addons.voiceSearchProviderKey
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class PosterDetailsNavigationTest {

    @Test
    fun catalogProviderSourceIsRetainedAsFallbackWithoutReplacingVoicePreference() {
        val catalogKey = voiceSearchProviderKey("https://catalog.example/manifest.json")
        val preview = MetaPreview(
            id = "tmdb:12345",
            type = "series",
            name = "Example Show",
            preferredMetaProviderKey = "voice-search-provider",
        )

        val route = preview.withCatalogDetailsProviderKey(catalogKey).toDetailRoute()

        assertEquals("voice-search-provider", route.preferredMetaProviderKey)
        assertEquals(catalogKey, route.catalogMetaProviderKey)
        assertEquals("tmdb:12345", route.id)
    }

    @Test
    fun inheritedCatalogProviderDoesNotReplaceAnExistingItemSourceUnlessExplicitlyOverridden() {
        val preview = MetaPreview(
            id = "tt123",
            type = "movie",
            name = "Example Movie",
            catalogMetaProviderKey = "original-source",
        )

        val inherited = preview.withCatalogDetailsProviderKey("inherited-source")
        val overridden = preview.withCatalogDetailsProviderKey(
            "clicked-catalog",
            overwriteExisting = true,
        )

        assertEquals("original-source", inherited.catalogMetaProviderKey)
        assertEquals("clicked-catalog", overridden.catalogMetaProviderKey)
    }

    @Test
    fun blankCatalogProviderSourceDoesNotCreateFallbackIdentity() {
        val preview = MetaPreview(id = "tt123", type = "movie", name = "Example Movie")

        val route = preview.withCatalogDetailsProviderKey("  ").toDetailRoute()

        assertEquals(null, route.catalogMetaProviderKey)
        assertEquals(null, route.preferredMetaProviderKey)
    }
    @Test
    fun addonCatalogPosterCarriesCatalogFallbackWithoutSettingVoicePreference() {
        val manifestUrl = "https://catalog.example/manifest.json"
        val preview = MetaPreview(
            id = "tt123",
            type = "movie",
            name = "Example Movie",
            poster = "https://images.example/poster.jpg",
            landscapePoster = "https://images.example/backdrop.jpg",
        )

        val route = preview.withCatalogDetailsProvider(
            CatalogTarget.Addon(
                manifestUrl = manifestUrl,
                contentType = "movie",
                catalogId = "popular",
            ),
        ).toDetailRoute()

        assertEquals(null, route.preferredMetaProviderKey)
        assertEquals(voiceSearchProviderKey(manifestUrl), route.catalogMetaProviderKey)
        assertEquals("https://images.example/poster.jpg", route.initialArtworkUrl)
        assertEquals("tt123", route.id)
    }

    @Test
    fun explicitVoiceProviderPinIsNeverOverwrittenByPosterSource() {
        val preview = MetaPreview(
            id = "tt123",
            type = "movie",
            name = "Example Movie",
            preferredMetaProviderKey = "voice-provider",
        )

        val routed = preview.withCatalogDetailsProvider(
            CatalogTarget.Addon(
                manifestUrl = "https://other.example/manifest.json",
                contentType = "movie",
                catalogId = "popular",
            ),
        )

        assertEquals("voice-provider", routed.preferredMetaProviderKey)
        assertEquals(voiceSearchProviderKey("https://other.example/manifest.json"), routed.catalogMetaProviderKey)
    }

    @Test
    fun localLibraryAndServerCatalogsDoNotInventAnAddonProviderPin() {
        val preview = MetaPreview(id = "tt123", type = "movie", name = "Example Movie")

        assertEquals(null, preview.withCatalogDetailsProvider(null).preferredMetaProviderKey)
        assertEquals(null, preview.withCatalogDetailsProvider(null).catalogMetaProviderKey)
        assertEquals(
            null,
            preview.withCatalogDetailsProvider(
                CatalogTarget.Library(contentType = "movie", sectionType = "saved"),
            ).preferredMetaProviderKey,
        )
        assertEquals(
            null,
            preview.withCatalogDetailsProvider(
                CatalogTarget.Library(contentType = "movie", sectionType = "saved"),
            ).catalogMetaProviderKey,
        )
        assertEquals(
            null,
            preview.withCatalogDetailsProvider(
                CatalogTarget.Server(
                    connectionId = "server-1",
                    libraryId = null,
                    contentType = "movie",
                ),
            ).preferredMetaProviderKey,
        )
        assertEquals(
            null,
            preview.withCatalogDetailsProvider(
                CatalogTarget.Server(
                    connectionId = "server-1",
                    libraryId = null,
                    contentType = "movie",
                ),
            ).catalogMetaProviderKey,
        )
    }

    @Test
    fun `detail route starts with the artwork actually displayed by a catalog card`() {
        val preview = MetaPreview(
            id = "tt123",
            type = "movie",
            name = "Example Movie",
            poster = "https://images.example/original-poster.jpg",
            landscapePoster = "https://images.example/landscape-poster.jpg",
        )

        val route = preview
            .withDisplayedArtworkForDetails("https://images.example/landscape-poster.jpg")
            .toDetailRoute()

        assertEquals("https://images.example/landscape-poster.jpg", route.initialArtworkUrl)
    }

    @Test
    fun `selected detail artwork keeps the original poster as a fallback`() {
        val preview = MetaPreview(
            id = "tt123",
            type = "movie",
            name = "Example Movie",
            poster = "https://images.example/original-poster.jpg",
            landscapePoster = "https://images.example/landscape-poster.jpg",
        )

        val route = preview
            .withDisplayedArtworkForDetails("https://images.example/landscape-poster.jpg")
            .toDetailRoute()

        assertEquals("https://images.example/original-poster.jpg", preview.poster)
        assertEquals("https://images.example/landscape-poster.jpg", route.initialArtworkUrl)
        assertEquals(listOf("https://images.example/original-poster.jpg"), route.initialArtworkFallbackUrls)
    }

    @Test
    fun catalogCardPrimaryArtworkAndFallbackChainReachTheDetailRouteInOrder() {
        val preview = MetaPreview(
            id = "tt987",
            type = "movie",
            name = "Artwork Fallback",
            poster = "https://images.example/poster.jpg",
            rawPosterUrl = "https://images.example/raw-poster.jpg",
            landscapePoster = "https://images.example/landscape.jpg",
            banner = "https://images.example/banner.jpg",
        )

        val route = preview.withDisplayedArtworkForDetails(
            artworkUrl = "https://custom.example/landscape.jpg",
            fallbackArtworkUrls = listOf(
                "https://images.example/raw-landscape.jpg",
                "https://images.example/poster.jpg",
                " ",
                "https://images.example/raw-landscape.jpg",
            ),
        ).toDetailRoute()

        assertEquals("https://custom.example/landscape.jpg", route.initialArtworkUrl)
        assertEquals(
            listOf(
                "https://images.example/raw-landscape.jpg",
                "https://images.example/poster.jpg",
                "https://images.example/raw-poster.jpg",
                "https://images.example/landscape.jpg",
                "https://images.example/banner.jpg",
            ),
            route.initialArtworkFallbackUrls,
        )
    }

    @Test
    fun availableCardAlternateBecomesInitialArtworkWhenPrimaryUrlIsMissing() {
        val preview = MetaPreview(
            id = "tt321",
            type = "movie",
            name = "Alternate Only",
        )

        val route = preview.withDisplayedArtworkForDetails(
            artworkUrl = " ",
            fallbackArtworkUrls = listOf("https://images.example/alternate.jpg"),
        ).toDetailRoute()

        assertEquals("https://images.example/alternate.jpg", route.initialArtworkUrl)
        assertEquals(emptyList(), route.initialArtworkFallbackUrls)
    }

    @Test
    fun detailRouteCarriesThePreviewArtworkForTheInitialHandoff() {
        val preview = MetaPreview(
            id = "tt123",
            type = "movie",
            name = "Example Movie",
            poster = null,
            landscapePoster = "https://images.example/backdrop.jpg",
            banner = "https://images.example/banner.jpg",
        )

        assertEquals("https://images.example/backdrop.jpg", preview.toDetailRoute().initialArtworkUrl)
    }
    @Test
    fun catalogTmdbIdentityRemainsAvailableForProviderSpecificMetadataLookup() {
        val preview = MetaPreview(
            id = "tmdb:12345",
            type = "series",
            name = "Provider-specific show",
            catalogMetaProviderKey = "catalog-provider",
        )

        val route = preview.toDetailRoute()

        assertEquals("tmdb:12345", route.id)
        assertEquals("catalog-provider", route.catalogMetaProviderKey)
        assertEquals(null, route.preferredMetaProviderKey)
    }
    @Test
    fun homeCatalogSectionPassesItsAddonIdentityIntoPosterDetails() {
        val manifestUrl = "https://home-catalog.example/manifest.json"
        val section = HomeCatalogSection(
            key = "home:popular",
            title = "Popular",
            subtitle = "Example Add-on",
            addonName = "Example Add-on",
            target = CatalogTarget.Addon(
                manifestUrl = manifestUrl,
                contentType = "series",
                catalogId = "popular",
            ),
            items = emptyList(),
        )
        val preview = MetaPreview(
            id = "tmdb:12345",
            type = "series",
            name = "Example Show",
        )

        val route = preview.withCatalogDetailsProvider(section.target).toDetailRoute()

        assertEquals(null, route.preferredMetaProviderKey)
        assertEquals(voiceSearchProviderKey(manifestUrl), route.catalogMetaProviderKey)
        assertEquals("tmdb:12345", route.id)
    }

    @Test
    fun detailRoutesArePassedToMetadataPrefetchCallbackExactlyOnce() {
        val route = com.nuvio.app.navigation.DetailRoute(
            type = "series",
            id = "tmdb:12345",
            title = "Example Show",
            preferredMetaProviderKey = "voice-provider",
            catalogMetaProviderKey = "catalog-provider",
        )
        val prefetched = mutableListOf<com.nuvio.app.navigation.DetailRoute>()

        prefetchMetaForRoute(route) { prefetched += it }

        assertEquals(listOf(route), prefetched)
    }

    @Test
    fun nonDetailRoutesDoNotStartMetadataPrefetch() {
        val route = com.nuvio.app.navigation.CatalogRoute(
            launchId = 7L,
            title = "Popular",
            subtitle = "Movies",
        )
        var prefetched = false

        prefetchMetaForRoute(route) { prefetched = true }

        assertFalse(prefetched)
    }

}
