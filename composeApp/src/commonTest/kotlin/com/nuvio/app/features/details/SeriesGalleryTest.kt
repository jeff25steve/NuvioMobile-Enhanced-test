package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbSettings
import kotlin.test.*

class SeriesGalleryTest {
    private val source = MetaDetails("tt5753856", "series", "Dark", tvMazeShowId = 17861)
    private val settings = TmdbSettings()
    private val host = "https://static.tvmaze.com/uploads/images/original_untouched/"
    private fun image(type: String, key: String, w: Int, h: Int, main: Boolean = false) =
        """{"type":"$type","main":$main,"resolutions":{"original":{"url":"$host$key.jpg","width":$w,"height":$h}}}"""

    @Test fun recoversBothFormatsByShapeResolutionAndProviderPreference() {
        val entries = listOf(image("background", "small", 640, 360, true), image("banner", "b", 1280, 720),
            image("background", "bad", 600, 900, true), image("poster", "p", 600, 900),
            image("background", "wide", 1920, 1080), image("background", "primary", 1920, 1080, true))
        for (order in listOf(entries, entries.reversed())) {
            val result = source.withSeriesGallery(order.joinToString(",", "[", "]"), settings)
            assertEquals(source.copy(background = host + "primary.jpg", poster = host + "p.jpg"), result)
        }
    }

    @Test fun neverReplacesProviderArtworkOrAcceptsUntrustedOrOversizeImages() {
        val item = source.copy(poster = "custom")
        val photo = image("background", "x", 1600, 900)
        val invalid = listOf(photo.replace("tvmaze.com/", "tvmaze.com.evil/"), image("background", "big", 20000, 11250),
            image("poster", "normal", 480, 720), image("background", "../outside", 1280, 720))
        assertEquals(item, item.withSeriesGallery(invalid.joinToString(",", "[", "]"), settings))
        assertEquals(item.copy(background = host + "x.jpg"), item.withSeriesGallery("[$photo]", settings))
        assertEquals(item, item.withSeriesGallery("[$photo]", settings.copy(useArtwork = false)))
    }

    @Test fun skipsCompleteUnverifiedOrDisabledTitles() {
        assertNull(source.copy(poster = "p", background = "b").galleryId(settings))
        assertNull(source.copy(tvMazeShowId = null).galleryId(settings))
        assertNull(source.copy(type = "movie").galleryId(settings))
        assertNull(source.galleryId(settings.copy(enabled = false)))
        assertNull(source.galleryId(settings.copy(useArtwork = false)))
        assertEquals(17861, source.copy(poster = "p", background = "p").galleryId(settings))
    }
    private val artworkOnly = TmdbSettings(
        useBasicInfo = false, useDetails = false, useCredits = false, useProductions = false,
        useNetworks = false, useEpisodes = false, useEpisodeRatings = false,
        useSeasonPosters = false, useMoreLikeThis = false, useCollections = false,
    )

    @Test fun missingLandscapeAloneAdmitsVerifiedShowAndRecoversGallery() {
        val existing = source.copy(tvMazeShowId = null, poster = "provider-poster")
        assertEquals("", OpenMetadata.mazeQuery(existing, artworkOnly))
        val response = """{"id":17861,"externals":{"imdb":"tt5753856"}}"""
        val verified = existing.withMazeDetails(response, "tt5753856", artworkOnly, 17861)
        assertEquals(17861, verified.galleryId(artworkOnly))
        assertEquals("provider-poster", verified.poster)
        assertEquals(verified.copy(background = host + "landscape.jpg"),
            verified.withSeriesGallery("[${image("background", "landscape", 1920, 1080)}]", artworkOnly))
    }

    @Test fun aPosterReusedAsLandscapeIsAnArtworkGapEvenWhenNotBlank() {
        val existing = source.copy(tvMazeShowId = null, poster = "provider-poster", background = "provider-poster")
        assertEquals("", OpenMetadata.mazeQuery(existing, artworkOnly))
        val response = """{"id":17861,"externals":{"imdb":"tt5753856"}}"""
        val verified = existing.withMazeDetails(response, "tt5753856", artworkOnly, 17861)
        assertEquals(17861, verified.galleryId(artworkOnly))
        assertEquals("provider-poster", verified.background)
        assertNull(OpenMetadata.mazeQuery(verified, artworkOnly))
    }

    @Test fun completeDisabledAndMismatchedShowNeverAcquireArtworkRoute() {
        val complete = source.copy(tvMazeShowId = null, poster = "provider-poster", background = "provider-landscape")
        assertNull(OpenMetadata.mazeQuery(complete, artworkOnly))
        val response = """{"id":17861,"externals":{"imdb":"tt5753856"}}"""
        assertEquals(complete, complete.withMazeDetails(response, "tt5753856", artworkOnly, 17861))
        val missing = complete.copy(background = null)
        assertNull(OpenMetadata.mazeQuery(missing, artworkOnly.copy(useArtwork = false)))
        assertNull(missing.withMazeDetails(response, "tt0000000", artworkOnly, 17861).galleryId(artworkOnly))
        assertNull(missing.withMazeDetails(response, "tt5753856", artworkOnly, 1).galleryId(artworkOnly))
        assertNull(missing.withMazeDetails(response, "tt5753856", artworkOnly.copy(enabled = false), 17861).galleryId(artworkOnly))
    }

    @Test fun artworklessVerifiedShowStillRetainsItsGalleryIdentity() {
        val existing = source.copy(tvMazeShowId = null, poster = null, background = null)
        assertEquals("", OpenMetadata.mazeQuery(existing, artworkOnly))
        val response = """{"id":17861,"externals":{"imdb":"tt5753856"}}"""
        val verified = existing.withMazeDetails(response, "tt5753856", artworkOnly, 17861)
        assertEquals(17861, verified.galleryId(artworkOnly))
        assertNull(verified.poster)
        assertNull(verified.background)
    }

}
