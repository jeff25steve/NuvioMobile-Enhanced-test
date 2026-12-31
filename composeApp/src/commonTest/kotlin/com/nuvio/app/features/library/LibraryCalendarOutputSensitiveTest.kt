package com.nuvio.app.features.library

import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryCalendarOutputSensitiveTest {
    private fun saved(id: String, name: String = id, time: Long, keys: Set<String> = emptySet()) =
        LibraryItem(id, "series", name, releaseInfo = "2026", listKeys = keys, savedAtEpochMs = time)

    private fun history(id: String, time: Long) =
        WatchProgressEntry(
            contentType = "series",
            parentMetaId = id,
            parentMetaType = "series",
            videoId = "$id:1:1",
            title = id,
            lastPositionMs = 1L,
            durationMs = 10L,
            lastUpdatedEpochMs = time,
        )

    @Test fun nonUpcomingHistoryStillClaimsAliasesBeforeLaterUpcomingCandidate() {
        val history = listOf(
            history("cap", 100),
            history("earlier-alias", 90),
            history("future-alias", 80),
            history("future-independent", 70),
        )
        val selected = libraryReleaseCalendarTargetItems(
            library = emptyList(),
            progress = history,
            watched = emptyList(),
            nowEpochMs = 100L,
            upcomingIds = setOf("future-alias", "future-independent"),
            siblings = mapOf("earlier-alias" to setOf("shared"), "future-alias" to setOf("shared")),
            currentYear = 2026,
            limit = 1,
            premiereLimit = 0,
        )
        assertEquals(listOf("cap", "future-independent"), selected.map { it.id })
    }

    @Test fun sortedThenDistinctPremiereKeepsNewestGroupAndStableTimeTiesEvenAfterEviction() {
        val rows = listOf(
            saved("duplicate", "old duplicate", 1),
            saved("other", "first tied", 10),
            saved("third", "second tied", 10),
            saved("duplicate", "new duplicate", 100),
            saved("fourth", "third tied", 10),
            saved("duplicate", "later equal duplicate", 100),
        )
        val selected = libraryReleaseCalendarTargetItems(
            rows, emptyList(), emptyList(), nowEpochMs = 100,
            currentYear = 2026, limit = 0, premiereLimit = 2,
        )
        assertEquals(listOf("new duplicate", "first tied"), selected.map { it.name })
    }

    @Test fun distinctThenSortedPremiereKeepsOriginalFirstAliasEvenIfLaterDuplicateIsNewer() {
        val rows = listOf(
            saved("duplicate", "old duplicate", 1),
            saved("other", "first tied", 10),
            saved("third", "second tied", 10),
            saved("duplicate", "new duplicate", 100),
        )
        val selected = libraryReleaseCalendarPremiereTargetItems(
            rows, emptyList(), emptyList(), currentYear = 2026, limit = 2,
        )
        assertEquals(listOf("first tied", "second tied"), selected.map { it.name })
    }

    @Test fun rankBucketsKeepStableTiesAndCompletedAfterOlderHistory() {
        val rows = listOf(
            saved("normal", time = 10),
            saved("completed", time = 100, keys = setOf("simkl:status:completed")),
            saved("watch1", time = 5, keys = setOf("simkl:status:watching")),
            saved("watch2", time = 5, keys = setOf("simkl:status:watching")),
            saved("planned", time = 100, keys = setOf("simkl:status:plantowatch")),
            saved("watch3", time = 9, keys = setOf("simkl:status:watching")),
        )
        val oldHistory = history("older-history", 1)
        val now = LIBRARY_RELEASE_CALENDAR_RECENT_HISTORY_MS + 2
        val selected = libraryReleaseCalendarTargetItems(
            rows, listOf(oldHistory), emptyList(), now,
            currentYear = 2026, limit = 10, premiereLimit = 0,
        )
        assertEquals(listOf("watch3", "watch1", "watch2", "normal", "planned", "older-history", "completed"),
            selected.map { it.id })
    }

    @Test fun largePremiereSelectionMatchesStableReferenceAcrossManyEqualTimestamps() {
        val rows = List(3_000) { index ->
            saved("item-${index % 1_000}", "Fixture $index", (index * 17L) % 31L)
        }
        val expectedDistinctFirst = rows.distinctBy { it.id }.sortedByDescending { it.savedAtEpochMs }.take(50)
        val expectedNewestFirst = rows.sortedByDescending { it.savedAtEpochMs }.distinctBy { it.id }.take(50)
        assertEquals(expectedDistinctFirst, libraryReleaseCalendarPremiereTargetItems(
            rows, emptyList(), emptyList(), currentYear = 2026, limit = 50,
        ))
        assertEquals(expectedNewestFirst, libraryReleaseCalendarTargetItems(
            rows, emptyList(), emptyList(), nowEpochMs = 100, currentYear = 2026, limit = 0, premiereLimit = 50,
        ))
    }
}
