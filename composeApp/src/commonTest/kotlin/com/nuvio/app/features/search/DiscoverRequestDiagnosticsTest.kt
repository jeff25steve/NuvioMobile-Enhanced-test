package com.nuvio.app.features.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNotEquals

class DiscoverRequestDiagnosticsTest {
    @Test
    fun requestContextUsesOnlyLocalGenerationAndSafeFields() {
        val secret = "https://user:pass@example.invalid/private/path-token/manifest.json?apiKey=query-token"
        val first = discoverRequestDiagnostic(17, server = false, mediaType = secret, reset = true, genreSelected = true, skip = 0)
        val repeated = discoverRequestDiagnostic(17, server = false, mediaType = " TV ", reset = false, genreSelected = false, skip = 100)
        for (marker in listOf("https://", "user:pass", "example.invalid", "path-token", "query-token", "manifest.json", "catalog=")) {
            assertFalse(first.contains(marker), marker)
            assertFalse(repeated.contains(marker), marker)
        }
        assertTrue(first.contains("source=addon"))
        assertTrue(first.contains("category=other"))
        assertTrue(first.contains("generation=17"))
        assertTrue(first.contains("reset=true"))
        assertTrue(first.contains("genreSelected=true"))
        assertTrue(repeated.contains("category=series"))
        assertTrue(repeated.contains("skip=100"))
        assertEquals(first.substringAfter("generation=").substringBefore(' '), repeated.substringAfter("generation=").substringBefore(' '))
        val different = discoverRequestDiagnostic(19, server = true, mediaType = "movie", reset = true, genreSelected = false, skip = 0)
        assertTrue(different.contains("source=server"))
        assertNotEquals(first.substringAfter("generation=").substringBefore(' '), different.substringAfter("generation=").substringBefore(' '))
    }

    @Test
    fun refreshContextNeverPrintsProviderMediaTypeOrCatalogIdentity() {
        val rawType = "https://example.invalid/path-token?apiKey=query-token"
        val prepared = discoverRefreshDiagnostic(
            server = false, mediaType = rawType, genreSelected = true, sourceCount = 3, itemCount = 0, nextSkip = null,
        )
        assertEquals("source=addon category=other genreSelected=true sources=3 items=0 nextSkip=null", prepared)
        val reused = discoverRefreshDiagnostic(
            server = true, mediaType = "anime", genreSelected = false, sourceCount = 2, itemCount = 40, nextSkip = 80,
        )
        assertEquals("source=server category=anime genreSelected=false sources=2 items=40 nextSkip=80", reused)
        assertEquals("source=none category=none genreSelected=false sources=0 items=0 nextSkip=null",
            discoverRefreshDiagnostic(null, null, false, 0, 0, null))
    }

    @Test
    fun failureContextKeepsCategoryAndNeverPrintsThrowableMessage() {
        val failure = IllegalStateException("GET https://example.invalid/path-token?apiKey=query-token failed")
        assertEquals("IllegalStateException", discoverFailureKind(failure))
    }
}
