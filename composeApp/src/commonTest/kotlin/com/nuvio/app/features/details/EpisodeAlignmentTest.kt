package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbSettings
import kotlin.test.*

class EpisodeAlignmentTest {
    private val video = MetaVideo("addon:original", "Geheimnisse", "2017-12-01T09:00:00+01:00",
        season = 1, episode = 1, available = false)
    private val show = MetaDetails("tt5753856", "series", "Dark", videos = listOf(video))
    private fun row(name: String, number: Int, date: String = "2017-12-01") =
        """{"season":1,"number":$number,"name":"$name","airdate":"$date","airstamp":"${date}T08:00:00Z",
            "runtime":51,"image":{"original":"https://static.tvmaze.com/uploads/frame.jpg"}}"""

    private fun enrich(series: MetaDetails, vararg rows: String) = series.withMazeDetails(
        """{"id":17861,"externals":{"imdb":"tt5753856"},"_embedded":{"episodes":[${rows.joinToString()}]}}""",
        series.id, TmdbSettings(),
    ).videos

    @Test fun translatedTitleRequiresMatchingSlotAndUniqueExactInstant() {
        val translated = row("Secrets", 1)
        assertEquals(video.copy(runtime = 51, thumbnail = "https://static.tvmaze.com/uploads/frame.jpg"),
            enrich(show, translated).single())
        assertEquals(show.videos, enrich(show, row("Secrets", 2)))
        assertEquals(show.videos, enrich(show, translated.replace("08:00", "09:00")))
        val dayOnly = show.copy(videos = listOf(video.copy(released = "2017-12-01")))
        assertEquals(dayOnly.videos, enrich(dayOnly, translated))
    }

    @Test fun neverTreatsMidnightPaddingAsProofAndNormalizesBothTitles() {
        val midnight = show.copy(videos = listOf(video.copy(released = "2017-12-01T00:00:00Z")))
        assertEquals(midnight.videos, enrich(midnight, row("Secrets", 1).replace("08:00", "00:00")))
        val exact = video.copy(title = "The Devil's In", released = null)
        assertEquals(51, enrich(show.copy(videos = listOf(exact)), row("The  Devil’s In", 1)).single().runtime)
    }

    @Test fun batchReleasesAndOpposingTitlesStayUnmatched() {
        val translated = row("Secrets", 1)
        assertEquals(show.videos, enrich(show, translated, row("Lies", 2)))
        assertEquals(show.videos, enrich(show, translated, row(video.title, 2, "2017-12-02")))
        val batch = show.copy(videos = listOf(video, video.copy(id = "two", episode = 2, title = "Lügen")))
        assertEquals(batch.videos, enrich(batch, translated))
        assertEquals(show.videos, enrich(show, translated, row("Other", 1, "2017-12-02")))
    }

    @Test fun reorderedEpisodesNeedTheSameTitleSeasonAndDateAndKeepTheirOriginalRoute() {
        val reordered = row(video.title, 4)
        val result = enrich(show, reordered).single()
        assertEquals(51, result.runtime)
        assertEquals(video.id, result.id)
        assertEquals(1, result.episode)
        assertFalse(result.available)
        assertEquals(show.videos, enrich(show, row(video.title, 4, "2017-12-02")))
        assertEquals(show.videos, enrich(show, reordered.replace("\"season\":1", "\"season\":2")))
        assertEquals(show.videos, enrich(show, reordered, row(video.title, 5)))
    }
    @Test fun conflictingRemoteSlotsCannotManufactureUniqueBroadcastEvidence() {
        val translated = row("Secrets", 1)
        val sameInstant = row("Other", 2)
        val conflicting = row("Another", 2).replace("08:00", "09:00")
        assertEquals(show.videos, enrich(show, translated, sameInstant, conflicting))
        assertEquals(51, enrich(show, translated, translated).single().runtime)
    }

    @Test fun conflictingRemoteSlotsCannotManufactureUniqueTitleEvidence() {
        val reordered = row(video.title, 3).replace("08:00", "09:00")
        val ambiguous = row(video.title, 2)
        val conflicting = row("Other", 2).replace("08:00", "10:00")
        assertEquals(show.videos, enrich(show, reordered, ambiguous, conflicting))
        assertEquals(51, enrich(show, reordered, reordered).single().runtime)
    }

    @Test fun ambiguousMatchingTitleBlocksTranslationFallback() {
        val translated = row("Secrets", 1)
        val named = row(video.title, 2).replace("08:00", "09:00")
        val conflicting = row("Other", 2).replace("08:00", "10:00")
        assertEquals(show.videos, enrich(show, translated, named, conflicting))
    }
}
