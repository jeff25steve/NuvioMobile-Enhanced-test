package com.nuvio.app.features.tmdb

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class TmdbDetailEnrichmentSettingsTest {
    @Test
    fun missingEnabledPreferenceDefaultsToRichMetadata() {
        assertEquals(true, resolveTmdbEnabledPreference(null))
    }

    @Test
    fun explicitEnabledPreferenceIsPreserved() {
        assertEquals(true, resolveTmdbEnabledPreference(true))
        assertEquals(false, resolveTmdbEnabledPreference(false))
    }

    @Test
    fun enrichmentCacheKeySeparatesOptionalPayloads() {
        fun key(
            useTrailers: Boolean = true,
            useMoreLikeThis: Boolean = true,
            useCollections: Boolean = true,
        ) = tmdbEnrichmentCacheKey(
            tmdbId = "438631",
            mediaType = "movie",
            normalizedLanguage = "en-US",
            titleLanguage = "app",
            useTrailers = useTrailers,
            useMoreLikeThis = useMoreLikeThis,
            useCollections = useCollections,
        )

        val complete = key()
        assertNotEquals(complete, key(useTrailers = false))
        assertNotEquals(complete, key(useMoreLikeThis = false))
        assertNotEquals(complete, key(useCollections = false))
        assertEquals(complete, key())
    }
}
