package com.nuvio.app.features.tmdb

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TmdbServiceTest {
    @Test
    fun v3ApiKeyUsesTheApiKeyQueryParameter() {
        val request = buildTmdbRequest(
            endpoint = "find/tt1234567",
            credential = "v3-api-key",
            query = mapOf("external_source" to "imdb_id"),
        )

        assertEquals(TmdbAuthMode.V3_API_KEY, request?.authMode)
        assertEquals(
            "https://api.themoviedb.org/3/find/tt1234567?api_key=v3-api-key&external_source=imdb_id",
            request?.url,
        )
        assertTrue(request?.headers.isNullOrEmpty())
    }

    @Test
    fun v4ReadAccessTokenUsesBearerAuthenticationWithoutAnApiKeyParameter() {
        val token = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJ0bWRiIn0.signature"
        val request = buildTmdbRequest(
            endpoint = "find/tt1234567",
            credential = token,
            query = mapOf("external_source" to "imdb_id"),
        )

        assertEquals(TmdbAuthMode.V4_BEARER, request?.authMode)
        assertEquals(mapOf("Authorization" to "Bearer $token"), request?.headers)
        assertEquals(
            "https://api.themoviedb.org/3/find/tt1234567?external_source=imdb_id",
            request?.url,
        )
        assertFalse(request?.url.orEmpty().contains("api_key="))
    }

    @Test
    fun prefixedV4ReadAccessTokenIsNormalizedToBearerAuthentication() {
        val token = "eyJhbGciOiJIUzI1NiJ9.eyJpc3MiOiJ0bWRiIn0.signature"
        val request = buildTmdbRequest(
            endpoint = "movie/550",
            credential = "  Bearer $token  ",
        )

        assertEquals(TmdbAuthMode.V4_BEARER, request?.authMode)
        assertEquals(mapOf("Authorization" to "Bearer $token"), request?.headers)
        assertFalse(request?.url.orEmpty().contains("api_key="))
    }

    @Test
    fun blankCredentialDoesNotBuildARequestOrAnEmptyApiKeyParameter() {
        assertNull(buildTmdbRequest(endpoint = "find/tt1234567", credential = "  "))
        assertFalse(buildTmdbUrl(endpoint = "find/tt1234567", apiKey = " ").contains("api_key="))
    }

    @Test
    fun bearerDetectionRequiresThreeNonEmptyBase64UrlSegments() {
        assertTrue(isTmdbReadAccessToken("header.payload.signature"))
        assertFalse(isTmdbReadAccessToken("not-a-v4-read-token"))
        assertFalse(isTmdbReadAccessToken("header.payload"))
        assertFalse(isTmdbReadAccessToken("header..signature"))
    }

    @Test
    fun catalogueIdPrefixNormalizationIsCaseInsensitive() {
        assertEquals("603", normalizeTmdbInputId("TMDB:603"))
        assertEquals("603", normalizeTmdbInputId("Movie:603"))
        assertEquals("603", normalizeTmdbInputId("SERIES:603:1:2"))
        assertEquals("603", normalizeTmdbInputId("tmdb:603/extra"))
    }

    @Test
    fun restoringPersistedTmdbToImdbMappingAlsoRestoresReverseLookupKey() {
        assertEquals(
            "tt0133093:movie",
            restoredImdbToTmdbCacheKey(
                tmdbToImdbCacheKey = "603:movie",
                imdbId = "tt0133093",
            ),
        )
    }

    @Test
    fun reverseLookupRestoreRejectsMalformedPersistedIdentifiers() {
        assertNull(restoredImdbToTmdbCacheKey("not-a-cache-key", "tt0133093"))
        assertNull(restoredImdbToTmdbCacheKey("603:movie", "not-an-imdb-id"))
        assertNull(restoredImdbToTmdbCacheKey("603:unknown", "tt0133093"))
    }

    @Test
    fun reverseLookupRestoreNormalizesUppercaseImdbIdentifiers() {
        assertEquals(
            "tt0133093:movie",
            restoredImdbToTmdbCacheKey(
                tmdbToImdbCacheKey = "603:movie",
                imdbId = "TT0133093",
            ),
        )
    }
}
