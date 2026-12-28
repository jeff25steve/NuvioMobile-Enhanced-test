package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DetailSupplementalFactsTest {
    private val base = MetaDetails("tt1234567", "movie", "Example")

    @Test
    fun fullGenreAndAwardFieldsRemainAvailableWithoutInventingValues() {
        val meta = base.copy(
            genres = listOf(" Drama ", "Science Fiction", "", "Crime", "Mystery", "Drama", "Thriller"),
            awards = "  Two awards and five nominations  ",
        )
        assertEquals(
            DetailSupplementalFacts("Drama • Science Fiction • Crime • Mystery • Thriller", "Two awards and five nominations", null),
            detailSupplementalFacts(meta),
        )
        assertTrue(hasDetailSupplementalFacts(meta))
        assertTrue(hasDetailSupplementalFacts(base.copy(genres = listOf("Drama"))))
        assertTrue(hasDetailSupplementalFacts(base.copy(awards = "One award")))
        assertFalse(hasDetailSupplementalFacts(base.copy(genres = listOf(" ", ""), awards = " ")))
    }

    @Test
    fun onlyAValidatedExplicitHttpsWebsiteMakesAnAdditionalFieldAvailable() {
        val safe = "https://example.org/title"
        val meta = base.copy(website = " $safe ")
        assertEquals(safe, detailSupplementalFacts(meta).websiteUrl)
        assertTrue(hasDetailSupplementalFacts(meta))
        for (invalid in listOf(
            "http://example.org/title",
            "https://user:password@example.org/title",
            "https://example.org/title?token=redacted",
            "https://example.org/title#secret",
            "https:///title",
            "https://example.org:99999/title",
            "https://example.org/a b",
            "https://example.org/${"x".repeat(513)}",
        )) {
            val rejected = base.copy(website = invalid)
            assertNull(detailSupplementalFacts(rejected).websiteUrl, invalid.substringBefore('?'))
            assertFalse(hasDetailSupplementalFacts(rejected))
        }
    }

    @Test
    fun supplementalFieldsRemainBoundedAndWebsiteCanBeExplicitlyExcluded() {
        val maximumGenres = List(64) { "Genre ${it + 1}" }
        val bounded = base.copy(genres = maximumGenres, awards = "A".repeat(8192), website = "https://example.org")
        assertEquals(maximumGenres.joinToString(" • "), detailSupplementalFacts(bounded).genreText)
        assertEquals(bounded.awards, detailSupplementalFacts(bounded).awardsText)
        assertNull(detailSupplementalFacts(bounded, includeWebsite = false).websiteUrl)
        assertFalse(hasDetailSupplementalFacts(base.copy(website = bounded.website), includeWebsite = false))

        val oversized = base.copy(genres = maximumGenres + "Extra", awards = "A".repeat(8193))
        assertEquals(DetailSupplementalFacts(null, null, null), detailSupplementalFacts(oversized))
        assertFalse(hasDetailSupplementalFacts(oversized))
        val invalid = base.copy(genres = listOf("B".repeat(129), "Bad\u0000", "Valid"), awards = "A\u202eB")
        assertEquals("Valid", detailSupplementalFacts(invalid).genreText)
        assertNull(detailSupplementalFacts(invalid).awardsText)
    }
}
