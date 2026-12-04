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
}
