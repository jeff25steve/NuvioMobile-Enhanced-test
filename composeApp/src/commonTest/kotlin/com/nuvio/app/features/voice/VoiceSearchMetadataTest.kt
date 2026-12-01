package com.nuvio.app.features.voice

import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceSearchMetadataTest {
    @Test
    fun releaseYearPrefersRawReleaseDateThenFallsBackToDisplayMetadata() {
        assertEquals(1999, voiceSearchReleaseYear("1999-03-31", "2000"))
        assertEquals(2021, voiceSearchReleaseYear(null, "2021–2023"))
        assertEquals(null, voiceSearchReleaseYear(null, "Coming soon"))
        assertEquals(null, voiceSearchReleaseYear("not-a-date", null))
    }

    @Test
    fun posterArtworkUrlsKeepPosterFirstAndRemoveDuplicates() {
        assertEquals(
            listOf("poster", "raw-poster", "landscape", "raw-landscape", "banner"),
            voiceSearchArtworkUrls(
                poster = "poster",
                rawPosterUrl = "raw-poster",
                landscapePoster = "landscape",
                rawLandscapePosterUrl = "raw-landscape",
                banner = "banner",
            ),
        )
        assertEquals(
            listOf("same", "landscape"),
            voiceSearchArtworkUrls(
                poster = "same",
                rawPosterUrl = "same",
                landscapePoster = "landscape",
                rawLandscapePosterUrl = " ",
                banner = null,
            ),
        )
    }

    @Test
    fun previewMetadataFlowsIntoVoiceCandidatesWithPosterFallbacks() {
        val candidate = MetaPreview(
            id = "arrival",
            type = "movie",
            name = "Arrival",
            poster = "poster",
            rawPosterUrl = "raw-poster",
            landscapePoster = "landscape",
            banner = "banner",
            logo = "official-logo",
            rawReleaseDate = "2016-11-11",
            releaseInfo = "2016",
            imdbRating = "7.9",
        ).toVoiceSearchCandidate(
            sourceLabel = "Internal source label",
            sourceIdentity = "source:arrival",
        )

        assertEquals(2016, candidate.releaseYear)
        assertEquals("7.9", candidate.imdbRating)
        assertEquals("official-logo", candidate.logoUrl)
        assertEquals("poster", candidate.artworkUrl)
        assertEquals(listOf("raw-poster", "landscape", "banner"), candidate.artworkFallbackUrls)
    }

    @Test
    fun onlyExplicitImdbExternalRatingsAreUsedAsFallback() {
        val preview = MetaPreview(
            id = "arrival",
            type = "movie",
            name = "Arrival",
            externalRatings = listOf(
                MetaExternalRating(source = "Rotten Tomatoes", value = 94.0),
                MetaExternalRating(source = "IMDb", value = 8.5),
            ),
        )
        assertEquals("8.5", preview.voiceSearchImdbRating())

        val directWins = preview.copy(imdbRating = "8.1")
        assertEquals("8.1", directWins.voiceSearchImdbRating())

        val invalidDirectUsesValidImdbFallback = preview.copy(imdbRating = "N/A")
        assertEquals("8.5", invalidDirectUsesValidImdbFallback.voiceSearchImdbRating())
    }

    @Test
    fun downloadedMetaDetailsUseTheSameExplicitImdbFallback() {
        val details = com.nuvio.app.features.details.MetaDetails(
            id = "arrival",
            type = "movie",
            name = "Arrival",
            externalRatings = listOf(
                MetaExternalRating(source = "Rotten Tomatoes", value = 94.0),
                MetaExternalRating(source = "IMDb", value = 8.5),
            ),
        )
        assertEquals("8.5", details.voiceSearchImdbRating())
    }

    @Test
    fun imdbRatingIsFiniteAndBoundedBeforeDisplay() {
        assertEquals("8.7", formatVoiceSearchImdbRating("8.67"))
        assertEquals("7.0", formatVoiceSearchImdbRating("7.0"))
        assertEquals(null, formatVoiceSearchImdbRating("not rated"))
        assertEquals(null, formatVoiceSearchImdbRating("10.1"))
        assertEquals(null, formatVoiceSearchImdbRating("NaN"))
    }
}
