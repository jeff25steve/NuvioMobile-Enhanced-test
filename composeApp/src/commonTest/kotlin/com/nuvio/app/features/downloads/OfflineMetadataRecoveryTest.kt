package com.nuvio.app.features.downloads

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class OfflineMetadataRecoveryTest {
    private fun episode(number: Int, id: String = "episode-$number") = MetaVideo(
        id = id, title = "Episode $number", season = 1, episode = number,
        overview = "Overview $number", thumbnail = "https://example.test/$number.jpg",
        imdbRating = 8.0, runtime = 48,
    )

    private fun show(vararg videos: MetaVideo) =
        MetaDetails(id = "show", type = "series", name = "Show", videos = videos.toList())

    private fun download(number: Int, parentId: String = "show") = DownloadItem(
        id = "download-$number", contentType = "series", parentMetaId = parentId,
        parentMetaType = "series", videoId = "episode-$number", title = "Show",
        seasonNumber = 1, episodeNumber = number, streamTitle = "Local", providerName = "Local",
        fileName = "episode-$number.mp4", status = DownloadStatus.Completed,
        createdAtEpochMs = 1, updatedAtEpochMs = 1,
    )

    @Test
    fun partialProviderRefreshPreservesDownloadedEpisodeDetails() {
        val store = OfflineMetadataStore()
        store.merge(show(episode(1), episode(2), episode(3)))
        val downloads = listOf(download(1), download(2), download(3, "other-show"))
        val corrected = MetaVideo(id = "new-episode-2", title = "Corrected title", season = 1, episode = 2)
        store.merge(show(corrected, episode(4)), downloads)
        val rows = store["show"]!!.toMetaDetails(downloads.take(2)).videos.associateBy { it.episode }
        assertEquals(setOf(1, 2, 4), rows.keys)
        assertEquals("Overview 1", rows[1]?.overview)
        assertEquals("Corrected title", rows[2]?.title)
        assertEquals("new-episode-2", rows[2]?.id)
        assertEquals("Overview 2", rows[2]?.overview)
        assertEquals("https://example.test/2.jpg", rows[2]?.thumbnail)
        assertEquals(8.0, rows[2]?.imdbRating)
        assertEquals(48, rows[2]?.runtime)
        assertFalse(store.merge(show(corrected, episode(4)), downloads))
        val freshRating = corrected.copy(imdbRating = 9.0)
        assertTrue(store.merge(show(freshRating, episode(4)), downloads))
        assertEquals(9.0, store["show"]!!.videos.single { it.episode == 2 }.imdbRating)
        assertFalse(store.merge(show(freshRating, episode(4)), downloads))
    }

    @Test
    fun downloadedEpisodeSurvivesLargeProviderListWithoutGrowingStorageCap() {
        val store = OfflineMetadataStore()
        store.merge(show(episode(3000)))
        val refreshed = MetaDetails(id = "show", type = "series", name = "Show",
            videos = (1..2000).map { episode(it) } + episode(3001))
        val downloads = listOf(download(3000), download(3001))
        store.merge(refreshed, downloads)
        val videos = store["show"]!!.videos
        assertEquals(2000, videos.size)
        assertTrue(videos.any { it.episode == 3000 && it.overview == "Overview 3000" })
        assertTrue(videos.any { it.episode == 3001 && it.overview == "Overview 3001" })
        assertFalse(store.merge(refreshed, downloads))
    }

    @Test
    fun completeRefreshWithoutRetainedDownloadsStillReplacesOldRows() {
        val store = OfflineMetadataStore()
        store.merge(show(episode(1), episode(2)))
        assertTrue(store.merge(show(episode(3))))
        assertEquals(listOf(3), store["show"]!!.videos.map { it.episode })
        assertFalse(store.merge(show()))
        assertEquals(listOf(3), store["show"]!!.videos.map { it.episode })
    }
}
