package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbSettings
import kotlin.test.*

class PublicLocalPreviewFactsTest {
    private val movie = MetaDetails("tt0133093", "movie", "The Matrix")
    private val settings = TmdbSettings()
    private fun preview(runtime: String? = "136 min", release: String? = "1999", rawDate: String? = null) =
        MetaPreview(movie.id, movie.type, movie.name, runtime = runtime, releaseInfo = release, rawReleaseDate = rawDate)

    @Test fun exactCachedPreviewsFillMissingMovieFactsWithoutPublicRequest() {
        val result = movie.withCatalogGaps(sequenceOf(preview(), preview("2h 16m", null, "1999-03-31")), movie.id, settings)
        assertEquals("136m", result.runtime)
        assertEquals("1999", result.releaseInfo)
        assertEquals(movie.id, result.id)
    }

    @Test fun existingProviderFieldsAndDisabledSettingsRemainAuthoritative() {
        val complete = movie.copy(runtime = "120m", releaseInfo = "1998")
        assertEquals(complete, complete.withCatalogGaps(sequenceOf(preview()), movie.id, settings))
        val disabled = settings.copy(useBasicInfo = false, useDetails = false, useArtwork = false)
        assertEquals(movie, movie.withCatalogGaps(sequenceOf(preview()), movie.id, disabled))
    }

    @Test fun conflictsMalformedValuesAndWrongIdentityMustNotFabricateFacts() {
        val bad = listOf(preview("136 movies", "1999–2001"), preview("999999999h", "x1999"),
            preview("1h 99m", null, "1999-02-31"), preview("0m", null), preview().copy(id = "tt0000000"),
            preview().copy(type = "series"))
        assertEquals(movie, movie.withCatalogGaps(bad.asSequence(), movie.id, settings))
        val conflict = listOf(preview("136m", "1999"), preview("120m", "2000"))
        assertEquals(movie, movie.withCatalogGaps(conflict.asSequence(), movie.id, settings))
        val internallyConflicting = sequenceOf(preview(null, "1999", "2000-01-01"), preview(null, "1999"))
        assertNull(movie.withCatalogGaps(internallyConflicting, movie.id, settings).releaseInfo)

    }

    @Test fun exactSeriesYearIsUsefulButMovieRuntimeIsNotInheritedBySeries() {
        val series = movie.copy(type = "series")
        val item = preview().copy(type = "series")
        val result = series.withCatalogGaps(sequenceOf(item), series.id, settings)
        assertEquals("1999", result.releaseInfo)
        assertNull(result.runtime)
    }

    @Test fun factOnlyGapStillUsesTheExactLocalCatalogPath() {
        val factOnly = movie.copy(poster = "https://example.test/p", background = "https://example.test/b",
            logo = "https://example.test/l", description = "Known", genres = listOf("Action"))
        val localOnly = settings.copy(useCredits = false, useProductions = false, useNetworks = false,
            useCollections = false, useMoreLikeThis = false, useArtwork = false)
        assertTrue(factOnly.hasCatalogGaps(localOnly))
        assertEquals(factOnly.copy(runtime = "136m", releaseInfo = "1999"),
            factOnly.withCatalogGaps(sequenceOf(preview()), movie.id, localOnly))
        assertFalse(factOnly.hasCatalogGaps(localOnly.copy(useBasicInfo = false, useDetails = false)))
    }
}
