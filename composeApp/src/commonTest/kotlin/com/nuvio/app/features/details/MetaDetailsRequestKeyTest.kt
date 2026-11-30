package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class MetaDetailsRequestKeyTest {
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
    }
}
