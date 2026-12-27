package com.nuvio.app.features.downloads

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OfflineBasicMetadataTest {
    private fun OfflineMetadataStore.record(episode: StoredDownloadedVideoMeta) =
        recordBasic("show", "series", "Show", null, null, null, episode)

    @Test
    fun redownloadingEpisodeFillsMissingOfflineTitleThumbnailAndOverview() {
        val store = OfflineMetadataStore()
        store.record(StoredDownloadedVideoMeta("episode", "", season = 1, episode = 1))
        store.record(StoredDownloadedVideoMeta(
            "episode", "Pilot", thumbnail = "https://example.test/pilot.jpg",
            season = 1, episode = 1, overview = "A new beginning",
        ))

        val row = store["show"]!!.toMetaDetails(emptyList()).videos.single()
        assertEquals("Pilot", row.title)
        assertEquals("https://example.test/pilot.jpg", row.thumbnail)
        assertEquals("A new beginning", row.overview)
    }

    @Test
    fun basicUpdatePreservesRicherDetailsAndOtherEpisodes() {
        val store = OfflineMetadataStore()
        store.merge(MetaDetails("show", "series", "Show", videos = listOf(
            MetaVideo("episode", "Provider title", season = 1, episode = 1,
                runtime = 48, imdbRating = 8.5, thumbnail = "https://example.test/original.jpg"),
            MetaVideo("episode-2", "Second", season = 1, episode = 2),
        )))
        store.record(StoredDownloadedVideoMeta(
            "alternate-id", "Other title", thumbnail = "https://example.test/new.jpg",
            season = 1, episode = 1, overview = "Missing synopsis",
        ))

        val rows = store["show"]!!.toMetaDetails(emptyList()).videos
        assertEquals(listOf("episode", "episode-2"), rows.map { it.id })
        assertEquals("Provider title", rows[0].title)
        assertEquals("https://example.test/original.jpg", rows[0].thumbnail)
        assertEquals("Missing synopsis", rows[0].overview)
        assertEquals(48, rows[0].runtime)
        assertEquals(8.5, rows[0].imdbRating)
        assertNull(rows[1].overview)
    }

    @Test
    fun blankReplacementDoesNotEraseKnownBasicMetadataAndNewTextRemainsBounded() {
        val store = OfflineMetadataStore()
        store.record(StoredDownloadedVideoMeta("episode", " ", season = 1, episode = 1))
        store.record(StoredDownloadedVideoMeta("episode", "T".repeat(900),
            season = 1, episode = 1, overview = "O".repeat(5000)))
        val saved = store["show"]!!
        assertEquals(500, saved.videos.single().title.length)
        assertEquals(4000, saved.videos.single().overview!!.length)
        store.record(StoredDownloadedVideoMeta("episode", "", thumbnail = " ",
            season = 1, episode = 1, overview = " "))
        assertEquals(saved, store["show"])
    }
    @Test
    fun matchingCoordinatesFromDifferentContentTypeDoNotFillStoredEpisode() {
        val store = OfflineMetadataStore()
        store.record(StoredDownloadedVideoMeta("episode", "", season = 1, episode = 1))
        val before = store["show"]!!
        store.recordBasic("show", "movie", "Other title", null, null, null,
            StoredDownloadedVideoMeta("other", "Other episode", season = 1, episode = 1, overview = "Other synopsis"))
        assertEquals(before, store["show"])
    }

}
