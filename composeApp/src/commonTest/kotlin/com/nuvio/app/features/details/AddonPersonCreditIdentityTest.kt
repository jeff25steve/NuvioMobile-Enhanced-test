package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AddonPersonCreditIdentityTest {
    private fun response(vararg credits: String) = """
        {"meta":{"id":"tmdb:17419","type":"person","name":"Example","credits":[${credits.joinToString(",")}]}}
    """.trimIndent()

    @Test
    fun exactImdbAliasUsesFirstProviderRouteAndRecoversMissingArtwork() {
        val result = assertNotNull(parseAddonPersonMetadata(response(
            """{"id":"imdb:tt1234567","type":"movie","name":"First route"}""",
            """{"id":"tmdb:42","type":"movie","name":"Next movie"}""",
            """{"id":"tt1234567","type":"movie","name":"Duplicate alias","poster":"https://example.test/verified.jpg","background":"https://example.test/wide.jpg"}""",
            """{"id":"imdb:tt1234567","type":"movie","name":"Later alias","poster":"https://example.test/later.jpg"}""",
        ), 17419, "admitted-provider"))
        assertEquals(listOf("imdb:tt1234567", "tmdb:42"), result.orderedCredits.map { it.id })
        val film = result.orderedCredits.first()
        assertEquals("First route", film.name)
        assertEquals("https://example.test/verified.jpg", film.poster)
        assertEquals("https://example.test/wide.jpg", film.banner)
        assertEquals("admitted-provider", film.preferredMetaProviderKey)
        assertEquals("admitted-provider", film.catalogMetaProviderKey)
        assertEquals(result.orderedCredits, result.person.movieCredits)
    }

    @Test
    fun knownArtworkAndExactProviderOrderAreNeverOverwritten() {
        val result = assertNotNull(parseAddonPersonMetadata(response(
            """{"id":"tt1234567","type":"series","name":"Series","poster":"https://example.test/original.jpg"}""",
            """{"id":"tmdb:42","type":"movie","name":"Movie"}""",
            """{"id":"imdb:tt1234567","type":"series","name":"Alias","poster":"https://example.test/new.jpg","background":"https://example.test/scene.jpg"}""",
            """{"id":"tmdb:42","type":"movie","name":"Duplicate","poster":"https://example.test/movie.jpg"}""",
        ), 17419, "provider"))
        assertEquals(listOf("tt1234567","tmdb:42"), result.orderedCredits.map { it.id })
        assertEquals("https://example.test/original.jpg", result.person.tvCredits.single().poster)
        assertEquals("https://example.test/scene.jpg", result.person.tvCredits.single().banner)
        // Existing opaque exact-ID duplicate behavior is unchanged.
        assertNull(result.person.movieCredits.single().poster)
    }

    @Test
    fun incompatibleTypesOpaqueIdsAndEpisodeSuffixesNeverExchangeArtwork() {
        val result = assertNotNull(parseAddonPersonMetadata(response(
            """{"id":"tt1234567","type":"movie","name":"Movie"}""",
            """{"id":"imdb:tt1234567","type":"series","name":"Series","poster":"https://example.test/series.jpg"}""",
            """{"id":"imdb:tt1234567:1:2","type":"movie","name":"Opaque suffix","poster":"https://example.test/episode.jpg"}""",
            """{"id":"tmdb:1234567","type":"movie","name":"Different namespace","poster":"https://example.test/other.jpg"}""",
            """{"id":"imdb:tt1234567","type":"movie","name":"Unsafe alias","poster":"https://user:password@example.test/private.jpg","background":"file:///private.jpg"}""",
        ), 17419, "provider"))
        assertEquals(4, result.orderedCredits.size)
        assertNull(result.orderedCredits.first().poster)
        assertNull(result.orderedCredits.first().banner)
        assertEquals("https://example.test/series.jpg", result.person.tvCredits.single().poster)
        assertEquals(listOf("tt1234567","imdb:tt1234567:1:2","tmdb:1234567"), result.person.movieCredits.map { it.id })
    }
}
