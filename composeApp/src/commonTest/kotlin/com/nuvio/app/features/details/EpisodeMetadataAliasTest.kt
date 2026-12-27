package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals

class EpisodeMetadataAliasTest {
    @Test
    fun blankPreferredEpisodeFieldsDoNotHideExistingMeaningfulAliases() {
        val result = MetaDetailsParser.parse(
            """{"id":"fixture-series","type":"series","name":"Synthetic series","videos":[
                {"id":"first","title":"  ","name":"Actual episode","season":2,"episode":3,
                 "released":" ","firstAired":"2027-05-12T00:00:00Z",
                 "overview":"", "description":"Actual synopsis",
                 "seasonPoster":"  ","season_poster_path":"https://example.invalid/season-two.jpg"},
                {"id":"second","title":"Preferred title","name":"Alternate title","season":2,"episode":4,
                 "released":"2027-05-19T00:00:00Z","firstAired":"2027-05-20T00:00:00Z",
                 "overview":"Preferred synopsis","description":"Alternate synopsis",
                 "seasonPoster":"https://example.invalid/preferred.jpg","season_poster_path":"https://example.invalid/alternate.jpg"}
            ]}""",
        )
        assertEquals(listOf("first", "second"), result.videos.map { it.id })
        assertEquals(listOf(2 to 3, 2 to 4), result.videos.map { it.season to it.episode })
        val first = result.videos.first()
        assertEquals(
            listOf("Actual episode", "2027-05-12T00:00:00Z", "Actual synopsis", "https://example.invalid/season-two.jpg"),
            listOf(first.title, first.released, first.overview, first.seasonPoster),
        )
        val second = result.videos.last()
        assertEquals(
            listOf("Preferred title", "2027-05-19T00:00:00Z", "Preferred synopsis", "https://example.invalid/preferred.jpg"),
            listOf(second.title, second.released, second.overview, second.seasonPoster),
        )
    }

    @Test
    fun absentMeaningfulAliasKeepsLegacySparseEpisodeAndMissingTitleRules() {
        val result = MetaDetailsParser.parse(
            """{"id":"fixture-series","type":"series","name":"Synthetic series","videos":[
                {"id":"sparse","title":"","name":" ","season":1,"episode":1,
                 "released":"","firstAired":" ","overview":"","description":" ","seasonPoster":"","season_poster_path":" "},
                {"id":"no-title","season":1,"episode":2},
                {"id":"fallback","name":"Only name","firstAired":"2027-01-01","description":"Only synopsis","season_poster_path":"https://example.invalid/only.jpg","season":1,"episode":3}
            ]}""",
        )
        assertEquals(listOf("sparse", "fallback"), result.videos.map { it.id })
        val sparse = result.videos.first()
        assertEquals(listOf("", "", "", ""), listOf(sparse.title, sparse.released, sparse.overview, sparse.seasonPoster))
        val fallback = result.videos.last()
        assertEquals(listOf("Only name", "2027-01-01", "Only synopsis", "https://example.invalid/only.jpg"),
            listOf(fallback.title, fallback.released, fallback.overview, fallback.seasonPoster))
    }
}
