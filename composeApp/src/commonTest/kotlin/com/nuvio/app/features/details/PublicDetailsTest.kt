package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbSettings
import kotlin.test.*

class PublicDetailsTest {
    @Test fun exactCatalogMatchesRecoverArtAndTextWithoutChangingPlaybackOrHomeOverlays() {
        val movie = MetaDetails("tmdb:603", "movie", "The Matrix", imdbId = "tt0133093", logo = "existing")
        val item = MetaPreview("imdb:tt0133093", "movie", "Matrix",
            poster = "https://home.example/custom", rawPosterUrl = "https://images.example/matrix",
            customPosterOverlayApplied = true, banner = "https://images.example/wide", logo = "https://images.example/logo",
            description = "Summary", genres = listOf("Action"))
        val result = movie.withCatalogGaps(sequenceOf(item.copy(type = "series", description = "Wrong"), item), movie.id, settings)
        assertEquals(movie.copy(poster = item.rawPosterUrl, background = item.banner, description = item.description,
            genres = item.genres), result)
        assertEquals(movie, movie.withCatalogGaps(sequenceOf(item), "tt0000001", settings))
        assertEquals(movie, movie.withCatalogGaps(sequenceOf(item), movie.id, settings.copy(useArtwork = false, useBasicInfo = false)))
    }

    @Test fun catalogRejectsUnsafeArtAndConflictingSummaries() {
        val first = MetaPreview(base.id, base.type, base.name, poster = "file:///tmp/x", description = "One")
        val second = first.copy(poster = "https://user:password@images.example/a", description = "Two")
        assertEquals(base, base.withCatalogGaps(sequenceOf(first, second), base.id, settings))
        assertEquals(base, base.withCatalogGaps(sequenceOf(first.copy(id = "tt0000001")), base.id, settings))
    }

    @Test fun typographyCanDifferButEpisodeNumbersAndWordsMustAgree() {
        val show = base.copy(id = "tt4574334", name = "Stranger Things")
        val episode = show.videos.first().copy(title = "Chapter One:  The Vanishing of Will Byers", overview = "  ")
        val raw = maze.replace(base.id, show.id).replace("Pilot", "Chapter One: The Vanishing of Will Byers")
            .replace("\"runtime\":60", "\"runtime\":60,\"summary\":\"<p>Synopsis</p>\"")
        fun merge(title: String) = show.copy(videos = listOf(episode.copy(title = title)))
            .withMazeDetails(raw, show.id, settings).videos.single()
        assertEquals("Synopsis", merge(episode.title).overview)
        assertNull(merge(episode.title.replace("One", "Two")).runtime)
        assertNull(merge(episode.title.replace("Byers", "Byers!")).runtime)
    }

    @Test fun conflictingEpisodeRowsNeverDependOnResponseOrder() {
        val conflict = maze.replace("\"number\":2,\"name\":\"Different\"", "\"number\":1,\"name\":\"Pilot\"")
        assertEquals(base.videos, base.withMazeDetails(conflict, base.id, settings).videos)
    }

    @Test fun curlyApostrophesAndBlankStillsAreRecoverable() {
        val video = base.videos.first().copy(title = "Cat’s in the Bag...", thumbnail = " ", episode = 2)
        val raw = maze.replace("Different", "Cat's in the Bag...")
            .replace("\"runtime\":50", "\"runtime\":50,\"image\":{\"original\":\"https://static.tvmaze.com/uploads/frame.jpg\"}")
        val result = base.copy(videos = listOf(video)).withMazeDetails(raw, base.id, settings)
        assertEquals(video.copy(runtime = 50, thumbnail = "https://static.tvmaze.com/uploads/frame.jpg"), result.videos.single())
    }

    private val settings = TmdbSettings()
    private val base = MetaDetails("tt0903747", "series", "Breaking Bad", videos = listOf(
        MetaVideo("addon:pilot", "Pilot", season = 1, episode = 1, available = false),
        MetaVideo("addon:other", "Other", season = 1, episode = 2, rating = 9.0),
    ))
    private val maze = """{"id":169,"externals":{"imdb":"tt0903747"},"network":{"name":"AMC"},
        "_embedded":{"cast":[{"person":{"name":"Bryan Cranston","image":{"medium":"https://static.tvmaze.com/uploads/a.jpg"}},"character":{"name":"Walter White"}}],
        "episodes":[{"season":1,"number":1,"name":"Pilot","rating":{"average":8.2},"runtime":60},
        {"season":1,"number":2,"name":"Different","runtime":50}],"seasons":[{"number":1,"image":{"original":"https://static.tvmaze.com/uploads/s.jpg"}}]}}"""

    @Test fun detailPreferencesInvalidateCachedEnrichment() {
        val key = settings.detailPreferencesKey()
        listOf(
            settings.copy(useCredits = false), settings.copy(useDetails = false),
            settings.copy(useProductions = false), settings.copy(useNetworks = false),
            settings.copy(useArtwork = false), settings.copy(useBasicInfo = false),
            settings.copy(useSeasonPosters = false), settings.copy(useEpisodes = false),
            settings.copy(useCollections = false),
        ).forEach { assertNotEquals(key, it.detailPreferencesKey()) }
        assertEquals(key, settings.copy(apiKey = "secret").detailPreferencesKey())
    }

    @Test fun missingNetworkAloneCanRequestWikiFacts() {
        val networksOnly = settings.copy(useCredits = false, useDetails = false, useProductions = false, useBasicInfo = false)
        assertTrue(OpenMetadata.needsWiki(base, networksOnly))
        assertFalse(OpenMetadata.needsWiki(base, networksOnly.copy(useNetworks = false)))
        assertFalse(OpenMetadata.needsWiki(base.copy(networks = listOf(MetaCompany("AMC"))), networksOnly))
    }

    @Test fun tvdbOnlySeriesCanRecoverShowAndEpisodeDetailsWithoutInventingImdbIds() {
        val series = base.copy(id = "tvdb:81189", tvdbId = "81189")
        val raw = maze.replace("\"imdb\":\"tt0903747\"", "\"thetvdb\":81189,\"imdb\":null")
        assertEquals("tvdb:81189", series.publicTvdbTitle(series.id))
        assertEquals("thetvdb=81189", mazeLookupParameter(series.id))
        assertEquals("imdb=tt0903747", mazeLookupParameter(base.id))
        val result = series.withMazeDetails(raw, series.id, settings)
        assertEquals("AMC", result.networks.single().name)
        assertEquals(60, result.videos.first().runtime)
        assertEquals(series.id, result.id)
        assertNull(result.imdbId)
        assertEquals(series, series.withMazeDetails(raw.replace("81189", "999"), series.id, settings))
        assertEquals(series, series.withMazeDetails(maze, series.id, settings))
        assertEquals(series, series.withMazeDetails(raw, series.id, settings, expectedShowId = 999))
    }

    @Test fun tvdbCannotOverrideAnImdbConflictOrAnEpisodeSuffix() {
        val series = base.copy(id = "tvdb:81189", tvdbId = "81189")
        assertNull(series.copy(type = "movie").publicTvdbTitle(series.id))
        assertNull(series.copy(tvdbId = "123").publicTvdbTitle(series.id))
        assertNull(series.publicTvdbTitle("tvdb:81189:1:1"))
        assertNull(series.copy(imdbId = base.id).publicTvdbTitle("tt1234567"))
        assertNull(series.copy(id = "tmdb:1396").publicTvdbTitle("tmdb:1396"))
        assertNull(mazeLookupParameter("tvdb:81189&imdb=tt1234567"))
        assertNull(mazeLookupParameter("tvdb:0"))
        assertNull(mazeLookupParameter("tvdb:81189:2"))
    }

    @Test fun exactIdentityOnly() {
        assertNull(base.copy(imdbId = "tt1234567").publicTitleId(base.id))
        assertNull(base.publicTitleId("tt1234567"))
        assertNull(base.copy(id = "tt1234567/evil").publicTitleId("addon"))
        assertEquals(base, base.withMazeDetails(maze, "tt1234567", settings))
    }

    @Test fun explicitImdbAliasesAreExactAndMustAgreeWithProviderIds() {
        for (code in listOf("tt0133093", "tt5753856", "tt1517268", "tt15239678")) {
            val alias = "imdb:$code"
            val item = base.copy(id = alias)
            assertEquals(code, item.publicTitleId(alias))
            assertEquals(code, item.copy(imdbId = " $code ").publicTitleId(code))
            assertNull(item.publicTitleId("tt0903747"))
            assertNull(item.copy(id = "imdb:$code:1:1").publicTitleId("addon"))
            assertNull(item.copy(id = "https://example.org/$code").publicTitleId("addon"))
        }
    }

    @Test fun localAlternativesExcludeTheSameTitleUnderAnImdbAlias() {
        val series = base.copy(id = "imdb:tt5753856", name = "Dark", genres = listOf("Drama"))
        val self = MetaPreview("tt5753856", "series", "DARK (2017)", poster = "p", genres = listOf("Drama"))
        val other = self.copy(id = "tt0903747", name = "Breaking Bad")
        assertEquals(listOf(other), series.withLocalRelated(sequenceOf(self, other)).moreLikeThis)
    }

    @Test fun mappingIsTypeSpecificAndRejectsAmbiguousTitles() {
        assertEquals("P4947", publicTmdbProperty("movie", "tmdb:603"))
        assertEquals("P4983", publicTmdbProperty("series", "tmdb:1396"))
        assertNull(publicTmdbProperty("series", "tmdb:1396:1:1"))
        assertNull(publicTmdbProperty("movie", "tmdb:3}"))
        val row = """{"code":{"value":"tt0133093"}}"""
        assertEquals("tt0133093", mappedImdbId("""{"results":{"bindings":[$row]}}"""))
        assertNull(mappedImdbId("""{"results":{"bindings":[$row,{"code":{"value":"tt1234567"}}]}}"""))
    }

    @Test fun fillsGapsWithoutReplacingPlaybackIdentityOrMismatchedEpisodes() {
        val result = base.withMazeDetails(maze, base.id, settings)
        assertEquals(169, result.tvMazeShowId)
        assertEquals("Walter White", result.cast.single().role)
        assertEquals("AMC", result.networks.single().name)
        assertEquals("https://static.tvmaze.com/uploads/s.jpg", result.seasonPosters[1])
        assertEquals(base.videos.first().copy(runtime = 60, rating = 8.2), result.videos.first())
        assertEquals(base.videos.last(), result.videos.last())
    }

    @Test fun optOutAndUnsafeImageAreRespected() {
        val off = settings.copy(useArtwork=false, useCredits=false, useNetworks=false, useEpisodes=false, useSeasonPosters=false, useEpisodeRatings=false)
        assertEquals(base, base.withMazeDetails(maze, base.id, off))
        val bad = base.withMazeDetails(maze.replace("static.tvmaze.com", "static.tvmaze.com.evil"), base.id, settings)
        assertNull(bad.cast.single().photo)
        assertTrue(bad.seasonPosters.isEmpty())
    }

    @Test fun fillsShowAndEpisodeDescriptionsOnlyWhenMissing() {
        val raw = maze.replace("\"id\":169", "\"id\":169,\"summary\":\"<p>Series &amp; cast.</p>\"")
            .replace("\"runtime\":60", "\"runtime\":60,\"summary\":\"<p>Pilot.</p>\"")
        val show = base.withMazeDetails(raw, base.id, settings)
        assertEquals("Series & cast.", show.description)
        assertEquals("Pilot.", show.videos.first().overview)
        val preserved = base.copy(description = "Existing").withMazeDetails(raw, base.id, settings.copy(useEpisodes = false))
        assertEquals("Existing", preserved.description)
        assertNull(preserved.videos.first().overview)
    }

    @Test fun collectionsRequireCurrentMemberAndUseEarliestReleasePerFilm() {
        fun row(code: String, date: String) = """{"item":{"value":"Q1"},"kind":{"value":"film"},"series":{"value":"Q2"},"seriesLabel":{"value":"Films"},"code":{"value":"$code"},"release":{"value":"$date"},"entityLabel":{"value":"Film $code"}}"""
        val data = """{"results":{"bindings":[${row("tt1234568","2002-01-01")},${row("tt1234567","2003-01-01")},${row("tt1234567","2001-01-01")}]}}"""
        val movie = MetaDetails("tt1234567", "movie", "Film")
        val result = movie.withWikiDetails(data, movie.id, settings)
        assertEquals(listOf("tt1234567","tt1234568"), result.collectionItems.map { it.id })
        assertEquals("2001", result.collectionItems.first().releaseInfo)
        assertEquals(movie, movie.withWikiDetails(data, "tt0000000", settings))
        assertEquals(movie, movie.withWikiDetails(data, movie.id, settings.copy(useCollections=false)))
    }

    @Test fun recommendationsPreferDistinctCoverageAndKeepTheBestProviderEntry() {
        val series = base.copy(genres = listOf(" Crime ", "Drama"))
        val noisy = MetaPreview("tt0000001", "series", "Noisy", poster = "p", genres = List(6) { "Drama" })
        val broad = noisy.copy(id = "tt0000002", name = "Broad", genres = listOf("crime", "DRAMA", "Comedy"))
        val exact = broad.copy(id = "imdb:tt0000002", genres = listOf(" Crime", "Drama"), catalogMetaProviderKey = "best")
        val related = series.withLocalRelated(sequenceOf(noisy, broad, exact, noisy.copy(id = "tt0000003", genres = listOf(" "))))
        assertEquals(listOf(exact, noisy), related.moreLikeThis)
        assertSame(related, related.withLocalRelated(sequenceOf(broad)))
    }

    @Test fun suggestionsRespectTheScanLimitAndRejectWhitespaceSelfAliases() {
        val series = base.copy(genres = listOf("Drama"))
        val item = MetaPreview("tt0000001", "series", "Other", poster = "p", genres = listOf("Drama"))
        val candidates = sequence {
            repeat(1500) { yield(item.copy(id = " imdb:${series.id} ")) }
            error("Read beyond the home catalog budget")
        }
        assertSame(series, series.withLocalRelated(candidates))
    }

    @Test fun relatedFromCatalogPreservesOriginAndRejectsSelfAndUnrelatedTitles() {
        val item = MetaPreview("tt1234567","series","Similar",poster="a",genres=listOf("Drama"),catalogMetaProviderKey="source")
        val meta = base.copy(genres=listOf("drama"))
        val result = meta.withLocalRelated(sequenceOf(item.copy(id=base.id), item.copy(genres=listOf("Comedy")), item, item))
        assertEquals(listOf(item), result.moreLikeThis)
        assertNull(result.moreLikeThisSource)
    }

    @Test fun logosMatchByKindAndSpacingButRejectDifferentEntitiesWithTheSameLabel() {
        val series = base.copy(networks = listOf(MetaCompany("  BBC   One ", logo = " ")))
        fun logo(entity: String) = """{"item":{"value":"Q1"},"entity":{"value":"$entity"},"kind":{"value":"network"},
            "entityLabel":{"value":"BBC One"},"picture":{"value":"https://commons.wikimedia.org/wiki/Special:FilePath/BBC_One.svg"}}"""
        fun files(vararg rows: String): Map<Pair<String, String>, String> {
            val pictures = mutableMapOf<Pair<String, String>, String>()
            series.withWikiDetails("""{"results":{"bindings":[${rows.joinToString()}]}}""", series.id, settings, pictures)
            return series.missingPictures(settings, pictures)
        }
        assertEquals("BBC One.svg", files(logo("Q1"), logo("Q1"))["network" to "  BBC   One "])
        assertTrue(files(logo("Q1"), logo("Q2")).isEmpty())
    }

    @Test fun licensedPortraitRequiresAuthorAndSafeSourceAndLeavesExistingPhotosAlone() {
        val body = """{"query":{"pages":[{"title":"File:Actor.jpg","imageinfo":[{
          "thumburl":"https://upload.wikimedia.org/wikipedia/commons/thumb/f/file.jpg?utm_source=api",
          "descriptionurl":"https://commons.wikimedia.org/wiki/File:Actor.jpg",
          "extmetadata":{"Artist":{"value":"<b>Artist</b>"},"LicenseShortName":{"value":"CC BY 4.0"},
          "LicenseUrl":{"value":"https://creativecommons.org/licenses/by/4.0/"}}}]}]}}"""
        val original = base.copy(cast = listOf(MetaPerson("Actor")))
        val candidates = mapOf(("cast" to "Actor") to "Actor.jpg")
        val result = original.withCommons(body, candidates)
        val blank = original.copy(cast = listOf(MetaPerson("Actor", photo = " ")))
        assertEquals(result, blank.withCommons(body, candidates))
        val prior = result.imageCredits.single().copy(title = "Other.jpg")
        assertEquals(listOf(prior) + result.imageCredits, original.copy(imageCredits = listOf(prior)).withCommons(body, candidates).imageCredits)
        assertEquals("Artist", result.imageCredits.single().author)
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/thumb/f/file.jpg", result.cast.single().photo)
        assertEquals(original, original.withCommons(body.replace("<b>Artist</b>", ""), candidates))
        assertEquals(original, original.withCommons(body.replace("upload.wikimedia.org","other.example"), candidates))
        val existing = original.copy(cast = listOf(MetaPerson("Actor", photo = "original")))
        assertEquals(existing, existing.withCommons(body, candidates))
    }
}

class MazeRequestTest {
    private val show = MetaDetails("tt5753856", "series", "Dark")
    private val artOnly = TmdbSettings(
        useCredits = false, useDetails = false, useNetworks = false, useBasicInfo = false,
        useSeasonPosters = false, useEpisodes = false, useEpisodeRatings = false,
    )

    @Test fun bareShowCanSupplyMissingPosterWithoutEmbeddedData() {
        val poster = "https://static.tvmaze.com/uploads/show.jpg"
        val body = """{"id":123,"externals":{"imdb":"tt5753856"},"image":{"original":"$poster"}}"""
        assertEquals(poster, show.withMazeDetails(body, show.id, artOnly).poster)
        assertEquals(show, show.withMazeDetails(body, "tt0903747", artOnly))
        assertEquals(show, show.withMazeDetails(body, show.id, artOnly.copy(useArtwork = false)))
    }

    @Test fun onlyRequestUsefulEmbeds() {
        assertEquals("", OpenMetadata.mazeQuery(show, artOnly))
        assertNull(OpenMetadata.mazeQuery(show.copy(poster = "existing", background = "existing backdrop"), artOnly))
        val ratings = artOnly.copy(useArtwork = false, useEpisodeRatings = true)
        assertNull(OpenMetadata.mazeQuery(show, ratings))
        val video = MetaVideo("one", "Geheimnisse", season = 1, episode = 1)
        val series = show.copy(videos = listOf(video))
        assertEquals("?embed[]=episodes", OpenMetadata.mazeQuery(series, ratings))
        assertNull(OpenMetadata.mazeQuery(series.copy(videos = listOf(video.copy(rating = 8.0))), ratings))
        assertEquals("?embed[]=cast&embed[]=seasons&embed[]=episodes", OpenMetadata.mazeQuery(series, TmdbSettings()))
        assertNull(OpenMetadata.mazeQuery(series.copy(type = "movie"), TmdbSettings()))
    }
}
