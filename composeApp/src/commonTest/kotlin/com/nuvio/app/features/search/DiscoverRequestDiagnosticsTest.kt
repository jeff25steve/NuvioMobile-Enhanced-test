package com.nuvio.app.features.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNotEquals

class DiscoverRequestDiagnosticsTest {
    @Test
    fun requestContextDoesNotPrintOpaqueCatalogIdentityOrProviderSecrets() {
        val secret = "https://user:pass@example.invalid/private/path-token/manifest.json?apiKey=query-token"
        val first = discoverRequestDiagnostic(secret, server = false, reset = true, genreSelected = true, skip = 0)
        val repeated = discoverRequestDiagnostic(secret, server = false, reset = false, genreSelected = false, skip = 100)
        for (marker in listOf("https://", "user:pass", "example.invalid", "path-token", "query-token", "manifest.json")) {
            assertFalse(first.contains(marker), marker)
            assertFalse(repeated.contains(marker), marker)
        }
        assertTrue(first.contains("source=addon"))
        assertTrue(first.contains("reset=true"))
        assertTrue(first.contains("genreSelected=true"))
        assertTrue(repeated.contains("skip=100"))
        assertEquals(first.substringAfter("catalog=").substringBefore(' '), repeated.substringAfter("catalog=").substringBefore(' '))
        val different = discoverRequestDiagnostic(secret + "changed", server = true, reset = true, genreSelected = false, skip = 0)
        assertTrue(different.contains("source=server"))
        assertNotEquals(first.substringAfter("catalog=").substringBefore(' '), different.substringAfter("catalog=").substringBefore(' '))
    }

    @Test
    fun failureContextKeepsCategoryAndNeverPrintsThrowableMessage() {
        val failure = IllegalStateException("GET https://example.invalid/path-token?apiKey=query-token failed")
        assertEquals("IllegalStateException", discoverFailureKind(failure))
    }
}
