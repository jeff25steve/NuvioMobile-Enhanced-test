package com.nuvio.app.features.library

import com.nuvio.app.toDetailRoute
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json

class LibraryItemProvenanceTest {
    @Test
    fun preferredAndCatalogProvidersSurvivePreviewLibraryPreviewRoundTrip() {
        val preferredKey = "voice-search-provider"
        val catalogKey = "catalog-provider-key"
        val preview = MetaPreview(
            id = "tmdb:12345",
            type = "series",
            name = "Example Show",
            preferredMetaProviderKey = preferredKey,
            catalogMetaProviderKey = catalogKey,
        )

        val stored = preview.toLibraryItem(savedAtEpochMs = 42L)
        val reopened = stored.toMetaPreview()
        val route = reopened.toDetailRoute()

        assertEquals(preferredKey, stored.preferredMetaProviderKey)
        assertEquals(catalogKey, stored.catalogMetaProviderKey)
        assertEquals(preferredKey, reopened.preferredMetaProviderKey)
        assertEquals(catalogKey, reopened.catalogMetaProviderKey)
        assertEquals(preferredKey, route.preferredMetaProviderKey)
        assertEquals(catalogKey, route.catalogMetaProviderKey)
        assertEquals("tmdb:12345", reopened.id)
    }

    @Test
    fun detailSaveCarriesBothProviderKeysIntoLibraryItem() {
        val preferredKey = "voice-search-provider"
        val catalogKey = "catalog-provider-key"
        val details = MetaDetails(
            id = "tmdb:12345",
            type = "series",
            name = "Example Show",
        )

        val stored = details.toLibraryItem(
            savedAtEpochMs = 42L,
            preferredMetaProviderKey = preferredKey,
            catalogMetaProviderKey = catalogKey,
        )
        val reopened = stored.toMetaPreview()

        assertEquals(preferredKey, stored.preferredMetaProviderKey)
        assertEquals(catalogKey, stored.catalogMetaProviderKey)
        assertEquals(preferredKey, reopened.preferredMetaProviderKey)
        assertEquals(catalogKey, reopened.catalogMetaProviderKey)
    }

    @Test
    fun legacyLibraryPayloadWithoutProviderKeysStillDecodes() {
        val legacyJson = """
            {
                "id": "tt123",
                "type": "movie",
                "name": "Legacy Movie",
                "savedAtEpochMs": 42
            }
        """.trimIndent()

        val item = Json.decodeFromString<LibraryItem>(legacyJson)

        assertEquals(null, item.preferredMetaProviderKey)
        assertEquals(null, item.catalogMetaProviderKey)
    }
}
