package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MetaDetailsRequestKeyTest {
    @Test
    fun `metadata response must match the requested item identity`() {
        val response = MetaDetails(id = "tt123", type = "movie", name = "Example Movie")

        assertTrue(isMetaForRequestedItem(response, "movie", "tt123"))
        assertTrue(isMetaForRequestedItem(response, "MOVIE", "tt123"))
        assertFalse(isMetaForRequestedItem(response, "series", "tt123"))
        assertFalse(isMetaForRequestedItem(response, "movie", "tt456"))
    }

    @Test
    fun providerPinsIsolateMetadataCacheEntriesWithoutChangingUnpinnedKeys() {
        assertEquals("movie:tt123", metaDetailsRequestKey("movie", "tt123", null))
        assertNotEquals(
            metaDetailsRequestKey("movie", "tt123", "provider-a"),
            metaDetailsRequestKey("movie", "tt123", "provider-b"),
        )
        assertEquals(
            "movie:tt123:provider:provider-a",
            metaDetailsRequestKey("movie", "tt123", "provider-a"),
        )
        assertEquals(
            "movie:tt123:catalog-provider:catalog-a",
            metaDetailsRequestKey("movie", "tt123", null, "catalog-a"),
        )
        assertNotEquals(
            metaDetailsRequestKey("movie", "tt123", null, "catalog-a"),
            metaDetailsRequestKey("movie", "tt123", null, "catalog-b"),
        )
        assertNotEquals(
            metaDetailsRequestKey("movie", "tt123", "voice-a", "catalog-a"),
            metaDetailsRequestKey("movie", "tt123", "voice-a", "catalog-b"),
        )
    }
    @Test
    fun tmdbEnrichmentRetainsOriginalCatalogIdWhenProviderLookupUsesResolvedImdbId() {
        assertEquals(
            "tmdb:12345",
            tmdbEnrichmentFallbackItemId(
                originalItemId = "tmdb:12345",
                resolvedLookupId = "tt9876543",
            ),
        )
    }

    @Test
    fun tmdbEnrichmentUsesResolvedIdWhenOriginalItemIsNotTmdb() {
        assertEquals(
            "tt9876543",
            tmdbEnrichmentFallbackItemId(
                originalItemId = "mal:12345",
                resolvedLookupId = "tt9876543",
            ),
        )
    }

}
