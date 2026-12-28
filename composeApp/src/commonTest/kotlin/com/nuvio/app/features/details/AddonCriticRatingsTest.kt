package com.nuvio.app.features.details

import kotlin.test.*

class AddonCriticRatingsTest {
    private fun meta(rows: String): MetaDetails = MetaDetailsParser.parse(
        """{"meta":{"id":"tt0133093","type":"movie","name":"Fixture","app_extras":{"ratings":$rows}}}"""
    )

    @Test fun existingProviderRatingEntriesUseExplicitSourceAndScale() {
        val result = meta("""[
            {"source":"imdb","value":8.7,"scale":10,"url":"https://unrelated.invalid/never-used"},
            {"source":"tomatoes","value":87,"scale":100},
            {"source":"tomatoesAudience","value":0,"scale":100},
            {"source":"metacritic","value":73,"scale":100},
            {"source":"letterboxd","value":4.1,"scale":5},
            {"source":"trakt","value":81,"scale":100},
            {"source":"tmdb","value":8.2,"scale":10},
            {"source":"mal","value":8.5,"scale":10},
            {"source":"rogerebert","value":3,"scale":4}
        ]""")
        assertEquals(listOf(
            MetaExternalRating("imdb",8.7), MetaExternalRating("tomatoes",87.0),
            MetaExternalRating("audience",0.0), MetaExternalRating("metacritic",73.0),
            MetaExternalRating("letterboxd",4.1), MetaExternalRating("trakt",81.0),
            MetaExternalRating("tmdb",82.0), MetaExternalRating("mal",8.5),
        ), result.addonRatings)
        assertTrue(result.externalRatings.isEmpty())
        assertEquals(result.addonRatings, result.copy(externalRatings = emptyList()).addonRatings)
    }

    @Test fun contradictorySourcesAreNotSelectedAndExactDuplicatesCollapse() {
        val result = meta("""[
            {"source":"imdb","value":8,"scale":10},
            {"source":"imdb","value":9,"scale":10},
            {"source":"imdb","value":8,"scale":10},
            {"source":"trakt","value":70,"scale":100},
            {"source":"trakt","value":70,"scale":100}
        ]""")
        assertEquals(listOf(MetaExternalRating("trakt",70.0)), result.addonRatings)
    }

    @Test fun malformedUnexpectedAndOutOfRangeRatingsCannotLeakIntoDisplay() {
        val result = meta("""[
            {"source":"imdb","value":11,"scale":10},
            {"source":"imdb","value":0,"scale":10},
            {"source":"tomatoes","value":110,"scale":100},
            {"source":"tomatoesAudience","value":-1,"scale":100},
            {"source":"tmdb","value":9,"scale":100},
            {"source":"letterboxd","value":6,"scale":5},
            {"source":"mal","value":"8","scale":10},
            {"source":"trakt","value":80,"scale":"100"},
            {"source":"metacritic","value":50},
            {"source":"unknown","value":99,"scale":100},
            {"source":"IMDB","value":8,"scale":10},
            "bad"
        ]""")
        assertTrue(result.addonRatings.isEmpty())
        assertTrue(meta("""{"source":"imdb","value":8,"scale":10}""").addonRatings.isEmpty())
    }

    @Test fun oversizedRatingEnvelopeFailsClosedInsteadOfTrustingTruncatedConsensus() {
        val row = """{"source":"imdb","value":8,"scale":10}"""
        val rows=List(33){row}.joinToString(",", "[", "]")
        assertTrue(meta(rows).addonRatings.isEmpty())
    }
}
