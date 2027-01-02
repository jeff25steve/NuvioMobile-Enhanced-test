package com.nuvio.app.features.home

import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watched.watchedItemKey
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeNextUpHistoryTest {
    private val progress = WatchProgressEntry(
        contentType = "series", parentMetaId = "show", parentMetaType = "series",
        videoId = "show:1:1", title = "Show", seasonNumber = 1, episodeNumber = 1,
        lastPositionMs = 10_000L, durationMs = 600_000L, lastUpdatedEpochMs = 100L,
    )
    private val mark = WatchedItem(
        id = "show", type = "series", name = "Show", season = 1, episode = 1, markedAtEpochMs = 100L,
    )

    @Test
    fun candidatesShareSourceReadsAndKeepInputOrderWithinEachTitle() {
        val alias = progress.copy(parentMetaId = " show ", parentMetaType = "tv")
        val entries = CountingList(listOf(progress, progress.copy(parentMetaId = "other"), alias))
        val watched = CountingList(listOf(mark.copy(id = "other"), mark))
        val history = HomeNextUpHistory(entries, watched)
        repeat(32) {
            assertEquals(listOf(progress, alias), history.progressFor("show", entries))
            assertEquals(listOf(mark), history.watchedFor(" show "))
            assertTrue(history.isWatched(watchedItemKey("series", "other", 1, 1)))
            assertFalse(history.isWatched(watchedItemKey("tv", "other", 1, 1)))
            assertFalse(history.isCompleted("missing", entries))
        }
        assertTrue(entries.reads <= 2 * entries.size, "progress reads = ${entries.reads}")
        assertTrue(watched.reads <= 2 * watched.size, "watched reads = ${watched.reads}")
    }

    @Test
    fun completionsUsePlaybackIdAcrossTitlesAndIncludeDuplicateRows() {
        val entries = listOf(progress, progress.copy(parentMetaId = "other", isCompleted = true))
        val history = HomeNextUpHistory(entries, emptyList())
        assertTrue(history.isCompleted(progress.videoId, entries))
        assertEquals(listOf(progress), history.progressFor("show", entries))
        assertTrue(history.watchedFor("show").isEmpty())
    }

    @Test
    fun mappedOrRefreshedProgressNeverReusesOldRowsOrCompletionIds() {
        val original = listOf(progress.copy(isCompleted = true))
        val mapped = progress.copy(videoId = "mapped", isCompleted = true)
        val prepared = listOf(mapped, progress.copy(parentMetaId = "other"))
        val history = HomeNextUpHistory(original, emptyList())
        assertFalse(history.isCompleted(progress.videoId, prepared))
        assertTrue(history.isCompleted("mapped", prepared))
        assertEquals(listOf(mapped), history.progressFor("show", prepared))
        assertTrue(history.progressFor("show", emptyList()).isEmpty())
    }

    @Test
    fun providerOwnedEpisodeMappingVisitsOnlyTheRequestedTitle() {
        val entries = CountingList(List(480) { index ->
            progress.copy(parentMetaId = "show${index % 60}", videoId = "v$index")
        })
        val history = HomeNextUpHistory(entries, emptyList())
        val initialReads = entries.reads
        repeat(60) { index ->
            val title = " show$index "
            val scoped = history.forEpisodeMapping(title, providerOwnsCompletedHistory = true)
            assertEquals(8, scoped.size)
            val mapped = scoped.map { it.copy(videoId = "mapped-${it.videoId}") }
            assertEquals(mapped, history.progressFor(title, mapped))
        }
        assertEquals(initialReads, entries.reads)
        assertTrue(entries === history.forEpisodeMapping("show0", providerOwnsCompletedHistory = false))
    }

    private class CountingList<T>(private val values: List<T>) : AbstractList<T>() {
        var reads = 0
        override val size get() = values.size
        override fun get(index: Int): T {
            reads++
            return values[index]
        }
    }
}
