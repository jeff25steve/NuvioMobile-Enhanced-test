package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class AddonMetaDiagnosticTest {
    @Test
    fun onlyKnownMediaCategoriesAreEmitted() {
        assertEquals("movie", addonMetaDiagnosticType(" MOVIE "))
        assertEquals("series", addonMetaDiagnosticType("tv"))
        assertEquals("anime", addonMetaDiagnosticType("anime"))
        assertEquals("other", addonMetaDiagnosticType("series/synthetic-private-path"))
        assertEquals("other", addonMetaDiagnosticType("https://example.test/secret"))
    }

    @Test
    fun exceptionMessageAndCauseNeverEnterCategory() {
        val error = IllegalStateException("synthetic-private-url", IllegalArgumentException("synthetic-private-cause"))
        val category = addonMetaDiagnosticError(error)
        assertEquals("IllegalStateException", category)
        assertFalse(category.contains("synthetic"))
    }
    @Test
    fun lightweightFailureNeverIncludesSignedUrlOrExceptionPayload() {
        val secret = "https://user:private@example.test/addon/private-path?token=synthetic-secret"
        val error = IllegalStateException(secret, IllegalArgumentException("private-response"))
        val request = lightweightMetaFailureDiagnostic(LightweightMetaFailure.Request, "movie", error)
        val parse = lightweightMetaFailureDiagnostic(LightweightMetaFailure.Parse, "series/$secret", error)
        assertEquals("Lightweight meta request failed type=movie category=IllegalStateException", request)
        assertEquals("Lightweight meta parse failed type=other category=IllegalStateException", parse)
        listOf(request, parse).forEach {
            assertFalse(it.contains("https"))
            assertFalse(it.contains("private"))
            assertFalse(it.contains("synthetic-secret"))
        }
    }

    @Test
    fun lightweightMismatchNeverIncludesProviderNameOrTitleIdentity() {
        assertEquals("Rejected mismatched lightweight meta requested=movie received=other",
            lightweightMetaMismatchDiagnostic("movie", "series/synthetic-private-path"))
    }

    @Test
    fun lightweightThrottleReportsOnlyKnownStatusAndBoundedDelay() {
        assertEquals("Background lookups paused status=429 for 30s", lightweightMetaThrottleDiagnostic(429, 30_000L))
        assertEquals("Background lookups paused status=503 for 900s", lightweightMetaThrottleDiagnostic(503, 900_000L))
    }
    @Test
    fun profileMetadataHydrationLogsNeverIncludeTitleOrProviderThrowablePayload() {
        val privateError = IllegalStateException("https://example.test/manifest?token=synthetic-secret",
            IllegalArgumentException("private-title-and-response"))
        assertEquals("Failed to hydrate profile metadata category=IllegalStateException",
            profileMetadataHydrationDiagnostic(ProfileMetadataHydrationFailure.Poster, privateError))
        assertEquals("Failed to hydrate profile title facts category=IllegalStateException",
            profileMetadataHydrationDiagnostic(ProfileMetadataHydrationFailure.TitleFacts, privateError))
    }
}
