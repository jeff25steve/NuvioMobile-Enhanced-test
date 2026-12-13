package com.nuvio.app

import com.nuvio.app.features.addons.voiceSearchProviderKey
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals

class PosterDetailsNavigationTest {
    @Test
    fun addonCatalogPosterUsesTheSameProviderPinAsVoiceSearch() {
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

        assertEquals(voiceSearchProviderKey(manifestUrl), route.preferredMetaProviderKey)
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
    }

    @Test
    fun localLibraryAndServerCatalogsDoNotInventAnAddonProviderPin() {
        val preview = MetaPreview(id = "tt123", type = "movie", name = "Example Movie")

        assertEquals(null, preview.withCatalogDetailsProvider(null).preferredMetaProviderKey)
        assertEquals(
            null,
            preview.withCatalogDetailsProvider(
                CatalogTarget.Library(contentType = "movie", sectionType = "saved"),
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
            ).preferredMetaProviderKey,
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
    fun resolvingPosterIdentityPreservesProviderAndDisplayedArtworkContext() {
        val preview = MetaPreview(
            id = "tmdb:123",
            type = "movie",
            name = "Resolved Poster",
            preferredMetaProviderKey = "catalog-provider",
            detailArtworkUrl = "https://images.example/selected-artwork.jpg",
            detailArtworkFallbackUrls = listOf("https://images.example/fallback-artwork.jpg"),
        )

        val route = preview.withResolvedDetailId("tt123456").toDetailRoute()

        assertEquals("tt123456", route.id)
        assertEquals("catalog-provider", route.preferredMetaProviderKey)
        assertEquals("https://images.example/selected-artwork.jpg", route.initialArtworkUrl)
        assertEquals("https://images.example/fallback-artwork.jpg", route.initialArtworkFallbackUrls.first())
    }

}
