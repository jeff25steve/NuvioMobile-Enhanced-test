package com.nuvio.app.features.library

import com.nuvio.app.features.tracking.TrackingListStatus
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibraryReleaseCalendarTargetsTest {
    @Test
    fun `history checks visibility per show and keeps the winning rows in stable time order`() {
        val now = 1_800_000_000_000L
        val repeated = List(64) { index ->
            progressEntry("a", "Older", now - 100 + index).copy(episodeNumber = index)
        }
        var checks = 0
        val targets = libraryReleaseCalendarTargetItems(
            library = emptyList(),
            progress = repeated + listOf(
                progressEntry("b", "First tie", now),
                progressEntry("a", "Second tie", now).copy(background = "banner"),
                progressEntry("a", "Later tie", now),
                progressEntry("c", "Overtaken", now - 1),
            ),
            watched = listOf(
                WatchedItem("a", "series", "Watched tie", markedAtEpochMs = now),
                WatchedItem("c", "tv", "Third tie", poster = "poster", markedAtEpochMs = now),
            ),
            nowEpochMs = now,
            isDropped = {
                checks++
                false
            },
        )

        assertEquals(listOf("First tie", "Second tie", "Third tie"), targets.map { it.name })
        assertEquals("banner", targets[1].banner)
        assertEquals("poster", targets[2].poster)
        assertTrue(checks <= 6, "Expected at most two visibility checks per show, got $checks")
    }

    @Test
    fun `a full target list skips provider work for later history unless upcoming shows need it`() {
        val now = 1_800_000_000_000L
        val history = List(64) { index ->
            WatchedItem("show-$index", "series", "Show $index", markedAtEpochMs = now - index)
        }
        var checks = 0
        fun select(upcoming: Set<String>) = libraryReleaseCalendarTargetItems(
            library = List(16) { libraryItem("saved-$it", "Saved $it") },
            progress = emptyList(),
            watched = history,
            nowEpochMs = now,
            isDropped = { id ->
                checks++
                id == "show-0"
            },
            upcomingIds = upcoming,
            limit = 1,
            premiereLimit = 0,
        ).map { it.id }

        assertEquals(listOf("show-1"), select(emptySet()))
        assertTrue(checks <= 4, "Expected visibility checks to stop at the cap, got $checks")
        assertEquals(listOf("show-1", "show-63"), select(setOf("show-0", "show-63")))
    }

    @Test
    fun `premiere exclusions still see rows beyond the history cap`() {
        val now = 1_800_000_000_000L
        val history = List(64) { index ->
            if (index == 0) progressEntry("first", "First", now)
            else progressEntry("progress", "Progress", now - index)
        }
        var reads = 0
        val progress = object : AbstractList<WatchProgressEntry>() {
            override val size = history.size
            override fun get(index: Int): WatchProgressEntry {
                reads++
                return history[index]
            }
        }
        val targets = libraryReleaseCalendarTargetItems(
            library = listOf(
                libraryItem("progress", "Progress"),
                libraryItem("watched", "Watched"),
                libraryItem("new", "New"),
            ),
            progress = progress,
            watched = listOf(WatchedItem("watched", "movie", "Watched", season = 1, markedAtEpochMs = now - 2)),
            nowEpochMs = now,
            limit = 1,
            premiereLimit = 1,
        )

        assertEquals(listOf("first", "new"), targets.map { it.id })
        assertTrue(reads <= history.size + 2, "Premiere selection rescanned the capped history, read $reads rows")
    }

    @Test
    fun `recent progress and watched history add shows outside the saved library`() {
        val now = 1_800_000_000_000L
        val progress = progressEntry("continue-watching", "Continue watching", now - 60_000L)
        val watched = WatchedItem(
            id = "recently-watched",
            type = "series",
            name = "Recently watched",
            markedAtEpochMs = now - 120_000L,
        )

        val targets = libraryReleaseCalendarTargetItems(
            library = listOf(libraryItem("saved-show", "Saved")),
            progress = listOf(progress),
            watched = listOf(watched),
            nowEpochMs = now,
        )

        assertEquals(
            listOf("continue-watching", "recently-watched", "saved-show"),
            targets.map(LibraryItem::id),
        )
    }

    @Test
    fun `dropped shows and read only mdblist entries are not followed`() {
        val now = 1_800_000_000_000L
        val library = listOf(
            libraryItem("active", "Active"),
            libraryItem("dropped", "Dropped").copy(listKeys = setOf("simkl:status:dropped")),
            libraryItem("dynamic", "Dynamic").copy(listKeys = setOf("mdblist:dynamic:12")),
            libraryItem("external", "External").copy(listKeys = setOf("mdblist:external:13")),
            libraryItem("liked", "Liked").copy(listKeys = setOf("mdblist:liked:14")),
        )

        val targets = libraryReleaseCalendarTargetItems(
            library = library,
            progress = listOf(progressEntry("hidden-by-provider", "Hidden", now)),
            watched = emptyList(),
            nowEpochMs = now,
            isDropped = { it == "hidden-by-provider" },
        )

        assertEquals(listOf("active"), targets.map(LibraryItem::id))
    }

    @Test
    fun `local paused and dropped series cannot be restored by alias history or upcoming retention`() {
        val now = 1_800_000_000_000L
        val held = libraryItem("tmdb:101", "Held").copy(
            imdbId = "tt101", status = TrackingListStatus.ON_HOLD,
        )
        val dropped = libraryItem("tmdb:102", "Dropped").copy(
            imdbId = "tt102", status = TrackingListStatus.DROPPED,
        )
        val active = libraryItem("active", "Active").copy(status = TrackingListStatus.WATCHING)
        val targets = libraryReleaseCalendarTargetItems(
            library = listOf(held, dropped, active),
            progress = listOf(progressEntry("tt101", "Held alias", now)),
            watched = listOf(WatchedItem(
                id = "tt102", type = "series", name = "Dropped alias",
                season = 1, episode = 1, markedAtEpochMs = now,
            )),
            nowEpochMs = now,
            upcomingIds = setOf(held.id, dropped.id),
            currentYear = 2026,
            limit = 1,
            premiereLimit = 1,
        )
        assertEquals(listOf("active"), targets.map(LibraryItem::id))
    }

    @Test
    fun `provider id aliases collapse history to the canonical library item`() {
        val now = 1_800_000_000_000L
        val canonical = libraryItem("tmdb:101", "Canonical").copy(imdbId = "tt9876543", tmdbId = 101)
        val progress = progressEntry("tt9876543", "Alias title", now)

        val targets = libraryReleaseCalendarTargetItems(
            library = listOf(canonical),
            progress = listOf(progress),
            watched = emptyList(),
            nowEpochMs = now,
        )

        assertEquals(1, targets.size)
        assertEquals("tmdb:101", targets.single().id)
        assertEquals("Canonical", targets.single().name)
    }

    @Test
    fun `first library item wins when provider aliases collide`() {
        val now = 1_800_000_000_000L
        val first = libraryItem("first", "First").copy(imdbId = "tt9876543")
        val second = libraryItem("second", "Second").copy(imdbId = "tt9876543")

        val targets = libraryReleaseCalendarTargetItems(
            library = listOf(first, second),
            progress = listOf(progressEntry("tt9876543", "Alias title", now)),
            watched = emptyList(),
            nowEpochMs = now,
        )

        assertEquals("first", targets.first().id)
        assertFalse(targets.any { it.id == "second" })
    }

    @Test
    fun `upcoming shows beyond the normal target limit are retained`() {
        val now = 1_800_000_000_000L
        val library = listOf(
            libraryItem("first", "First", savedAt = now),
            libraryItem("second", "Second", savedAt = now - 1L),
            libraryItem("third", "Third", savedAt = now - 2L),
        )

        val targets = libraryReleaseCalendarTargetItems(
            library = library,
            progress = emptyList(),
            watched = emptyList(),
            nowEpochMs = now,
            upcomingIds = setOf("third"),
            limit = 1,
            premiereLimit = 0, // Keep this test focused on the upcoming-ID overflow rule.
        )

        assertEquals(listOf("first", "third"), targets.map(LibraryItem::id))
    }

    @Test
    fun `tracking provider sibling IDs resolve history to canonical library item`() {
        val now = 1_800_000_000_000L
        val canonical = libraryItem("library-show", "Canonical")
        val progress = progressEntry("mal:123", "Alias title", now)

        val targets = libraryReleaseCalendarTargetItems(
            library = listOf(canonical),
            progress = listOf(progress),
            watched = emptyList(),
            nowEpochMs = now,
            siblings = mapOf("library-show" to setOf("mal:123", "anilist:456")),
        )

        assertEquals(listOf("library-show"), targets.map(LibraryItem::id))
    }

    @Test
    fun `new never watched library premieres are retained beyond the normal target cap`() {
        val now = 1_800_000_000_000L
        val library = listOf(
            libraryItem("newest", "Newest", savedAt = now).copy(releaseInfo = "2026"),
            libraryItem("next", "Next", savedAt = now - 1L).copy(releaseInfo = "2027"),
            libraryItem("older", "Older", savedAt = now - 2L).copy(releaseInfo = "2018-2024"),
        )

        val targets = libraryReleaseCalendarTargetItems(
            library = library,
            progress = emptyList(),
            watched = emptyList(),
            nowEpochMs = now,
            currentYear = 2026,
            limit = 1,
            premiereLimit = 1,
        )

        assertEquals(listOf("newest", "next"), targets.map(LibraryItem::id))
    }

    @Test
    fun `never watched premiere candidates are excluded when a sibling ID has progress`() {
        val now = 1_800_000_000_000L
        val library = listOf(libraryItem("library-show", "Show").copy(releaseInfo = "2026"))
        val progress = progressEntry("mal:123", "Show", now)

        val targets = libraryReleaseCalendarTargetItems(
            library = library,
            progress = listOf(progress),
            watched = emptyList(),
            nowEpochMs = now,
            siblings = mapOf("library-show" to setOf("mal:123")),
            limit = 0,
        )

        assertTrue(targets.isEmpty())
    }

    @Test
    fun `targeted premiere refresh includes only recent never watched and visible followable shows`() {
        val now = 1_800_000_000_000L
        val library = listOf(
            libraryItem("eligible", "Eligible").copy(releaseInfo = "2026"),
            libraryItem("progress", "Progress").copy(releaseInfo = "2026"),
            libraryItem("hidden", "Hidden").copy(releaseInfo = "2026"),
            libraryItem("dropped", "Dropped").copy(listKeys = setOf("simkl:status:dropped")),
            libraryItem("dynamic", "Dynamic").copy(listKeys = setOf("mdblist:dynamic:12")),
            libraryItem("old", "Old").copy(releaseInfo = "2018-2024"),
        )

        val targets = libraryReleaseCalendarPremiereTargetItems(
            library = library,
            progress = listOf(progressEntry("progress", "Progress", now)),
            watched = emptyList(),
            hiddenIds = setOf("hidden"),
            currentYear = 2026,
        )

        assertEquals(listOf("eligible"), targets.map(LibraryItem::id))
    }

    @Test
    fun `targeted premiere refresh excludes local paused dropped and alias duplicates`() {
        val library = listOf(
            libraryItem("held", "Held").copy(
                imdbId = "tt101", releaseInfo = "2026", status = TrackingListStatus.ON_HOLD,
            ),
            libraryItem("tt101", "Held alias").copy(releaseInfo = "2026"),
            libraryItem("dropped", "Dropped").copy(
                releaseInfo = "2026", status = TrackingListStatus.DROPPED,
            ),
            libraryItem("plan", "Plan").copy(
                releaseInfo = "2026", status = TrackingListStatus.PLAN_TO_WATCH,
            ),
        )
        val targets = libraryReleaseCalendarPremiereTargetItems(
            library = library,
            progress = emptyList(),
            watched = emptyList(),
            currentYear = 2026,
        )
        assertEquals(listOf("plan"), targets.map(LibraryItem::id))
    }

    @Test
    fun `targeted premiere refresh excludes shows with sibling provider progress`() {
        val library = listOf(
            libraryItem("canonical", "Canonical").copy(releaseInfo = "2026"),
        )
        val targets = libraryReleaseCalendarPremiereTargetItems(
            library = library,
            progress = listOf(progressEntry("anilist:123", "Canonical", 1_800_000_000_000L)),
            watched = emptyList(),
            siblings = mapOf("canonical" to setOf("anilist:123")),
            currentYear = 2026,
            limit = 50,
        )

        assertTrue(targets.isEmpty())
    }

    @Test
    fun `the recent boundary separates active follows from older history`() {
        val now = 1_800_000_000_000L
        val cutoff = now - LIBRARY_RELEASE_CALENDAR_RECENT_HISTORY_MS
        val targets = libraryReleaseCalendarTargetItems(
            library = listOf(
                libraryItem("done", "Done").copy(listKeys = setOf("simkl:status:completed")),
                libraryItem("active", "Active").copy(listKeys = setOf("simkl:status:watching")),
            ),
            progress = listOf(
                progressEntry("recent", "Recent", cutoff),
                progressEntry("older", "Older", cutoff - 1),
            ),
            watched = listOf(WatchedItem("tied", "series", "Tied", markedAtEpochMs = cutoff)),
            nowEpochMs = now,
        )

        assertEquals(listOf("recent", "tied", "active", "older", "done"), targets.map(LibraryItem::id))
    }

    @Test
    fun `completed library shows are ordered after active follows`() {
        val now = 1_800_000_000_000L
        val active = libraryItem("watching", "Watching").copy(listKeys = setOf("simkl:status:watching"))
        val completed = libraryItem("completed", "Completed").copy(listKeys = setOf("simkl:status:completed"))

        val targets = libraryReleaseCalendarTargetItems(
            library = listOf(completed, active),
            progress = emptyList(),
            watched = emptyList(),
            nowEpochMs = now,
        )

        assertEquals(listOf("watching", "completed"), targets.map(LibraryItem::id))
        assertTrue(targets.any { it.id == "completed" })
        assertFalse(targets.first().id == "completed")
    }

    private fun libraryItem(id: String, name: String, savedAt: Long = 1L) = LibraryItem(
        id = id,
        type = "series",
        name = name,
        savedAtEpochMs = savedAt,
    )

    private fun progressEntry(id: String, title: String, updatedAt: Long) = WatchProgressEntry(
        contentType = "series",
        parentMetaId = id,
        parentMetaType = "series",
        videoId = "$id:S01E01",
        title = title,
        seasonNumber = 1,
        episodeNumber = 1,
        lastPositionMs = 10_000L,
        durationMs = 1_000_000L,
        lastUpdatedEpochMs = updatedAt,
    )
}
