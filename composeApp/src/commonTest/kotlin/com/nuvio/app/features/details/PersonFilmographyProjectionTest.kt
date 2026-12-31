package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PersonFilmographyProjectionTest {
    private val movieA = MetaPreview("same-id", "movie", "Movie A", rawReleaseDate = "2021-01-02")
    private val movieB = MetaPreview("movie-b", "movie", "Movie B", rawReleaseDate = "2029-01-02")
    private val seriesA = MetaPreview("same-id", "series", "Series A", rawReleaseDate = "2022-01-02")
    private val seriesB = MetaPreview("series-b", "series", "Series B", rawReleaseDate = "2029-02-02")

    @Test
    fun allRetainsOriginalIdentityAndOrderWhileTypedViewsPreserveRelativeOrder() {
        val projection = personFilmographyProjection(listOf(movieB, movieA, movieB), listOf(seriesB, seriesA))
        assertTrue(projection.canFilter)
        assertSame(projection.allCredits, projection.select(PersonFilmographyKind.All))
        assertEquals(listOf(movieB, movieA, seriesB, seriesA), projection.allCredits)
        assertEquals(listOf(movieB, movieA), projection.select(PersonFilmographyKind.Movies))
        assertEquals(listOf(seriesB, seriesA), projection.select(PersonFilmographyKind.Series))
        // Same provider ID in a different media namespace is a separate title.
        assertEquals(movieA.id, seriesA.id)
        assertEquals(4, projection.allCredits.size)
        val providerOrder = listOf(seriesA, movieA, seriesB, movieB)
        assertSame(providerOrder, projection.filterRail(providerOrder, PersonFilmographyKind.All))
        assertEquals(listOf(movieA, movieB), projection.filterRail(providerOrder, PersonFilmographyKind.Movies))
        assertEquals(listOf(seriesA, seriesB), projection.filterRail(providerOrder, PersonFilmographyKind.Series))
    }

    @Test
    fun emptyOrOneKindDoesNotOfferFilterAndRetainsAllTitles() {
        for ((movies, series) in listOf(
            emptyList<MetaPreview>() to emptyList(),
            listOf(movieA) to emptyList(),
            emptyList<MetaPreview>() to listOf(seriesA),
        )) {
            val projection = personFilmographyProjection(movies, series)
            assertFalse(projection.canFilter)
            assertEquals(PersonFilmographyKind.All, projection.effective(PersonFilmographyKind.Movies))
            assertEquals(PersonFilmographyKind.All, projection.effective(PersonFilmographyKind.Series))
            assertSame(projection.allCredits, projection.select(PersonFilmographyKind.Movies))
            assertSame(projection.allCredits, projection.select(PersonFilmographyKind.Series))
        }
    }

    @Test
    fun conflictingCreditMembershipIsNeverGuessedAndRemainsInAll() {
        val conflicting = MetaPreview("shared", "movie", "Ambiguous supplied credit")
        val projection = personFilmographyProjection(
            listOf(conflicting, movieA),
            listOf(conflicting.copy(name = "Conflicting duplicate"), seriesA),
        )
        assertTrue(projection.canFilter)
        assertEquals(listOf(conflicting, movieA, seriesA), projection.allCredits)
        assertEquals(listOf(movieA), projection.select(PersonFilmographyKind.Movies))
        assertEquals(listOf(seriesA), projection.select(PersonFilmographyKind.Series))
        val noDistinctMovies = personFilmographyProjection(listOf(conflicting), listOf(conflicting, seriesA))
        assertFalse(noDistinctMovies.canFilter)
        assertEquals(listOf(conflicting, seriesA), noDistinctMovies.allCredits)
    }

    @Test
    fun filteringKeepsOriginalDatesAndProviderPayloadForEveryResult() {
        val movie = movieA.copy(preferredMetaProviderKey = "fixture-movie-provider")
        val series = seriesB.copy(preferredMetaProviderKey = "fixture-series-provider")
        val projection = personFilmographyProjection(listOf(movie), listOf(series))
        assertSame(movie, projection.select(PersonFilmographyKind.Movies).single())
        assertSame(series, projection.select(PersonFilmographyKind.Series).single())
        assertEquals("2021-01-02", projection.select(PersonFilmographyKind.Movies).single().rawReleaseDate)
        assertEquals("2029-02-02", projection.select(PersonFilmographyKind.Series).single().rawReleaseDate)
    }

    @Test
    fun aVerifiedContinuationCanExposeEmptyCategoryWithoutInventingMembership() {
        val projection = personFilmographyProjection(listOf(movieA), emptyList())
        assertFalse(projection.canFilter)
        assertEquals(PersonFilmographyKind.Series, projection.effective(PersonFilmographyKind.Series, allowUnloaded = true))
        assertTrue(projection.filterRail(projection.allCredits, PersonFilmographyKind.Series, allowUnloaded = true).isEmpty())
        assertEquals(listOf(movieA), projection.filterRail(projection.allCredits, PersonFilmographyKind.Movies, allowUnloaded = true))
        assertSame(projection.allCredits, projection.filterRail(projection.allCredits, PersonFilmographyKind.All, allowUnloaded = true))
    }
}
