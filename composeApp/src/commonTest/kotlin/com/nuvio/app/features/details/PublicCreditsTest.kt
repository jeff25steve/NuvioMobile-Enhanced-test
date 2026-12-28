package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbSettings
import com.nuvio.app.features.home.MetaPreview
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class PublicCreditsTest {
    private val source = MetaDetails("tt4154796", "movie", "Avengers: Endgame",
        cast = listOf(MetaPerson("Robert Downey Jr.", photo = "existing")),
        productionCompanies = listOf(MetaCompany("Marvel Studios")))
    private fun row(kind: String, name: String, q: String) =
        """{"item":{"value":"Q1"},"kind":{"value":"$kind"},"entityLabel":{"value":"$name"},"entity":{"value":"http://www.wikidata.org/entity/$q"}}"""
    private fun response(vararg rows: String) = """{"results":{"bindings":[${rows.joinToString()}]}}"""

    @Test fun attachesOnlyUniqueTitleScopedIdentities() {
        val actor = row("cast", "Robert Downey Jr.", "Q165219")
        val studio = row("studio", "Marvel Studios", "Q367873")
        val result = source.withWikiDetails(response(actor, studio), source.id, TmdbSettings())
        assertEquals("Q165219", result.cast.single().wikiId)
        assertEquals("existing", result.cast.single().photo)
        assertEquals("Q367873", result.productionCompanies.single().wikiId)
        val conflict = source.withWikiDetails(response(studio, studio.replace("Q367873", "Q9")), source.id, TmdbSettings())
        assertNull(conflict.productionCompanies.single().wikiId)
        assertNull(creditQuery("Q9 } UNION {", CreditKind.COMPANY, "en"))
    }

    @Test fun rejectsWrongSubjectAndPreservesReleasePrecision() {
        val movie = """{"subject":{"value":"http://www.wikidata.org/entity/Q9"},"work":{"value":"Q11"},"code":{"value":"tt0371746"},"type":{"value":"movie"},"workLabel":{"value":"Iron Man"},"release":{"value":"2008-01-01T00:00:00Z"},"precision":{"value":"9"}}"""
        val response = response(movie, movie, movie.replace("Q9", "Q8").replace("tt0371746", "tt0000001"))
        val item = parseCredits(response, "Q9").titles.single()
        assertEquals("tt0371746", item.id)
        assertEquals("2008", item.releaseInfo)
        assertNull(item.rawReleaseDate)
        val conflicting = response(movie, movie.replace("tt0371746", "tt0000001"))
        assertTrue(parseCredits(conflicting, "Q9").titles.isEmpty())
    }

    @Test fun ambiguousMazeCastCannotAttachTheFirstPersonId() {
        val show = MetaDetails("tt5753856", "series", "Dark", cast = listOf(MetaPerson("Same Name")))
        val raw = """{"id":1,"externals":{"imdb":"tt5753856"},"_embedded":{"cast":[
            {"person":{"id":12,"name":"Same Name"}},{"person":{"id":14,"name":"Same Name"}}]}}"""
        // Exact show identity remains useful to the independent gallery even when
        // conflicting same-name cast entries cannot authorize a person identity.
        assertEquals(show.copy(tvMazeShowId = 1), show.withMazeDetails(raw, show.id, TmdbSettings()))
        assertEquals(show, show.withMazeDetails(raw, show.id, TmdbSettings(useArtwork = false)))
    }

    @Test fun rankedRowsRequireExactMediaAndRealScores() {
        val first = com.nuvio.app.features.home.MetaPreview("tt0371746", "movie", "Iron Man")
        val second = first.copy(id = "tt0848228", name = "The Avengers")
        val catalog = sequenceOf(
            first.copy(type = "series", poster = "wrong", popularity = 99.0),
            first.copy(poster = "home-only", rawPosterUrl = "right", customPosterOverlayApplied = true, popularity = 2.0, imdbRating = "8.0"),
            second.copy(popularity = 4.0, imdbRating = "7.9"),
            second.copy(id = "tt0000001", popularity = 100.0),
        )
        val data = PublicCredits(listOf(first, second)).withCatalog(catalog)
        assertEquals("right", data.titles.first().poster)
        val rails = data.company(CreditSource(), "Marvel Studios", com.nuvio.app.features.tmdb.TmdbEntityKind.COMPANY).rails
        assertEquals(listOf("POPULAR", "TOP_RATED", "RECENT"), rails.map { it.railType.name })
        assertEquals(listOf(second.id, first.id), rails.first().items.map { it.id })
        assertEquals(listOf(first.id, second.id), rails[1].items.map { it.id })
        assertEquals(2, rails.last().items.size)
    }

    @Test fun navigationSurvivesSerializationAndOfflineFallback() {
        val credit = source.creditSource("Q165219", null, "photo", "Tony Stark")
        val route = com.nuvio.app.navigation.PersonDetailRoute(0, "Robert Downey Jr.", creditSource = credit)
        val json = kotlinx.serialization.json.Json
        val restored = json.decodeFromString<com.nuvio.app.navigation.PersonDetailRoute>(json.encodeToString(route))
        assertEquals(route, restored)
        val detail = PublicCredits().person(credit, route.personName)
        assertEquals(source.id, detail.movieCredits.single().id)
        assertEquals("photo", detail.profilePhoto)
        val company = PublicCredits().company(credit, "Studio", com.nuvio.app.features.tmdb.TmdbEntityKind.COMPANY)
        assertEquals(source.id, company.rails.single().items.single().id)
    }

    @Test fun tvMazeRequiresExactPersonAndPublicTitle() {
        val show = """{"_links":{"person":{"href":"https://api.tvmaze.com/people/42"}},"_embedded":{"show":{"name":"Dark","externals":{"imdb":"tt5753856"}}}}"""
        assertEquals("tt5753856", mazeCredits("[$show]", 42).single().id)
        assertTrue(mazeCredits("[$show]", 4).isEmpty())
    }

    @Test fun combinesPartialWikidataWithCastAndCrewCreditsAndPreservesIdentity() = runTest {
        val movie = MetaPreview("tt0000001", "movie", "Confirmed movie")
        val series = MetaPreview("tt0000002", "series", "Localized wiki title", releaseInfo = "2001")
        val cast = MetaPreview("tt0000003", "series", "Additional cast series")
        val crew = MetaPreview("tt0000004", "series", "Additional crew series")
        val calls = mutableListOf<MazeCreditKind>()
        val data = collectPublicCredits(
            personId = 42,
            fromWiki = { PublicCredits(listOf(movie, series), description = "Known biography") },
            fromMaze = { id, kind ->
                assertEquals(42, id)
                calls.add(kind)
                when (kind) {
                    MazeCreditKind.CAST -> listOf(series.copy(name = "Other name", rawReleaseDate = "2001-02-03"), cast)
                    MazeCreditKind.CREW -> listOf(cast, crew, movie.copy(type = "series"))
                }
            },
        )
        assertEquals(setOf(MazeCreditKind.CAST, MazeCreditKind.CREW), calls.toSet())
        assertEquals(2, calls.size)
        assertEquals(listOf(movie.id, series.id, cast.id, crew.id), data.titles.map { it.id })
        assertEquals(movie, data.titles.first())
        assertEquals(series.copy(rawReleaseDate = "2001-02-03"), data.titles[1])
        assertEquals("Known biography", data.description)
        assertEquals(42, data.mazePersonId)
        assertEquals(42, data.person(CreditSource(), "Person").mazePersonId)
    }

    @Test fun unknownPersonOrNoContributionDoesNotAttachTvmazeAttribution() = runTest {
        val movie = MetaPreview("tt0000001", "movie", "Confirmed movie")
        val series = MetaPreview("tt0000002", "series", "Wiki series", releaseInfo = "2001")
        val base = PublicCredits(listOf(movie, series))
        val unknown = collectPublicCredits(null, { base }) { _, _ -> error("No person identity") }
        assertEquals(base, unknown)
        val invalid = collectPublicCredits(42, { base }) { _, _ ->
            listOf(movie.copy(type = "series"),
                series.copy(rawReleaseDate = "2002-03-04"),
                MetaPreview("not-an-imdb-id", "series", "Invalid"))
        }
        assertEquals(base, invalid)
        assertNull(invalid.mazePersonId)
    }

    @Test fun tvmazeCrewAndCastMayIndependentlySupplyKnownShowCredits() = runTest {
        val body = """[{"_links":{"show":{"href":"https://api.tvmaze.com/shows/123"}},"type":"Director",
            "_embedded":{"show":{"name":"Crew show","externals":{"imdb":"tt0000004"},"premiered":"2002-03-04"}}}]"""
        val crew = mazeCredits(body, 42).single()
        val data = collectPublicCredits(42, { PublicCredits() }) { _, kind ->
            if (kind == MazeCreditKind.CREW) listOf(crew) else emptyList()
        }
        assertEquals(listOf(crew), data.titles)
        assertEquals("2002-03-04", crew.rawReleaseDate)
        assertEquals(42, data.mazePersonId)
    }
}
