package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.random.Random

class DownloadsRootProjectionHostTest {
    private fun item(index: Int, status: DownloadStatus = DownloadStatus.Completed, title: String = "show-${index / 25}") = DownloadItem(
        id = "download-$index", contentType = "series", parentMetaId = title, parentMetaType = "series",
        videoId = "$title:$index", title = title, streamTitle = "stream", providerName = "demo",
        seasonNumber = index % 3, episodeNumber = index % 10, fileName = "$index.mkv",
        status = status, downloadedBytes = 10L, totalBytes = 100L,
        createdAtEpochMs = index.toLong(), updatedAtEpochMs = 1L,
    )

    @Test
    fun threeHundredActiveProgressUpdatesDoNotChangeCompletedGroupingInput() {
        var items = List(600) { item(it, if (it < 5) DownloadStatus.Downloading else DownloadStatus.Completed) }
        val initial = projectDownloadsRoot(items)
        repeat(300) { event ->
            val index = event % 5
            val row = items[index].copy(downloadedBytes = event + 100L, updatedAtEpochMs = event + 1000L)
            items = items.toMutableList().also { it[index] = row }
            val projection = projectDownloadsRoot(items)
            assertTrue(initial.completed == projection.completed, "Progress cannot change completed grouping input.")
            assertSame(row, projection.active[index])
        }
    }

    @Test
    fun stateTransitionsCountsMetadataOrderAndReplacementInvalidateCompletedInput() {
        val active = item(1, DownloadStatus.Downloading)
        val completed = item(2)
        val movie = item(3).copy(seasonNumber = null, episodeNumber = null)
        val initial = projectDownloadsRoot(listOf(active, completed, movie))
        val baseline = initial.completed.entries()
        val show = baseline.filterIsInstance<DownloadsRootEntry.Show>().single()
        assertEquals(1, show.downloadingCount)
        assertSame(completed, show.episodes.single())

        val paused = projectDownloadsRoot(listOf(active.copy(status = DownloadStatus.Paused), completed, movie))
        assertTrue(initial.completed == paused.completed, "Unfinished counts do not depend on active status.")
        val anotherGroup = projectDownloadsRoot(listOf(active.copy(parentMetaId = "different"), completed, movie))
        assertNotEquals(initial.completed, anotherGroup.completed)
        assertEquals(0, anotherGroup.completed.entries().filterIsInstance<DownloadsRootEntry.Show>().single().downloadingCount)
        val changed = completed.copy(poster = "new", title = "new cover", totalBytes = 200)
        val metadata = projectDownloadsRoot(listOf(active, changed, movie))
        assertNotEquals(initial.completed, metadata.completed)
        assertSame(changed, metadata.completed.entries().filterIsInstance<DownloadsRootEntry.Show>().single().episodes.single())
        val done = projectDownloadsRoot(listOf(active.copy(status = DownloadStatus.Completed), completed, movie))
        assertNotEquals(initial.completed, done.completed)
        assertEquals(2, done.completed.entries().filterIsInstance<DownloadsRootEntry.Show>().single().episodes.size)
        assertTrue(done.active.isEmpty())
        val cleared = projectDownloadsRoot(emptyList())
        assertTrue(cleared.completed.entries().isEmpty())
    }

    @Test
    fun equalValueReplacementUsesExactNewRowWhileProgressKeepsExistingRows() {
        val active = item(1, DownloadStatus.Downloading)
        val completed = item(2)
        val first = projectDownloadsRoot(listOf(active, completed))
        val copy = completed.copy()
        assertEquals(completed, copy)
        val replacement = projectDownloadsRoot(listOf(active.copy(downloadedBytes = 25), copy))
        assertNotEquals(first.completed, replacement.completed)
        assertSame(copy, replacement.completed.entries().filterIsInstance<DownloadsRootEntry.Show>().single().episodes.single())
        assertEquals(first.completed, projectDownloadsRoot(listOf(active.copy(downloadedBytes = 25), completed)).completed)

        val movie = item(3).copy(seasonNumber = null, episodeNumber = null)
        val movieCopy = movie.copy()
        val oldMovie = projectDownloadsRoot(listOf(movie)).completed
        val newMovie = projectDownloadsRoot(listOf(movieCopy)).completed
        assertNotEquals(oldMovie, newMovie)
        // The DownloadsScreen movie action passes this exact entry.item to onOpenDownload.
        assertSame(movieCopy, newMovie.entries().filterIsInstance<DownloadsRootEntry.Movie>().single().item)
    }

    @Test
    fun randomizedRootEntriesMatchOriginalGroupingSortingAndStableTieOrder() {
        fun original(items: List<DownloadItem>): List<DownloadsRootEntry> {
            val completed = items.filter { it.status == DownloadStatus.Completed }
            val downloadingByShow = items.filter { it.isEpisode && it.status != DownloadStatus.Completed }
                .groupingBy { it.parentMetaId }.eachCount()
            val movies = completed.filterNot { it.isEpisode }.map { DownloadsRootEntry.Movie(it) }
            val shows = completed.filter { it.isEpisode }.groupBy { it.parentMetaId }.map { (showId, episodes) ->
                DownloadsRootEntry.Show(episodes.sortedForSeriesDownloads(), downloadingByShow[showId] ?: 0)
            }
            return (movies + shows).sortedByDescending { it.addedAtEpochMs }
        }
        val random = Random(53)
        var items = List(75) { index ->
            item(index, DownloadStatus.entries.random(random)).copy(
                seasonNumber = if (index % 3 == 0) null else random.nextInt(3),
                episodeNumber = if (index % 3 == 0) null else random.nextInt(10),
                createdAtEpochMs = random.nextInt(5).toLong(),
            )
        }
        repeat(200) { step ->
            val expected = original(items)
            val actual = projectDownloadsRoot(items)
            assertEquals(expected, actual.completed.entries(), "Step $step")
            assertEquals(items.filter { it.status != DownloadStatus.Completed }, actual.active)
            items = when (step % 5) {
                0 -> items.shuffled(random)
                1 -> items.mapIndexed { i, row -> if (i == 0) row.copy(status = DownloadStatus.entries.random(random)) else row }
                2 -> items.drop(1)
                3 -> items + item(100 + step, DownloadStatus.entries.random(random))
                else -> items.mapIndexed { i, row -> if (i == 0) row.copy(parentMetaId = "changed", poster = "new") else row }
            }
        }
    }
}
