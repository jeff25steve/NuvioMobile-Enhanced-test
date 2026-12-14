package com.nuvio.app.features.library

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json

class LibraryItemProvenanceTest {
    @Test
    fun catalogProviderSurvivesPreviewLibraryPreviewRoundTrip() {
        val catalogProviderKey = "catalog-provider-key"
        val preview = MetaPreview(
            id = "tmdb:12345",
            type = "series",
            name = "Example Show",
            catalogMetaProviderKey = catalogProviderKey,
        )

        val stored = preview.toLibraryItem(savedAtEpochMs = 42L)
        val reopened = stored.toMetaPreview()

        assertEquals(catalogProviderKey, stored.catalogMetaProviderKey)
        assertEquals(catalogProviderKey, reopened.catalogMetaProviderKey)
        assertEquals("tmdb:12345", reopened.id)
    }

    @Test
    fun detailSaveCarriesTheCatalogProviderIntoLibraryItem() {
        val catalogProviderKey = "catalog-provider-key"
        val details = MetaDetails(
            id = "tmdb:12345",
            type = "series",
            name = "Example Show",
        )

        val stored = details.toLibraryItem(
            savedAtEpochMs = 42L,
            catalogMetaProviderKey = catalogProviderKey,
        )

        assertEquals(catalogProviderKey, stored.catalogMetaProviderKey)
        assertEquals(catalogProviderKey, stored.toMetaPreview().catalogMetaProviderKey)
    }

    @Test
    fun legacyLibraryPayloadWithoutCatalogProviderStillDecodes() {
        val legacyJson = """
            {
                "id": "tt123",
                "type": "movie",
                "name": "Legacy Movie",
                "savedAtEpochMs": 42
            }
        """.trimIndent()

        val item = Json.decodeFromString<LibraryItem>(legacyJson)

        assertEquals(null, item.catalogMetaProviderKey)
    }
}
